package com.orion.browser

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.appcompat.app.AppCompatDelegate
import com.orion.browser.data.PreferencesManager
import com.orion.browser.data.PreviewManager

class OrionApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        val prefs = PreferencesManager(this)
        AppCompatDelegate.setDefaultNightMode(prefs.themeMode)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            PreviewManager.clearMemoryCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        PreviewManager.clearMemoryCache()
    }
}
