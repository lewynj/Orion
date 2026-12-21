package com.orion.browser.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

class PreferencesManager(context: Context) {

    private val prefs = context.getSharedPreferences("orion_prefs", Context.MODE_PRIVATE)

    var themeMode: Int
        get() = prefs.getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        set(value) = prefs.edit().putInt(KEY_THEME_MODE, value).apply()

    var accentPreset: AccentPreset
        get() = AccentPreset.fromKey(prefs.getString(KEY_ACCENT, AccentPreset.IOS_BLUE.key))
        set(value) = prefs.edit().putString(KEY_ACCENT, value.key).apply()

    var textZoom: Int
        get() = prefs.getInt(KEY_TEXT_ZOOM, 100)
        set(value) = prefs.edit().putInt(KEY_TEXT_ZOOM, value.coerceIn(75, 150)).apply()

    var compactNavBar: Boolean
        get() = prefs.getBoolean(KEY_COMPACT_NAV, false)
        set(value) = prefs.edit().putBoolean(KEY_COMPACT_NAV, value).apply()

    var aggressiveRamSaver: Boolean
        get() = prefs.getBoolean(KEY_RAM_SAVER, true)
        set(value) = prefs.edit().putBoolean(KEY_RAM_SAVER, value).apply()

    var adBlockerEnabled: Boolean
        get() = prefs.getBoolean(KEY_AD_BLOCKER, true)
        set(value) = prefs.edit().putBoolean(KEY_AD_BLOCKER, value).apply()

    var customDnsEnabled: Boolean
        get() = prefs.getBoolean(KEY_CUSTOM_DNS_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_CUSTOM_DNS_ENABLED, value).apply()

    var dnsProvider: DnsProvider
        get() = DnsProvider.fromKey(prefs.getString(KEY_DNS_PROVIDER, DnsProvider.CONTROLD_YOUTUBE.key))
        set(value) = prefs.edit().putString(KEY_DNS_PROVIDER, value.key).apply()

    var gameHighScore: Int
        get() = prefs.getInt(KEY_GAME_HIGH_SCORE, 0)
        set(value) = prefs.edit().putInt(KEY_GAME_HIGH_SCORE, value.coerceAtLeast(0)).apply()

    companion object {
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT = "accent_preset"
        private const val KEY_TEXT_ZOOM = "text_zoom"
        private const val KEY_COMPACT_NAV = "compact_nav_bar"
        private const val KEY_RAM_SAVER = "aggressive_ram_saver"
        private const val KEY_AD_BLOCKER = "ad_blocker_enabled"
        private const val KEY_CUSTOM_DNS_ENABLED = "custom_dns_enabled"
        private const val KEY_DNS_PROVIDER = "dns_provider"
        private const val KEY_GAME_HIGH_SCORE = "pulse_game_high_score"
    }
}
