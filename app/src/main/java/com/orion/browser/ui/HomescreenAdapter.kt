package com.orion.browser.ui

import android.content.res.Configuration
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.orion.browser.data.PreviewManager
import com.orion.browser.data.VisitedSite
import com.orion.browser.databinding.ItemSitePreviewBinding
import kotlin.math.abs

class HomescreenAdapter(
    private val onSiteClick: (VisitedSite) -> Unit,
    private val onSiteLongClick: (VisitedSite) -> Unit
) : ListAdapter<VisitedSite, HomescreenAdapter.SiteViewHolder>(SiteDiffCallback) {

    private val mainHandler = Handler(Looper.getMainLooper())

    private val lightTints = intArrayOf(
        Color.parseColor("#EAF2FF"),
        Color.parseColor("#FDECEC"),
        Color.parseColor("#E9F8EE"),
        Color.parseColor("#FFF6E0"),
        Color.parseColor("#F3ECFF"),
        Color.parseColor("#E6F7FA")
    )

    private val darkTints = intArrayOf(
        Color.parseColor("#182438"),
        Color.parseColor("#321D22"),
        Color.parseColor("#182D22"),
        Color.parseColor("#302818"),
        Color.parseColor("#271D38"),
        Color.parseColor("#162B32")
    )

    private val badgeAccents = intArrayOf(
        Color.parseColor("#2563EB"),
        Color.parseColor("#E11D48"),
        Color.parseColor("#16A34A"),
        Color.parseColor("#D97706"),
        Color.parseColor("#7C3AED"),
        Color.parseColor("#0891B2")
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SiteViewHolder {
        val binding = ItemSitePreviewBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SiteViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SiteViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class SiteViewHolder(
        private val binding: ItemSitePreviewBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundUrl: String? = null

        fun bind(site: VisitedSite) {
            boundUrl = site.url
            binding.tvSiteTitle.text = site.title
            binding.tvSiteDomain.text = site.domain

            val isNight = (binding.root.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val paletteIndex = abs(site.domain.hashCode()) % lightTints.size
            val bgTint = if (isNight) darkTints[paletteIndex] else lightTints[paletteIndex]
            val accent = badgeAccents[paletteIndex]

            val letter = site.domain.firstOrNull()?.uppercaseChar()?.toString() ?: "O"
            binding.tvPlaceholderLetter.text = letter
            binding.tvPlaceholderLetter.setTextColor(accent)
            binding.previewPlaceholder.setBackgroundColor(bgTint)

            // Fast synchronous LruCache check eliminates flicker on scroll/return
            val cached = PreviewManager.getCachedPreview(site.previewPath)
            if (cached != null) {
                binding.ivSitePreview.animate().cancel()
                binding.ivSitePreview.alpha = 1f
                binding.ivSitePreview.setImageBitmap(cached)
                binding.ivSitePreview.visibility = View.VISIBLE
                binding.previewScrim.visibility = View.VISIBLE
                binding.previewPlaceholder.visibility = View.GONE
            } else {
                binding.ivSitePreview.animate().cancel()
                binding.ivSitePreview.setImageDrawable(null)
                binding.ivSitePreview.visibility = View.GONE
                binding.previewScrim.visibility = View.GONE
                binding.previewPlaceholder.visibility = View.VISIBLE

                if (!site.previewPath.isNullOrBlank()) {
                    PreviewManager.loadPreviewAsync(site.previewPath) { bitmap ->
                        mainHandler.post {
                            if (boundUrl != site.url) return@post
                            if (bitmap != null && !bitmap.isRecycled) {
                                binding.ivSitePreview.alpha = 0f
                                binding.ivSitePreview.setImageBitmap(bitmap)
                                binding.ivSitePreview.visibility = View.VISIBLE
                                binding.previewScrim.visibility = View.VISIBLE
                                binding.previewPlaceholder.visibility = View.GONE
                                binding.ivSitePreview.animate().alpha(1f).setDuration(150L).start()
                            }
                        }
                    }
                }
            }

            binding.root.setOnClickListener { onSiteClick(site) }
            binding.root.setOnLongClickListener {
                onSiteLongClick(site)
                true
            }
        }
    }

    private object SiteDiffCallback : DiffUtil.ItemCallback<VisitedSite>() {
        override fun areItemsTheSame(oldItem: VisitedSite, newItem: VisitedSite): Boolean =
            oldItem.url == newItem.url

        override fun areContentsTheSame(oldItem: VisitedSite, newItem: VisitedSite): Boolean =
            oldItem == newItem
    }
}
