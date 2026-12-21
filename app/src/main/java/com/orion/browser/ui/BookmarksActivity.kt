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
import com.orion.browser.data.BookmarkItem
import com.orion.browser.data.BookmarkRepository
import com.orion.browser.databinding.ActivityBookmarksBinding
import com.orion.browser.databinding.ItemBookmarkBinding

class BookmarksActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBookmarksBinding
    private lateinit var bookmarkRepo: BookmarkRepository
    private lateinit var adapter: BookmarksAdapter
    private var allItems: List<BookmarkItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBookmarksBinding.inflate(layoutInflater)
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

        bookmarkRepo = BookmarkRepository(this)
        binding.btnBack.setOnClickListener { finish() }

        binding.btnClearBookmarks.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Bookmarks")
                .setMessage("Remove all saved bookmarks?")
                .setPositiveButton("Clear") { _, _ ->
                    bookmarkRepo.clearBookmarks()
                    loadBookmarks()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        adapter = BookmarksAdapter(
            onItemClick = { item ->
                val data = Intent().putExtra(MainActivity.RESULT_OPEN_URL, item.url)
                setResult(RESULT_OK, data)
                finish()
            },
            onDeleteClick = { item ->
                bookmarkRepo.deleteBookmark(item.id)
                loadBookmarks()
            }
        )

        binding.rvBookmarks.layoutManager = LinearLayoutManager(this)
        binding.rvBookmarks.adapter = adapter

        binding.etSearchBookmarks.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterBookmarks(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        loadBookmarks()
    }

    private fun loadBookmarks() {
        allItems = bookmarkRepo.getBookmarks()
        filterBookmarks(binding.etSearchBookmarks.text?.toString().orEmpty())
    }

    private fun filterBookmarks(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter {
                it.title.lowercase().contains(q) || it.url.lowercase().contains(q)
            }
        }
        adapter.submitList(filtered)
        binding.tvEmptyBookmarks.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private class BookmarksAdapter(
        private val onItemClick: (BookmarkItem) -> Unit,
        private val onDeleteClick: (BookmarkItem) -> Unit
    ) : ListAdapter<BookmarkItem, BookmarksAdapter.BookmarkVH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BookmarkVH {
            val b = ItemBookmarkBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return BookmarkVH(b)
        }

        override fun onBindViewHolder(holder: BookmarkVH, position: Int) {
            holder.bind(getItem(position))
        }

        inner class BookmarkVH(private val b: ItemBookmarkBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: BookmarkItem) {
                b.tvBookmarkTitle.text = item.title
                b.tvBookmarkUrl.text = item.url
                b.root.setOnClickListener { onItemClick(item) }
                b.btnDeleteBookmark.setOnClickListener { onDeleteClick(item) }
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<BookmarkItem>() {
                override fun areItemsTheSame(oldItem: BookmarkItem, newItem: BookmarkItem): Boolean =
                    oldItem.id == newItem.id

                override fun areContentsTheSame(oldItem: BookmarkItem, newItem: BookmarkItem): Boolean =
                    oldItem == newItem
            }
        }
    }
}
