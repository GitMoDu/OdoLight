package com.dogecoding.odolight.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dogecoding.odolight.data.LampIconStorage
import com.dogecoding.odolight.data.LampSummary
import com.dogecoding.odolight.databinding.ItemLampCardBinding
import kotlinx.coroutines.CoroutineScope

class LampsAdapter(
    private val iconStorage: LampIconStorage,
    private val scope: CoroutineScope,
    private val onLampClick: (String) -> Unit,
) : ListAdapter<LampSummary, LampsAdapter.LampViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LampViewHolder {
        val binding = ItemLampCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return LampViewHolder(binding)
    }

    override fun onBindViewHolder(holder: LampViewHolder, position: Int) {
        holder.bind(getItem(position), position)
    }

    inner class LampViewHolder(
        private val binding: ItemLampCardBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(summary: LampSummary, position: Int) {
            val lamp = summary.lamp
            LampHeroBannerBinder.bind(
                binding = binding.heroContent,
                lamp = lamp,
                decodedLatestMetrics = summary.decodedLatestMetrics,
                iconStorage = iconStorage,
                scope = scope,
                isDetailHeader = false,
                rotationStaggerMs = (position % 3) * 450L,
            )
            binding.root.setOnClickListener { onLampClick(lamp.id) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<LampSummary>() {
        override fun areItemsTheSame(oldItem: LampSummary, newItem: LampSummary): Boolean =
            oldItem.lamp.id == newItem.lamp.id

        override fun areContentsTheSame(oldItem: LampSummary, newItem: LampSummary): Boolean =
            oldItem == newItem
    }
}
