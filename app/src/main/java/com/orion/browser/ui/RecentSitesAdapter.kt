package com.orion.browser.ui

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.orion.browser.data.VisitedSite
import com.orion.browser.databinding.ItemRecentSiteBinding
import kotlin.math.abs

class RecentSitesAdapter(
    private val onSiteClick: (VisitedSite) -> Unit,
    private val onSiteLongClick: (VisitedSite) -> Unit
) : ListAdapter<VisitedSite, RecentSitesAdapter.RecentVH>(Diff) {

    private val lightBadgeBg = intArrayOf(
        Color.parseColor("#EAF2FF"),
        Color.parseColor("#FDECEC"),
        Color.parseColor("#E9F8EE"),
        Color.parseColor("#FFF6E0"),
        Color.parseColor("#F3ECFF"),
        Color.parseColor("#E6F7FA")
    )

    private val darkBadgeBg = intArrayOf(
        Color.parseColor("#1B2A44"),
        Color.parseColor("#381F25"),
        Color.parseColor("#183224"),
        Color.parseColor("#362B18"),
        Color.parseColor("#2B1F40"),
        Color.parseColor("#173038")
    )

    private val badgeTextColors = intArrayOf(
        Color.parseColor("#2563EB"),
        Color.parseColor("#F43F5E"),
        Color.parseColor("#22C55E"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#8B5CF6"),
        Color.parseColor("#06B6D4")
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecentVH {
        val binding = ItemRecentSiteBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return RecentVH(binding)
    }

    override fun onBindViewHolder(holder: RecentVH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class RecentVH(
        private val binding: ItemRecentSiteBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(site: VisitedSite) {
            binding.tvRecentTitle.text = site.title
            binding.tvRecentDomain.text = site.domain

            val isNight = (binding.root.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val idx = abs(site.domain.hashCode()) % lightBadgeBg.size
            val bg = if (isNight) darkBadgeBg[idx] else lightBadgeBg[idx]
            val fg = badgeTextColors[idx]

            binding.tvRecentLetter.text = site.domain.firstOrNull()?.uppercaseChar()?.toString() ?: "O"
            binding.tvRecentLetter.setTextColor(fg)
            binding.tvRecentLetter.backgroundTintList = ColorStateList.valueOf(bg)

            binding.root.setOnClickListener { onSiteClick(site) }
            binding.root.setOnLongClickListener {
                onSiteLongClick(site)
                true
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<VisitedSite>() {
        override fun areItemsTheSame(oldItem: VisitedSite, newItem: VisitedSite): Boolean =
            oldItem.url == newItem.url

        override fun areContentsTheSame(oldItem: VisitedSite, newItem: VisitedSite): Boolean =
            oldItem == newItem
    }
}
