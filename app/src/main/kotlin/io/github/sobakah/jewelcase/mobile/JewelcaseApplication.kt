package io.github.sobakah.jewelcase.mobile

import android.app.Application

/** Holds the [AppContainer]; no DI framework (DESIGN.md §3.1). */
class JewelcaseApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Builds the app's long-lived objects by plain constructor injection. Empty until phase 1. */
class AppContainer(@Suppress("unused") private val application: Application)
