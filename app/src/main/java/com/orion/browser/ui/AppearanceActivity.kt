package com.orion.browser.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.chip.Chip
import com.orion.browser.R
import com.orion.browser.browser.CustomDnsResolver
import com.orion.browser.data.AccentPreset
import com.orion.browser.data.DnsProvider
import com.orion.browser.data.PreferencesManager
import com.orion.browser.data.SearchEngine
import com.orion.browser.data.SiteRepository
import com.orion.browser.databinding.ActivityAppearanceBinding

class AppearanceActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppearanceBinding
    private lateinit var prefs: PreferencesManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAppearanceBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = bars.bottom
            )
            insets
        }

        prefs = PreferencesManager(this)
        binding.btnBack.setOnClickListener { finish() }

        setupPrivacyAndSiteSettings()
        setupThemeSelector()
        setupAccentChips()
        setupTextZoom()
        setupToggles()
    }

    private fun setupPrivacyAndSiteSettings() {
        binding.switchJavaScript.isChecked = prefs.javaScriptEnabled
        binding.switchJavaScript.setOnCheckedChangeListener { _, isChecked ->
            prefs.javaScriptEnabled = isChecked
        }

        binding.switchCookies.isChecked = prefs.cookiesEnabled
        binding.switchBlockThirdPartyCookies.isEnabled = prefs.cookiesEnabled
        binding.switchCookies.setOnCheckedChangeListener { _, isChecked ->
            prefs.cookiesEnabled = isChecked
            binding.switchBlockThirdPartyCookies.isEnabled = isChecked
            CookieManager.getInstance().setAcceptCookie(isChecked)
            CookieManager.getInstance().flush()
        }

        binding.switchBlockThirdPartyCookies.isChecked = prefs.blockThirdPartyCookies
        binding.switchBlockThirdPartyCookies.setOnCheckedChangeListener { _, isChecked ->
            prefs.blockThirdPartyCookies = isChecked
        }

        binding.switchBlockPopups.isChecked = prefs.blockPopups
        binding.switchBlockPopups.setOnCheckedChangeListener { _, isChecked ->
            prefs.blockPopups = isChecked
        }

        binding.switchDoNotTrack.isChecked = prefs.doNotTrackEnabled
        binding.switchDoNotTrack.setOnCheckedChangeListener { _, isChecked ->
            prefs.doNotTrackEnabled = isChecked
        }

        binding.tvSearchEngineValue.text = prefs.searchEngine.displayName
        binding.rowSearchEngine.setOnClickListener {
            val engines = SearchEngine.entries
            val names = engines.map { it.displayName }.toTypedArray()
            val currentIdx = engines.indexOf(prefs.searchEngine).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(R.string.search_engine_title)
                .setSingleChoiceItems(names, currentIdx) { dialog, which ->
                    val chosen = engines[which]
                    prefs.searchEngine = chosen
                    binding.tvSearchEngineValue.text = chosen.displayName
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.rowClearBrowsingData.setOnClickListener {
            showClearBrowsingDataDialog()
        }
    }

    private fun showClearBrowsingDataDialog() {
        val options = arrayOf(
            "Cookies & site data",
            "Browsing history",
            "Web storage & local databases"
        )
        val checked = booleanArrayOf(true, false, true)
        AlertDialog.Builder(this)
            .setTitle(R.string.clear_browsing_data)
            .setMultiChoiceItems(options, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Clear") { _, _ ->
                if (checked[0]) {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                }
                if (checked[1]) {
                    SiteRepository(this).clearHistory()
                }
                if (checked[2]) {
                    WebStorage.getInstance().deleteAllData()
                }
                Toast.makeText(this, "Selected browsing data cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setupThemeSelector() {
        when (prefs.themeMode) {
            AppCompatDelegate.MODE_NIGHT_NO -> binding.rbThemeLight.isChecked = true
            AppCompatDelegate.MODE_NIGHT_YES -> binding.rbThemeDark.isChecked = true
            else -> binding.rbThemeSystem.isChecked = true
        }

        binding.rgTheme.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbThemeLight -> AppCompatDelegate.MODE_NIGHT_NO
                R.id.rbThemeDark -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            if (prefs.themeMode != mode) {
                prefs.themeMode = mode
                AppCompatDelegate.setDefaultNightMode(mode)
            }
        }
    }

    private fun setupAccentChips() {
        val current = prefs.accentPreset
        binding.chipGroupAccent.removeAllViews()
        AccentPreset.entries.forEach { preset ->
            val chip = Chip(this).apply {
                text = preset.label
                isCheckable = true
                isChecked = (preset == current)
                chipStrokeWidth = 2f
                chipStrokeColor = ColorStateList.valueOf(preset.colorHex)
                setOnClickListener {
                    prefs.accentPreset = preset
                }
            }
            binding.chipGroupAccent.addView(chip)
        }
    }

    private fun setupTextZoom() {
        val zoom = prefs.textZoom
        binding.tvTextZoomValue.text = "$zoom%"
        binding.seekTextZoom.progress = (zoom - 75).coerceIn(0, 75)

        binding.seekTextZoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = 75 + progress
                binding.tvTextZoomValue.text = "$value%"
                if (fromUser) {
                    prefs.textZoom = value
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    private fun setupToggles() {
        binding.switchCompactNav.isChecked = prefs.compactNavBar
        binding.switchCompactNav.setOnCheckedChangeListener { _, isChecked ->
            prefs.compactNavBar = isChecked
        }

        binding.switchRamSaver.isChecked = prefs.aggressiveRamSaver
        binding.switchRamSaver.setOnCheckedChangeListener { _, isChecked ->
            prefs.aggressiveRamSaver = isChecked
        }

        binding.switchAdBlocker.isChecked = prefs.adBlockerEnabled
        binding.switchAdBlocker.setOnCheckedChangeListener { _, isChecked ->
            prefs.adBlockerEnabled = isChecked
        }

        setupCustomDns()
    }

    private fun setupCustomDns() {
        val enabled = prefs.customDnsEnabled
        val currentProvider = prefs.dnsProvider

        binding.switchCustomDns.isChecked = enabled
        updateDnsRadioEnabledState(enabled)

        when (currentProvider) {
            DnsProvider.CONTROLD_YOUTUBE -> binding.rbDnsControlD.isChecked = true
            DnsProvider.ADGUARD -> binding.rbDnsAdGuard.isChecked = true
            DnsProvider.CLOUDFLARE -> binding.rbDnsCloudflare.isChecked = true
            DnsProvider.GOOGLE -> binding.rbDnsGoogle.isChecked = true
        }

        binding.tvDnsTestStatus.text = if (enabled) {
            "Active: ${currentProvider.hostname}"
        } else {
            "Using system default DNS"
        }

        binding.switchCustomDns.setOnCheckedChangeListener { _, isChecked ->
            prefs.customDnsEnabled = isChecked
            updateDnsRadioEnabledState(isChecked)
            CustomDnsResolver.configure(isChecked, prefs.dnsProvider)
            binding.tvDnsTestStatus.text = if (isChecked) {
                "Active: ${prefs.dnsProvider.hostname}"
            } else {
                "Using system default DNS"
            }
        }

        binding.rgDnsProvider.setOnCheckedChangeListener { _, checkedId ->
            val selected = when (checkedId) {
                R.id.rbDnsAdGuard -> DnsProvider.ADGUARD
                R.id.rbDnsCloudflare -> DnsProvider.CLOUDFLARE
                R.id.rbDnsGoogle -> DnsProvider.GOOGLE
                else -> DnsProvider.CONTROLD_YOUTUBE
            }
            prefs.dnsProvider = selected
            CustomDnsResolver.configure(prefs.customDnsEnabled, selected)
            if (prefs.customDnsEnabled) {
                binding.tvDnsTestStatus.text = "Active: ${selected.hostname}"
            }
        }

        binding.btnTestDns.setOnClickListener {
            val target = prefs.dnsProvider
            binding.btnTestDns.isEnabled = false
            binding.tvDnsTestStatus.text = "Testing ${target.hostname}..."
            CustomDnsResolver.testProviderAsync(target) { _, _, message ->
                if (isFinishing || isDestroyed) return@testProviderAsync
                binding.btnTestDns.isEnabled = true
                binding.tvDnsTestStatus.text = message
            }
        }
    }

    private fun updateDnsRadioEnabledState(enabled: Boolean) {
        binding.rgDnsProvider.alpha = if (enabled) 1.0f else 0.50f
        binding.rbDnsControlD.isEnabled = enabled
        binding.rbDnsAdGuard.isEnabled = enabled
        binding.rbDnsCloudflare.isEnabled = enabled
        binding.rbDnsGoogle.isEnabled = enabled
    }
}
