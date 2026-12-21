package com.orion.browser.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.orion.browser.MainActivity
import com.orion.browser.data.ExtensionPack
import com.orion.browser.databinding.ActivityExtensionsBinding
import com.orion.browser.databinding.ItemExtensionPackBinding
import com.orion.browser.extensions.ExtensionManager

class ExtensionsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityExtensionsBinding
    private lateinit var extensionManager: ExtensionManager
    private lateinit var adapter: ExtensionsAdapter

    private val pickPackLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        setBusy(true)
        extensionManager.loadPackFromUriAsync(uri) { result ->
            if (isFinishing || isDestroyed) return@loadPackFromUriAsync
            setBusy(false)
            result.onSuccess { pack ->
                Toast.makeText(this, "Installed: ${pack.name}", Toast.LENGTH_SHORT).show()
                refreshPacks()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    "Failed to load extension: ${err.localizedMessage ?: "Invalid format"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private val pickUnpackedFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@registerForActivityResult
        setBusy(true)
        extensionManager.loadUnpackedFromTreeUriAsync(treeUri) { result ->
            if (isFinishing || isDestroyed) return@loadUnpackedFromTreeUriAsync
            setBusy(false)
            result.onSuccess { pack ->
                Toast.makeText(this, "Loaded unpacked: ${pack.name}", Toast.LENGTH_SHORT).show()
                refreshPacks()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    "Could not load unpacked folder: ${err.localizedMessage ?: "Missing manifest.json"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityExtensionsBinding.inflate(layoutInflater)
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

        extensionManager = ExtensionManager(this)

        binding.btnBack.setOnClickListener { finish() }

        // Open Chrome Web Store directly in Orion browser (with 1-tap Install banner)
        binding.btnOpenChromeStore.setOnClickListener {
            val data = Intent().putExtra(
                MainActivity.RESULT_OPEN_URL,
                ExtensionManager.CHROME_WEB_STORE_URL
            )
            setResult(RESULT_OK, data)
            finish()
        }

        // Direct install via Chrome Web Store URL or 32-char Extension ID
        binding.btnInstallById.setOnClickListener { showInstallChromeExtensionDialog() }

        // Load unpacked extension folder containing manifest.json
        binding.btnLoadUnpacked.setOnClickListener {
            pickUnpackedFolderLauncher.launch(null)
        }

        // Load .crx, .zip, or .json file
        binding.btnLoadPack.setOnClickListener {
            pickPackLauncher.launch(arrayOf("*/*"))
        }

        binding.btnLoadDemo.setOnClickListener {
            val demo = extensionManager.loadBuiltInDemoPack()
            Toast.makeText(this, "Loaded ${demo.name}", Toast.LENGTH_SHORT).show()
            refreshPacks()
        }

        adapter = ExtensionsAdapter(
            onToggle = { pack, enabled ->
                extensionManager.setPackEnabled(pack.id, enabled)
            },
            onUnload = { pack ->
                AlertDialog.Builder(this)
                    .setTitle("Unload Extension")
                    .setMessage("Unload \"${pack.name}\"? Its scripts and styles will be removed.")
                    .setPositiveButton("Unload") { _, _ ->
                        extensionManager.unloadPack(pack.id)
                        Toast.makeText(this, "Unloaded ${pack.name}", Toast.LENGTH_SHORT).show()
                        refreshPacks()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )

        binding.rvExtensions.layoutManager = LinearLayoutManager(this)
        binding.rvExtensions.adapter = adapter
        refreshPacks()
    }

    private fun showInstallChromeExtensionDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
        }
        val input = EditText(this).apply {
            hint = "Chrome Web Store URL or 32-char Extension ID"
            setSingleLine(true)
        }
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle("Install Chrome Extension")
            .setMessage("Paste a Chrome Web Store link or extension ID to download and install its CRX package.")
            .setView(container)
            .setPositiveButton("Install") { _, _ ->
                val raw = input.text?.toString().orEmpty().trim()
                if (raw.isNotEmpty()) {
                    setBusy(true)
                    extensionManager.installFromChromeWebStoreAsync(raw) { result ->
                        if (isFinishing || isDestroyed) return@installFromChromeWebStoreAsync
                        setBusy(false)
                        result.onSuccess { pack ->
                            Toast.makeText(this, "Installed ${pack.name}", Toast.LENGTH_SHORT).show()
                            refreshPacks()
                        }.onFailure { err ->
                            Toast.makeText(
                                this,
                                err.localizedMessage ?: "Failed to install Chrome extension",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setBusy(busy: Boolean) {
        binding.pbInstalling.visibility = if (busy) View.VISIBLE else View.GONE
        binding.btnOpenChromeStore.isEnabled = !busy
        binding.btnInstallById.isEnabled = !busy
        binding.btnLoadUnpacked.isEnabled = !busy
        binding.btnLoadPack.isEnabled = !busy
    }

    private fun refreshPacks() {
        val packs = extensionManager.getLoadedPacks()
        adapter.submitList(packs)
        binding.tvEmptyExtensions.visibility = if (packs.isEmpty()) View.VISIBLE else View.GONE
    }

    private class ExtensionsAdapter(
        private val onToggle: (ExtensionPack, Boolean) -> Unit,
        private val onUnload: (ExtensionPack) -> Unit
    ) : RecyclerView.Adapter<ExtensionsAdapter.ExtVH>() {

        private val items = mutableListOf<ExtensionPack>()

        fun submitList(list: List<ExtensionPack>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ExtVH {
            val b = ItemExtensionPackBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ExtVH(b)
        }

        override fun onBindViewHolder(holder: ExtVH, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class ExtVH(private val b: ItemExtensionPackBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(pack: ExtensionPack) {
                b.tvExtName.text = pack.name
                b.tvExtMeta.text = "v${pack.version} • Matches: ${pack.matches.joinToString(", ")}"
                b.tvExtDesc.text = pack.description.ifBlank { "Chrome / Orion Extension" }

                b.switchExtEnabled.setOnCheckedChangeListener(null)
                b.switchExtEnabled.isChecked = pack.enabled
                b.switchExtEnabled.setOnCheckedChangeListener { _, isChecked ->
                    onToggle(pack, isChecked)
                }

                b.btnUnloadPack.setOnClickListener { onUnload(pack) }
            }
        }
    }
}
