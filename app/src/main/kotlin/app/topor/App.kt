package app.topor

import android.app.Application
import app.topor.data.KeystoreSecrets
import app.topor.data.Repository
import app.topor.data.Secrets
import app.topor.data.Resolver

open class App : Application() {
    /** How the API key is stored; replaced in tests, where there is no Android Keystore. */
    protected open fun secrets(): Secrets = KeystoreSecrets()

    val repository: Repository by lazy { Repository(this, secrets()) }
    val resolver: Resolver by lazy { Resolver(repository) }
}
