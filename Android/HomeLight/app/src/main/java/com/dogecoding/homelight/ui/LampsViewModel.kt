package com.dogecoding.homelight.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dogecoding.homelight.HomeLightApp
import com.dogecoding.homelight.data.LampDetail
import com.dogecoding.homelight.data.LampIconStorage
import com.dogecoding.homelight.data.LampSummary
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import com.dogecoding.homelight.protocol.LampType
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LampsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as HomeLightApp
    private val repository = app.repository
    val iconStorage: LampIconStorage = app.iconStorage

    val lamps: StateFlow<List<LampSummary>> = repository.lampsWithSummary
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    fun observeLampDetail(lampId: String): Flow<LampDetail?> =
        repository.observeLampDetail(lampId)

    fun updateLamp(
        lampId: String,
        name: String,
        location: String,
        lampType: LampType,
        hardwareSummary: String,
        notes: String,
        preferredBlobLayout: BlobLayoutPreset,
        iconRef: String?,
        onUpdated: (() -> Unit)? = null,
    ) {
        viewModelScope.launch {
            repository.updateLamp(
                lampId = lampId,
                name = name,
                location = location,
                lampType = lampType,
                hardwareSummary = hardwareSummary,
                notes = notes,
                preferredBlobLayout = preferredBlobLayout,
                iconRef = iconRef,
            )
            onUpdated?.invoke()
        }
    }

    fun updateLampBasics(
        lampId: String,
        name: String,
        location: String,
        onUpdated: (() -> Unit)? = null,
    ) {
        viewModelScope.launch {
            repository.updateLampBasics(
                lampId = lampId,
                name = name,
                location = location,
            )
            onUpdated?.invoke()
        }
    }

    fun updateLampIcon(
        lampId: String,
        sourceUri: Uri,
        onSaved: ((Boolean) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            val ok = repository.updateLampIconFromUri(lampId, sourceUri)
            onSaved?.invoke(ok)
        }
    }

    fun clearLampIcon(lampId: String) {
        viewModelScope.launch {
            repository.clearLampIcon(lampId)
        }
    }

    fun removeLamp(lampId: String, onRemoved: (() -> Unit)? = null) {
        viewModelScope.launch {
            repository.removeLamp(lampId)
            onRemoved?.invoke()
        }
    }

    fun saveScannedOpticalPacket(
        dump: CapturedOdometryDump,
        onResolved: ((com.dogecoding.homelight.data.HomeLightRepository.ResolvedOpticalCapture) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            val resolved = repository.resolveAndSaveOpticalCapture(dump)
            onResolved?.invoke(resolved)
        }
    }

    fun saveOpticalCapture(
        lampId: String,
        dump: CapturedOdometryDump,
        onSaved: (() -> Unit)? = null,
    ) {
        viewModelScope.launch {
            repository.saveOpticalCapture(lampId, dump)
            onSaved?.invoke()
        }
    }

    fun clearCaptureHistory(lampId: String, onCleared: (() -> Unit)? = null) {
        viewModelScope.launch {
            repository.clearCaptureHistory(lampId)
            onCleared?.invoke()
        }
    }

    private var simulatedScanCounter = 0

    fun simulateOpticalScan(
        onResolved: ((CapturedOdometryDump, com.dogecoding.homelight.data.HomeLightRepository.ResolvedOpticalCapture) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            simulatedScanCounter += 1
            val dump = com.dogecoding.homelight.data.DemoLampSeeder.createSimulatedScanDump(
                scanSequence = simulatedScanCounter,
            )
            val resolved = repository.resolveAndSaveOpticalCapture(dump)
            onResolved?.invoke(dump, resolved)
        }
    }

    fun restoreShippedDemoLamps(onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            repository.restoreShippedDemoLamps()
            onDone?.invoke()
        }
    }
}
