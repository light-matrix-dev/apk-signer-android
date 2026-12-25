package com.example

import android.app.Application
import com.example.di.LightSignContainer

class LightSignApplication : Application() {
    lateinit var container: LightSignContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = LightSignContainer(this)
        container.safGateway.clearStaleTempFiles()
    }
}
