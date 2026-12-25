package app.topor.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import app.topor.core.domain.Category
import app.topor.core.domain.CategoryDef
import app.topor.core.domain.Currency
import app.topor.core.domain.Rates
import app.topor.core.llm.LlmConfig
import app.topor.core.llm.Provider
import app.topor.core.llm.recommendedModels
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the user chose in the LLM settings, complete or not. */
data class LlmFields(
    val provider: Provider = Provider.DECADANS,
    /** Only for [Provider.CUSTOM]; built-in services have their own address. */
    val customUrl: String = "",
    val apiKey: String = "",
    val model: String = recommendedModels(provider).firstOrNull()?.id.orEmpty(),
) {
    private val hasAddress get() = provider != Provider.CUSTOM || customUrl.isNotBlank()

    /** A usable config once there is a model, an address and (except on an own server) a key. */
    val config: LlmConfig?
        get() = if (hasAddress && model.isNotBlank() && (apiKey.isNotBlank() || provider == Provider.CUSTOM))
            LlmConfig.forProvider(provider, apiKey, model, customUrl) else null

    /** Enough to ask the service which models it has. */
    val listConfig: LlmConfig?
        get() = if (hasAddress && (apiKey.isNotBlank() || !provider.listNeedsKey))
            LlmConfig.forProvider(provider, apiKey, model, customUrl) else null

    /** Another service: its default model, and no key (keys are not shared between services). */
    fun withProvider(p: Provider): LlmFields =
        if (p == provider) this else LlmFields(provider = p, customUrl = if (p == Provider.CUSTOM) customUrl else "")
}

/**
 * Reads stored LLM settings. Settings saved before services existed have only an address;
 * a known address means that service, anything else is the user's own server.
 * When the service cannot be told, the key is dropped: it must not go to a service it was not made for.
 */
fun llmFieldsFrom(providerName: String?, url: String?, apiKey: String, model: String?): LlmFields {
    val stored = providerName?.let { name -> Provider.entries.firstOrNull { it.name == name } }
        ?: url?.takeIf { it.isNotBlank() }?.let(Provider::fromBaseUrl)
    val provider = stored ?: Provider.DECADANS
    return LlmFields(
        provider = provider,
        customUrl = if (provider == Provider.CUSTOM) url.orEmpty() else "",
        apiKey = if (stored == null) "" else apiKey,
        model = model?.takeIf { it.isNotBlank() && stored != null } ?: recommendedModels(provider).firstOrNull()?.id.orEmpty(),
    )
}

class Settings(context: Context, private val secrets: Secrets = KeystoreSecrets()) {
    /** Owned by the single [Repository]; DataStore allows one instance per file. */
    private val store = PreferenceDataStoreFactory.create { context.applicationContext.preferencesDataStoreFile("settings") }

    private object K {
        val currency = stringPreferencesKey("currency")
        val usdRub = doublePreferencesKey("usd_rub")
        val usdThb = doublePreferencesKey("usd_thb")
        val ratesDate = stringPreferencesKey("rates_date")
        val bannerDismissed = stringPreferencesKey("banner_dismissed")
        val llmProvider = stringPreferencesKey("llm_provider")
        val llmUrl = stringPreferencesKey("llm_url")
        val llmModel = stringPreferencesKey("llm_model")
        val llmKey = stringPreferencesKey("llm_key_enc")
        val categories = stringPreferencesKey("categories")
    }

    private val categoriesJson = Json { ignoreUnknownKeys = true }
    private val categoriesSerializer = ListSerializer(CategoryDef.serializer())

    private fun <T> read(block: (Preferences) -> T): Flow<T> = store.data.map(block).distinctUntilChanged()

    val currency: Flow<Currency> = read { p ->
        Currency.entries.firstOrNull { it.name == p[K.currency] } ?: Currency.THB
    }

    val rates: Flow<Rates?> = read { p ->
        val rub = p[K.usdRub]
        val thb = p[K.usdThb]
        if (rub != null && thb != null) Rates(rub, thb).takeIf { it.valid } else null
    }

    val ratesDate: Flow<LocalDate?> = read { it[K.ratesDate].toDate() }
    val bannerDismissed: Flow<LocalDate?> = read { it[K.bannerDismissed].toDate() }

    val llmFields: Flow<LlmFields> = read { p ->
        llmFieldsFrom(p[K.llmProvider], p[K.llmUrl], p[K.llmKey]?.let(secrets::decrypt).orEmpty(), p[K.llmModel])
    }

    val llm: Flow<LlmConfig?> = llmFields.map { it.config }

    /** Categories the user made, oldest first. */
    val customCategories: Flow<List<Category>> = read { p ->
        p[K.categories]?.let { text ->
            runCatching { categoriesJson.decodeFromString(categoriesSerializer, text) }.getOrNull()
        }.orEmpty().map { it.toCategory() }
    }

    suspend fun setCustomCategories(list: List<CategoryDef>) {
        store.edit { it[K.categories] = categoriesJson.encodeToString(categoriesSerializer, list) }
    }

    suspend fun addCustomCategory(c: Category) {
        store.edit { p ->
            val now = p[K.categories]?.let { runCatching { categoriesJson.decodeFromString(categoriesSerializer, it) }.getOrNull() }.orEmpty()
            p[K.categories] = categoriesJson.encodeToString(categoriesSerializer, now.filterNot { it.name == c.name } + c.toDef())
        }
    }

    suspend fun setCurrency(c: Currency) {
        store.edit { it[K.currency] = c.name }
    }

    suspend fun setRates(r: Rates, on: LocalDate) {
        store.edit {
            it[K.usdRub] = r.usdRub
            it[K.usdThb] = r.usdThb
            it[K.ratesDate] = on.toString()
        }
    }

    suspend fun dismissBanner(on: LocalDate) {
        store.edit { it[K.bannerDismissed] = on.toString() }
    }

    suspend fun setLlm(f: LlmFields) {
        store.edit {
            it[K.llmProvider] = f.provider.name
            it[K.llmUrl] = f.customUrl.trim()
            it[K.llmModel] = f.model.trim()
            if (f.apiKey.isBlank()) it.remove(K.llmKey) else it[K.llmKey] = secrets.encrypt(f.apiKey.trim())
        }
    }

    private fun String?.toDate(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}

/** How the API key is protected at rest. */
interface Secrets {
    fun encrypt(plain: String): String

    /** Empty string when the stored value cannot be read. */
    fun decrypt(stored: String): String
}

/** AES-GCM with a key that never leaves the Android Keystore. */
class KeystoreSecrets : Secrets {
    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val out = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    /** Fails soft, for example after the app data was moved to another device. */
    override fun decrypt(stored: String): String = try {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, IV_SIZE))
        }
        String(cipher.doFinal(raw, IV_SIZE, raw.size - IV_SIZE))
    } catch (e: Exception) {
        ""
    }

    private companion object {
        const val KEY_ALIAS = "topor_llm"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
