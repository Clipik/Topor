package app.topor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.Backup
import app.topor.core.domain.Currency
import app.topor.core.domain.Rates
import app.topor.core.domain.TopUp
import app.topor.core.domain.balance
import app.topor.core.domain.decodeBackup
import app.topor.core.domain.encodeBackup
import app.topor.core.domain.parseAmount
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import app.topor.data.LlmFields
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Largest backup file the app will try to read. */
private const val MAX_IMPORT_BYTES = 20 * 1024 * 1024

/** Rates, budget, LLM access, backup. */
@Composable
fun SettingsScreen(needRates: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()

    val rates by repo.settings.rates.collectAsStateWithLifecycle(null)
    val ratesDate by repo.settings.ratesDate.collectAsStateWithLifecycle(null)
    val currency by repo.settings.currency.collectAsStateWithLifecycle(Currency.THB)
    val expenses by repo.expenses.collectAsStateWithLifecycle(emptyList())
    val topUps by repo.topUps.collectAsStateWithLifecycle(emptyList())

    // ----- rates -----
    var rub by remember { mutableStateOf("") }
    var thb by remember { mutableStateOf("") }
    var ratesSaved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repo.settings.rates.first()?.let { rub = plain(it.usdRub); thb = plain(it.usdThb) }
    }
    val newRates = parseAmount(rub)?.let { r -> parseAmount(thb)?.let { t -> Rates(r, t) } }?.takeIf { it.valid }

    // ----- budget -----
    var topUpText by remember { mutableStateOf("") }
    var topUpCurrency by remember(currency) { mutableStateOf(currency) }
    val left = balance(topUps, expenses, currency)
    val topUpAmount = parseAmount(topUpText)

    // ----- llm -----
    var llm by remember { mutableStateOf(LlmFields()) }
    var llmStatus by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { llm = repo.settings.llmFields.first() }

    // ----- backup -----
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var toRestore by remember { mutableStateOf<Backup?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            backupStatus = try {
                val text = encodeBackup(repo.snapshot())
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("no stream")
                }
                "Копия сохранена"
            } catch (e: Exception) {
                "Не удалось сохранить файл"
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val backup = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.readNBytesCompat(MAX_IMPORT_BYTES + 1)
                        if (bytes.size > MAX_IMPORT_BYTES) null else decodeBackup(String(bytes))
                    }
                } catch (e: Exception) {
                    null
                }
            }
            if (backup == null) backupStatus = "Файл повреждён или не от этого приложения" else toRestore = backup
        }
    }

    Screen("Настройки", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (needRates && rates == null) {
                Notice("Сначала задайте курс: по нему траты пересчитываются между валютами")
            }

            SectionTitle("Курс валют")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(rub, { rub = amountInput(it); ratesSaved = false }, label = "1 $ в рублях", placeholder = "0", keyboardType = KeyboardType.Decimal)
                Field(thb, { thb = amountInput(it); ratesSaved = false }, label = "1 $ в батах", placeholder = "0", keyboardType = KeyboardType.Decimal)
                Text(
                    when {
                        ratesSaved -> "Курс сохранён"
                        ratesDate != null -> "Обновлён ${ratesDate?.numeric()}"
                        else -> "Курс вводится вручную; приложение напомнит обновить его через неделю"
                    },
                    color = ToporColors.textDim,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                PrimaryButton(
                    "Сохранить курс",
                    enabled = newRates != null,
                    onClick = {
                        val r = newRates ?: return@PrimaryButton
                        scope.launch {
                            repo.settings.setRates(r, LocalDate.now())
                            ratesSaved = true
                            if (needRates) withContext(Dispatchers.Main) { onBack() }
                        }
                    },
                )
            }

            SectionTitle("Запас денег")
            Text(
                left?.let { "Осталось ${money(it, currency)}" } ?: "Запас не задан",
                color = ToporColors.text,
                fontSize = 22.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    topUpText,
                    { topUpText = amountInput(it) },
                    label = if (topUps.isEmpty()) "Сколько денег есть сейчас" else "Пополнить на",
                    placeholder = "0",
                    keyboardType = KeyboardType.Decimal,
                    trailing = {
                        Text(
                            topUpCurrency.sign,
                            color = ToporColors.accent,
                            fontSize = 20.sp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { topUpCurrency = topUpCurrency.next() }.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    },
                )
                if (rates == null) {
                    Text("Чтобы задать запас, сначала сохраните курс", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
                }
                PrimaryButton(
                    if (topUps.isEmpty()) "Задать запас" else "Пополнить",
                    accent = false,
                    enabled = topUpAmount != null && rates != null,
                    onClick = {
                        val amount = topUpAmount ?: return@PrimaryButton
                        scope.launch {
                            repo.addTopUp(TopUp(date = LocalDate.now(), amount = amount, currency = topUpCurrency, rates = rates))
                            topUpText = ""
                        }
                    },
                )
            }

            SectionTitle("Распознавание (LLM)")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(llm.baseUrl, { llm = llm.copy(baseUrl = it.trim()); llmStatus = null }, label = "Адрес API", placeholder = "https://openrouter.ai/api/v1", keyboardType = KeyboardType.Uri)
                Field(llm.apiKey, { llm = llm.copy(apiKey = it.trim()); llmStatus = null }, label = "Ключ", placeholder = "sk-…", secret = true)
                Field(llm.model, { llm = llm.copy(model = it.trim()); llmStatus = null }, label = "Модель (с поддержкой картинок — для чеков)", placeholder = "название модели", keyboardType = KeyboardType.Uri)
                Text(
                    llmStatus ?: "Без этих настроек приложение работает по встроенному словарю, а чеки ждут в очереди. Ключ хранится на телефоне в зашифрованном виде.",
                    color = ToporColors.textDim,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        "Сохранить",
                        accent = false,
                        modifier = Modifier.weight(1f),
                        onClick = { scope.launch { repo.settings.setLlm(llm); llmStatus = "Сохранено" } },
                    )
                    PrimaryButton(
                        "Проверить",
                        accent = false,
                        modifier = Modifier.weight(1f),
                        enabled = llm.config != null,
                        onClick = {
                            val config = llm.config ?: return@PrimaryButton
                            llmStatus = "Проверяю…"
                            scope.launch {
                                repo.settings.setLlm(llm)
                                val result = withContext(Dispatchers.IO) { LlmClient(config).classify("кофе", emptyList()) }
                                llmStatus = when (result) {
                                    is LlmResult.Ok -> "Работает: «кофе» → ${result.value.category.title}"
                                    is LlmResult.Fail -> result.reason
                                }
                            }
                        },
                    )
                }
            }

            SectionTitle("Резервная копия")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Экспорт", accent = false, modifier = Modifier.weight(1f), onClick = {
                        backupStatus = null
                        runCatching { exporter.launch("topor-${LocalDate.now()}.json") }.onFailure { backupStatus = "Не удалось открыть выбор файла" }
                    })
                    PrimaryButton("Импорт", accent = false, modifier = Modifier.weight(1f), onClick = {
                        backupStatus = null
                        runCatching { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }.onFailure { backupStatus = "Не удалось открыть выбор файла" }
                    })
                }
                Text(
                    backupStatus ?: "Все траты, запас, словарь и курс одним файлом. Ключ API в копию не попадает.",
                    color = ToporColors.textDim,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    toRestore?.let { backup ->
        ConfirmDialog(
            title = "Заменить все данные?",
            text = "В файле: трат — ${backup.expenses.size}, пополнений — ${backup.topUps.size}. Текущие данные будут удалены.",
            confirm = "Заменить",
            onConfirm = {
                toRestore = null
                scope.launch {
                    backupStatus = try {
                        repo.restore(backup)
                        "Данные восстановлены"
                    } catch (e: Exception) {
                        "Не удалось восстановить, данные не изменены"
                    }
                }
            },
            onDismiss = { toRestore = null },
        )
    }
}

/** Reads at most [limit] bytes (InputStream.readNBytes needs API 33). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
