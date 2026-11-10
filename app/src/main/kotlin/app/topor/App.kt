package app.topor

import android.app.Application
import app.topor.data.Repository
import app.topor.data.Resolver

class App : Application() {
    val repository: Repository by lazy { Repository(this) }
    val resolver: Resolver by lazy { Resolver(repository) }
}
