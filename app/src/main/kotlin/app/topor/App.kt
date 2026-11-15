package app.topor

import android.app.Application
import app.topor.core.llm.LlmClient
import app.topor.data.BankIntake
import app.topor.data.KeystoreSecrets
import app.topor.data.Repository
import app.topor.data.Secrets
import app.topor.data.Resolver
import kotlinx.coroutines.flow.first

open class App : Application() {
    /** How the API key is stored; replaced in tests, where there is no Android Keystore. */
    protected open fun secrets(): Secrets = KeystoreSecrets()

    val repository: Repository by lazy { Repository(this, secrets()) }
    val resolver: Resolver by lazy { Resolver(repository) }
    val bankIntake: BankIntake by lazy { BankIntake(repository, resolver) { repository.settings.llm.first()?.let(::LlmClient) } }
}
