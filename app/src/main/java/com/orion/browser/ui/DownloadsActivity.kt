package com.orion.browser.ui

import android.app.DownloadManager
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.orion.browser.data.DownloadItem
import com.orion.browser.data.DownloadRepository
import com.orion.browser.databinding.ActivityDownloadsBinding
import com.orion.browser.databinding.ItemDownloadBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DownloadsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDownloadsBinding
    private lateinit var downloadRepo: DownloadRepository
    private lateinit var adapter: DownloadsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDownloadsBinding.inflate(layoutInflater)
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

        downloadRepo = DownloadRepository(this)
        binding.btnBack.setOnClickListener { finish() }

        binding.btnOpenSystemDownloads.setOnClickListener {
            try {
                startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
            } catch (_: Exception) {
                Toast.makeText(this, "Unable to open system Downloads folder", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnClearDownloads.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Download History")
                .setMessage("Remove all entries from Orion's download list? (Files remain in your Downloads folder.)")
                .setPositiveButton("Clear") { _, _ ->
                    downloadRepo.clearHistory()
                    loadDownloads()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        adapter = DownloadsAdapter(
            statusProvider = { item -> downloadRepo.queryLiveStatus(item.systemDownloadId) },
            onItemClick = { item -> openDownload(item) },
            onDeleteClick = { item ->
                AlertDialog.Builder(this)
                    .setTitle(item.fileName)
                    .setMessage("Remove from list or also delete the downloaded file?")
                    .setPositiveButton("Remove entry") { _, _ ->
                        downloadRepo.deleteDownload(item, removeFileFromSystem = false)
                        loadDownloads()
                    }
                    .setNeutralButton("Delete file") { _, _ ->
                        downloadRepo.deleteDownload(item, removeFileFromSystem = true)
                        loadDownloads()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )

        binding.rvDownloads.layoutManager = LinearLayoutManager(this)
        binding.rvDownloads.adapter = adapter
        loadDownloads()
    }

    override fun onResume() {
        super.onResume()
        loadDownloads()
    }

    private fun loadDownloads() {
        val items = downloadRepo.getDownloads()
        adapter.submitList(items)
        binding.tvEmptyDownloads.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openDownload(item: DownloadItem) {
        val uri = downloadRepo.getDownloadedFileUri(item.systemDownloadId)
        if (uri != null) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(Intent.createChooser(intent, item.fileName))
                return
            } catch (_: Exception) {
            }
        }
        try {
            startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        } catch (_: Exception) {
            Toast.makeText(this, "File not ready or moved from Downloads", Toast.LENGTH_SHORT).show()
        }
    }

    private class DownloadsAdapter(
        private val statusProvider: (DownloadItem) -> DownloadRepository.LiveStatus?,
        private val onItemClick: (DownloadItem) -> Unit,
        private val onDeleteClick: (DownloadItem) -> Unit
    ) : ListAdapter<DownloadItem, DownloadsAdapter.DownloadVH>(DIFF) {

        private val formatter = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DownloadVH {
            val b = ItemDownloadBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return DownloadVH(b)
        }

        override fun onBindViewHolder(holder: DownloadVH, position: Int) {
            holder.bind(getItem(position))
        }

        inner class DownloadVH(private val b: ItemDownloadBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: DownloadItem) {
                val ctx = b.root.context
                val live = statusProvider(item)
                val statusText = when (live?.statusCode) {
                    DownloadManager.STATUS_RUNNING -> "Downloading"
                    DownloadManager.STATUS_PENDING -> "Pending"
                    DownloadManager.STATUS_PAUSED -> "Paused"
                    DownloadManager.STATUS_FAILED -> "Failed"
                    DownloadManager.STATUS_SUCCESSFUL -> "Completed"
                    else -> "Saved"
                }
                val resolvedBytes = live?.totalBytes?.takeIf { it > 0 } ?: item.sizeBytes
                val sizeLabel = if (resolvedBytes > 0) {
                    Formatter.formatShortFileSize(ctx, resolvedBytes)
                } else {
                    null
                }
                val timeLabel = formatter.format(Date(item.createdAt))
                val metaParts = listOfNotNull(statusText, sizeLabel, timeLabel)

                b.tvDownloadName.text = item.fileName
                b.tvDownloadMeta.text = metaParts.joinToString(" • ")
                b.tvDownloadUrl.text = item.url
                b.root.setOnClickListener { onItemClick(item) }
                b.btnDeleteDownload.setOnClickListener { onDeleteClick(item) }
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<DownloadItem>() {
                override fun areItemsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                    oldItem.id == newItem.id

                override fun areContentsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                    oldItem == newItem
            }
        }
    }
}
