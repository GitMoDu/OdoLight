package com.dogecoding.homelight.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dogecoding.homelight.R
import com.dogecoding.homelight.data.LampIconStorage
import com.dogecoding.homelight.data.LampSummary
import com.dogecoding.homelight.databinding.ItemLampCardBinding
import com.dogecoding.homelight.protocol.formatDurationSeconds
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
        holder.bind(getItem(position))
    }

    inner class LampViewHolder(
        private val binding: ItemLampCardBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(summary: LampSummary) {
            val lamp = summary.lamp
            val lampType = lamp.resolvedLampType()

            LampIconLoader.bind(
                imageView = binding.ivLampIcon,
                iconRef = lamp.iconRef,
                accentColorHex = lamp.accentColorHex,
                iconStorage = iconStorage,
                scope = scope,
            )

            binding.tvLampName.text = lamp.name
            binding.tvDemoBadge.visibility = if (lamp.isShippedDemo) View.VISIBLE else View.GONE
            binding.tvLampLocation.text = buildString {
                if (lamp.location.isNotBlank()) {
                    append(lamp.location)
                    append(" • ")
                }
                append(lampType.displayName)
                lamp.formattedInstallationId()?.let { idHex ->
                    append(" • ")
                    append(idHex)
                }
            }

            if (lamp.hardwareSummary.isNotBlank()) {
                binding.tvLampHardware.visibility = View.VISIBLE
                binding.tvLampHardware.text = lamp.hardwareSummary
            } else {
                binding.tvLampHardware.visibility = View.GONE
            }

            val latest = summary.latestCapture
            if (latest != null) {
                binding.tvLampMetrics.text = when {
                    latest.errorCode != 0 && latest.upTimeSeconds == 0L && latest.bootCounter == 0L ->
                        "Error #${latest.errorCode}" + (latest.errorLog?.let { ": $it" }.orEmpty())
                    else ->
                        "Up ${formatDurationSeconds(latest.upTimeSeconds.toULong())} • ${latest.bootCounter} boots"
                }
                binding.tvLampMetrics.setTextColor(
                    ContextCompat.getColor(
                        binding.root.context,
                        if (latest.errorCode != 0) R.color.accent_coral else R.color.accent_green,
                    ),
                )
            } else {
                binding.tvLampMetrics.text = "No optical capture yet"
                binding.tvLampMetrics.setTextColor(
                    ContextCompat.getColor(binding.root.context, R.color.text_muted),
                )
            }

            val count = summary.captureCount
            binding.tvCaptureCount.text = if (count == 1) "1 capture" else "$count captures"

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
