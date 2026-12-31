package com.dogecoding.odolight.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.dogecoding.android_components.cloud.CloudConfigChecker
import com.dogecoding.android_components.cloud.CloudConfigStatus
import com.dogecoding.android_components.cloud.CloudManager
import com.dogecoding.android_components.cloud.preferences.CloudPreferences
import com.dogecoding.odolight.R
import com.dogecoding.odolight.cloud.OdoLightCloudViewModel
import com.dogecoding.odolight.data.OdoLightRepository
import com.dogecoding.odolight.databinding.FragmentSettingsBinding
import com.dogecoding.odolight.protocol.formatDurationSeconds
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val lampsViewModel: LampsViewModel by activityViewModels()
    private val cloudViewModel: OdoLightCloudViewModel by activityViewModels()

    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    private var suppressSwitchCallback = false
    private var lastAttemptedProvider: String? = null
    private lateinit var configStatus: CloudConfigStatus

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.toolbar.setNavigationOnClickListener {
            findNavController().navigateUp()
        }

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
                            R.id.action_settings_to_detail,
                            Bundle().apply { putString("lampId", discoveredLampId) },
                        )
                    }
                }
                NewLampDiscoveredDialogFragment.ACTION_SCAN_ANOTHER -> {
                    findNavController().navigate(R.id.action_settings_to_receiver)
                }
            }
        }

        configStatus = CloudConfigChecker.inspect(requireContext())
        CloudConfigChecker.logDiagnostics(configStatus, reason = "Settings opened")
        applyCloudConfigStatus(configStatus)

        binding.btnSigninGoogle.setOnClickListener {
            lastAttemptedProvider = "google"
            binding.tvCloudError.visibility = View.GONE
            cloudViewModel.loginGoogle(requireContext())
        }
        binding.btnSigninOnedrive.setOnClickListener {
            lastAttemptedProvider = "onedrive"
            binding.tvCloudError.visibility = View.GONE
            val act = requireActivity()
            viewLifecycleOwner.lifecycleScope.launch {
                val msalApp = CloudManager.getMsalApp(act)
                if (msalApp == null) {
                    val raw = "OneDrive MSAL initialization returned null."
                    showCloudError(provider = "onedrive", rawError = raw)
                } else {
                    cloudViewModel.loginOneDrive(act)
                }
            }
        }
        binding.btnSyncNow.setOnClickListener {
            cloudViewModel.syncNow(silent = false)
        }
        binding.btnSignOut.setOnClickListener {
            cloudViewModel.logoutCloud(requireContext())
        }
        binding.switchAutoSync.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressSwitchCallback) {
                cloudViewModel.setAutoSyncEnabled(isChecked)
            }
        }
        binding.btnSimulateScan.setOnClickListener {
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
        binding.btnRestoreDemos.setOnClickListener {
            lampsViewModel.restoreShippedDemoLamps {
                Toast.makeText(requireContext(), "Demo lamp restored", Toast.LENGTH_SHORT).show()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    cloudViewModel.errorEvents.collectLatest { msg ->
                        showCloudError(provider = lastAttemptedProvider, rawError = msg)
                    }
                }
                launch {
                    cloudViewModel.successEvents.collectLatest { msg ->
                        binding.tvCloudError.visibility = View.GONE
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                }
                launch {
                    combine(
                        cloudViewModel.cloudProvider,
                        cloudViewModel.cloudUsername,
                        cloudViewModel.cloudPath,
                        cloudViewModel.isLoggingIn,
                        cloudViewModel.isSyncing,
                    ) { provider, username, path, loggingIn, syncing ->
                        CloudConnectionUi(provider, username, path, loggingIn, syncing)
                    }.collect { state ->
                        binding.layoutLoggingIn.visibility = if (state.loggingIn) View.VISIBLE else View.GONE
                        val signedIn = !state.loggingIn && state.provider != CloudPreferences.PROVIDER_NONE
                        binding.layoutSignedOut.visibility =
                            if (!state.loggingIn && !signedIn) View.VISIBLE else View.GONE
                        binding.layoutSignedIn.visibility = if (signedIn) View.VISIBLE else View.GONE

                        if (signedIn) {
                            val isGoogle = state.provider == CloudPreferences.PROVIDER_GOOGLE
                            binding.ivConnectedProviderLogo.setImageResource(
                                if (isGoogle) {
                                    com.dogecoding.android_embedded.R.drawable.google_drive_icon
                                } else {
                                    com.dogecoding.android_embedded.R.drawable.microsoft_one_drive_icon
                                },
                            )
                            binding.tvConnectedProvider.text =
                                if (isGoogle) "Google Drive" else "Microsoft OneDrive"
                            binding.tvConnectedUsername.text = state.username.orEmpty()
                            binding.tvConnectedUsername.visibility =
                                if (state.username.isNullOrBlank()) View.GONE else View.VISIBLE
                            binding.tvConnectedFolder.text =
                                "Folder: /${state.path ?: OdoLightCloudViewModel.ROOT_FOLDER_NAME}"
                        }

                        binding.btnSyncNow.isEnabled = !state.syncing
                        binding.btnSyncNow.text = if (state.syncing) "Syncing..." else "Sync Now"
                    }
                }
                launch {
                    cloudViewModel.autoSyncEnabled.collect { enabled ->
                        suppressSwitchCallback = true
                        binding.switchAutoSync.isChecked = enabled
                        suppressSwitchCallback = false
                    }
                }
                launch {
                    combine(
                        cloudViewModel.storageUsage,
                        cloudViewModel.isLoadingStorage,
                        cloudViewModel.lastSyncEpochMs,
                        cloudViewModel.lastSyncStatus,
                    ) { usage, loading, lastTs, lastStatus ->
                        buildString {
                            when {
                                loading && usage == null -> append("Calculating cloud usage...")
                                usage != null -> {
                                    append(usage.formatDriveQuota())
                                    usage.folderBreakdown.forEach { folder ->
                                        append("\n")
                                        append(folder.formatFull())
                                    }
                                }
                                else -> append("Ready to sync odolight_config.json and Lamps/*.zip")
                            }
                            if (lastTs != null) {
                                append("\nLast synced: ")
                                append(dateFormatter.format(Date(lastTs)))
                            }
                            if (!lastStatus.isNullOrBlank()) {
                                append("\n")
                                append(lastStatus)
                            }
                        }
                    }.collect { summary ->
                        binding.tvStorageUsage.text = summary
                    }
                }
            }
        }
    }

    private fun showCloudError(provider: String?, rawError: String) {
        val freshStatus = CloudConfigChecker.inspect(requireContext())
        configStatus = freshStatus
        applyCloudConfigStatus(freshStatus)

        CloudConfigChecker.logDiagnostics(
            status = freshStatus,
            reason = "Auth error (${provider ?: "unknown"})",
            rawError = rawError,
        )

        val detailedMessage = CloudConfigChecker.formatAuthError(
            provider = provider,
            rawError = rawError,
            status = freshStatus,
        )
        binding.tvCloudError.text = detailedMessage
        binding.tvCloudError.visibility = View.VISIBLE

        val toastSummary = detailedMessage.lineSequence().firstOrNull().orEmpty().ifBlank { rawError }
        Toast.makeText(requireContext(), toastSummary, Toast.LENGTH_LONG).show()
    }

    private fun applyCloudConfigStatus(status: CloudConfigStatus) {
        binding.btnSigninGoogle.isEnabled = status.googleDriveConfigured
        binding.btnSigninGoogle.text = if (status.googleDriveConfigured) {
            "Sign in with Google Drive"
        } else {
            "Google Drive (fix OAuth config)"
        }

        binding.btnSigninOnedrive.isEnabled = status.oneDriveConfigured
        binding.btnSigninOnedrive.text = if (status.oneDriveConfigured) {
            "Sign in with Microsoft OneDrive"
        } else {
            "Microsoft OneDrive (fix OAuth config)"
        }

        val showNotice = status.anyMissing || status.hasAnyWarnings
        if (showNotice) {
            binding.cardCredentialsNotice.visibility = View.VISIBLE
            binding.tvCredentialsNoticeTitle.text = if (status.anyMissing) {
                "Cloud OAuth configuration required"
            } else {
                "Cloud OAuth configuration warnings"
            }
            binding.tvCredentialsNoticeBody.text = buildString {
                if (status.anyMissing) {
                    append(
                        "Cloud credentials are excluded from the public repo (all local lamp & " +
                            "optical odometry features work offline). Fix the items below and see " +
                            "Android/OdoLight/README.md:\n",
                    )
                }
                if (status.google.issues.isNotEmpty() || status.google.warnings.isNotEmpty()) {
                    append("\n[Google Drive]")
                    status.google.issues.forEach { append("\n• ").append(it) }
                    status.google.warnings.forEach { append("\n! ").append(it) }
                }
                if (status.oneDrive.issues.isNotEmpty() || status.oneDrive.warnings.isNotEmpty()) {
                    append("\n\n[Microsoft OneDrive]")
                    status.oneDrive.issues.forEach { append("\n• ").append(it) }
                    status.oneDrive.warnings.forEach { append("\n! ").append(it) }
                }
                append("\n\n")
                append(CloudConfigChecker.formatSigningDetails(status))
            }.trim()
        } else {
            binding.cardCredentialsNotice.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private data class CloudConnectionUi(
        val provider: String,
        val username: String?,
        val path: String?,
        val loggingIn: Boolean,
        val syncing: Boolean,
    )
}
