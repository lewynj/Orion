package com.orion.browser.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.orion.browser.MainActivity
import com.orion.browser.data.HistoryItem
import com.orion.browser.data.SiteRepository
import com.orion.browser.databinding.ActivityHistoryBinding
import com.orion.browser.databinding.ItemHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var siteRepo: SiteRepository
    private lateinit var adapter: HistoryAdapter
    private var allItems: List<HistoryItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            insets
        }

        siteRepo = SiteRepository(this)
        binding.btnBack.setOnClickListener { finish() }

        binding.btnClearHistory.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Browsing History")
                .setMessage("Remove all saved history entries?")
                .setPositiveButton("Clear") { _, _ ->
                    siteRepo.clearHistory()
                    loadHistory()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        adapter = HistoryAdapter(
            onItemClick = { item ->
                val data = Intent().putExtra(MainActivity.RESULT_HISTORY_URL, item.url)
                setResult(RESULT_OK, data)
                finish()
            },
            onDeleteClick = { item ->
                siteRepo.deleteHistoryItem(item.id)
                loadHistory()
            }
        )

        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = adapter

        binding.etSearchHistory.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterHistory(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        loadHistory()
    }

    private fun loadHistory() {
        allItems = siteRepo.getHistory()
        filterHistory(binding.etSearchHistory.text?.toString().orEmpty())
    }

    private fun filterHistory(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter {
                it.title.lowercase().contains(q) || it.url.lowercase().contains(q)
            }
        }
        adapter.submitList(filtered)
        binding.tvEmptyHistory.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private class HistoryAdapter(
        private val onItemClick: (HistoryItem) -> Unit,
        private val onDeleteClick: (HistoryItem) -> Unit
    ) : ListAdapter<HistoryItem, HistoryAdapter.HistoryVH>(DIFF) {

        private val formatter = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryVH {
            val b = ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return HistoryVH(b)
        }

        override fun onBindViewHolder(holder: HistoryVH, position: Int) {
            holder.bind(getItem(position))
        }

        inner class HistoryVH(private val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: HistoryItem) {
                b.tvHistoryTitle.text = item.title
                b.tvHistoryUrl.text = item.url
                b.tvHistoryTime.text = formatter.format(Date(item.visitedAt))
                b.root.setOnClickListener { onItemClick(item) }
                b.btnDeleteHistoryItem.setOnClickListener { onDeleteClick(item) }
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<HistoryItem>() {
                override fun areItemsTheSame(oldItem: HistoryItem, newItem: HistoryItem): Boolean =
                    oldItem.id == newItem.id

                override fun areContentsTheSame(oldItem: HistoryItem, newItem: HistoryItem): Boolean =
                    oldItem == newItem
            }
        }
    }
}
