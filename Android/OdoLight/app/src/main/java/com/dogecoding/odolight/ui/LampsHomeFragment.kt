package com.dogecoding.odolight.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.dogecoding.android_components.cloud.preferences.CloudPreferences
import com.dogecoding.odolight.R
import com.dogecoding.odolight.cloud.OdoLightCloudViewModel
import com.dogecoding.odolight.data.OdoLightRepository
import com.dogecoding.odolight.databinding.FragmentLampsHomeBinding
import com.dogecoding.odolight.protocol.formatDurationSeconds
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class LampsHomeFragment : Fragment() {

    private var _binding: FragmentLampsHomeBinding? = null
    private val binding get() = _binding!!

    private val lampsViewModel: LampsViewModel by activityViewModels()
    private val cloudViewModel: OdoLightCloudViewModel by activityViewModels()

    private lateinit var lampsAdapter: LampsAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentLampsHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        childFragmentManager.setFragmentResultListener(
            NewLampDiscoveredDialogFragment.RESULT_KEY,
            viewLifecycleOwner,
        ) { _, result ->
            val action = result.getString(NewLampDiscoveredDialogFragment.RESULT_ACTION)
            val discoveredLampId = result.getString(NewLampDiscoveredDialogFragment.RESULT_LAMP_ID)
            when (action) {
                NewLampDiscoveredDialogFragment.ACTION_OPEN_LAMP -> {
                    if (!discoveredLampId.isNullOrBlank()) {
                        findNavController().navigate(
                            R.id.action_home_to_detail,
                            bundleOf("lampId" to discoveredLampId),
                        )
                    }
                }
                NewLampDiscoveredDialogFragment.ACTION_SCAN_ANOTHER -> {
                    findNavController().navigate(R.id.action_home_to_receiver)
                }
            }
        }

        lampsAdapter = LampsAdapter(
            iconStorage = lampsViewModel.iconStorage,
            scope = viewLifecycleOwner.lifecycleScope,
            onLampClick = { lampId ->
                findNavController().navigate(
                    R.id.action_home_to_detail,
                    bundleOf("lampId" to lampId),
                )
            },
        )
        binding.rvLamps.adapter = lampsAdapter

        binding.btnSettings.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_settings)
        }
        binding.btnCloudPill.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_settings)
        }
        binding.fabScanLamp.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_receiver)
        }
        binding.btnEmptyScanLamp.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_receiver)
        }
        binding.btnEmptySimulateScan.setOnClickListener {
            lampsViewModel.simulateOpticalScan { dump, resolved ->
                cloudViewModel.syncImmediately(silent = true)
                if (!isAdded) return@simulateOpticalScan
                val lamp = resolved.lamp ?: return@simulateOpticalScan
                if (resolved.matchKind == OdoLightRepository.LampMatchKind.CREATED_NEW) {
                    val meta = dump.metadata
                    val metaLine = if (meta != null) {
                        "ID ${meta.installationIdHex} • Format 0x%04X • Simulated".format(meta.recordFormat)
                    } else {
                        "Simulated optical packet"
                    }
                    val base = dump.base
                    val summary = if (base != null) {
                        "Up ${formatDurationSeconds(base.upTimeSeconds)} • ${base.bootCounter} boots • Record OK"
                    } else {
                        "Simulated odometry record saved"
                    }
                    NewLampDiscoveredDialogFragment.newInstance(
                        lamp = lamp,
                        metaLine = metaLine,
                        packetSummary = summary,
                    ).show(childFragmentManager, NewLampDiscoveredDialogFragment.TAG)
                } else {
                    Toast.makeText(
                        requireContext(),
                        "Simulated scan saved for ${lamp.name}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
        binding.btnEmptyRestoreDemos.setOnClickListener {
            lampsViewModel.restoreShippedDemoLamps {
                Toast.makeText(requireContext(), "Demo lamp restored", Toast.LENGTH_SHORT).show()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    lampsViewModel.lamps.collect { summaries ->
                        lampsAdapter.submitList(summaries)

                        val lampCount = summaries.size
                        val totalCaptures = summaries.sumOf { it.captureCount }
                        val totalUptimeSec = summaries.sumOf { (it.latestCapture?.upTimeSeconds ?: 0L).toULong() }
                        val totalBoots = summaries.sumOf { it.latestCapture?.bootCounter ?: 0L }

                        binding.tvHomeSubtitle.text =
                            "$lampCount ${if (lampCount == 1) "lamp" else "lamps"} • " +
                                "$totalCaptures ${if (totalCaptures == 1) "record" else "records"}"
                        binding.tvFleetUptime.text = formatDurationSeconds(totalUptimeSec)
                        binding.tvFleetBoots.text = totalBoots.toString()
                        binding.tvFleetLamps.text = lampCount.toString()

                        binding.layoutEmptyLamps.visibility = if (summaries.isEmpty()) View.VISIBLE else View.GONE
                        binding.rvLamps.visibility = if (summaries.isEmpty()) View.GONE else View.VISIBLE
                    }
                }

                launch {
                    combine(
                        cloudViewModel.cloudProvider,
                        cloudViewModel.isSyncing,
                    ) { provider, syncing -> Pair(provider, syncing) }.collect { (provider, syncing) ->
                        val ctx = requireContext()
                        when {
                            syncing -> {
                                binding.ivCloudPillIcon.setImageResource(R.drawable.ic_cloud_sync)
                                binding.ivCloudPillIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.accent_cyan))
                                binding.tvCloudPillLabel.text = "Syncing"
                                binding.tvCloudPillLabel.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
                            }
                            provider == CloudPreferences.PROVIDER_GOOGLE -> {
                                binding.ivCloudPillIcon.setImageResource(R.drawable.ic_cloud_done)
                                binding.ivCloudPillIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.accent_green))
                                binding.tvCloudPillLabel.text = "Drive"
                                binding.tvCloudPillLabel.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green))
                            }
                            provider == CloudPreferences.PROVIDER_ONEDRIVE -> {
                                binding.ivCloudPillIcon.setImageResource(R.drawable.ic_cloud_done)
                                binding.ivCloudPillIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.accent_green))
                                binding.tvCloudPillLabel.text = "OneDrive"
                                binding.tvCloudPillLabel.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green))
                            }
                            else -> {
                                binding.ivCloudPillIcon.setImageResource(R.drawable.ic_cloud_off)
                                binding.ivCloudPillIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.text_secondary))
                                binding.tvCloudPillLabel.text = "Local"
                                binding.tvCloudPillLabel.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
