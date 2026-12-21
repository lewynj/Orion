package com.orion.browser.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.SeekBar
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.chip.Chip
import com.orion.browser.R
import com.orion.browser.data.AccentPreset
import com.orion.browser.data.PreferencesManager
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

        setupThemeSelector()
        setupAccentChips()
        setupTextZoom()
        setupToggles()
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
            com.orion.browser.data.DnsProvider.CONTROLD_YOUTUBE -> binding.rbDnsControlD.isChecked = true
            com.orion.browser.data.DnsProvider.ADGUARD -> binding.rbDnsAdGuard.isChecked = true
            com.orion.browser.data.DnsProvider.CLOUDFLARE -> binding.rbDnsCloudflare.isChecked = true
            com.orion.browser.data.DnsProvider.GOOGLE -> binding.rbDnsGoogle.isChecked = true
        }

        binding.tvDnsTestStatus.text = if (enabled) {
            "Active: ${currentProvider.hostname}"
        } else {
            "Using system default DNS"
        }

        binding.switchCustomDns.setOnCheckedChangeListener { _, isChecked ->
            prefs.customDnsEnabled = isChecked
            updateDnsRadioEnabledState(isChecked)
            com.orion.browser.browser.CustomDnsResolver.configure(isChecked, prefs.dnsProvider)
            binding.tvDnsTestStatus.text = if (isChecked) {
                "Active: ${prefs.dnsProvider.hostname}"
            } else {
                "Using system default DNS"
            }
        }

        binding.rgDnsProvider.setOnCheckedChangeListener { _, checkedId ->
            val selected = when (checkedId) {
                R.id.rbDnsAdGuard -> com.orion.browser.data.DnsProvider.ADGUARD
                R.id.rbDnsCloudflare -> com.orion.browser.data.DnsProvider.CLOUDFLARE
                R.id.rbDnsGoogle -> com.orion.browser.data.DnsProvider.GOOGLE
                else -> com.orion.browser.data.DnsProvider.CONTROLD_YOUTUBE
            }
            prefs.dnsProvider = selected
            com.orion.browser.browser.CustomDnsResolver.configure(prefs.customDnsEnabled, selected)
            if (prefs.customDnsEnabled) {
                binding.tvDnsTestStatus.text = "Active: ${selected.hostname}"
            }
        }

        binding.btnTestDns.setOnClickListener {
            val target = prefs.dnsProvider
            binding.btnTestDns.isEnabled = false
            binding.tvDnsTestStatus.text = "Testing ${target.hostname}..."
            com.orion.browser.browser.CustomDnsResolver.testProviderAsync(target) { _, _, message ->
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
