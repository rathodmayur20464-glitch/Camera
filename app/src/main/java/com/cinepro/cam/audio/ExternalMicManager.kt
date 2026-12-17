package com.cinepro.cam.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.cinepro.cam.model.MicDeviceItem
import com.cinepro.cam.model.MicType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors all Android audio input endpoints in real time via [AudioDeviceCallback].
 * Prioritizes external USB-C, 3.5mm wired, and Bluetooth mics over the built-in mic,
 * and resolves real hardware names ([AudioDeviceInfo.getProductName]) for the HUD & Settings.
 */
class ExternalMicManager(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _detectedMics = MutableStateFlow<List<MicDeviceItem>>(emptyList())
    val detectedMics: StateFlow<List<MicDeviceItem>> = _detectedMics.asStateFlow()

    private val _selectedMic = MutableStateFlow<MicDeviceItem?>(null)
    val selectedMic: StateFlow<MicDeviceItem?> = _selectedMic.asStateFlow()

    private val _autoLockExternal = MutableStateFlow(true)
    val autoLockExternal: StateFlow<Boolean> = _autoLockExternal.asStateFlow()

    private val _lockedMicId = MutableStateFlow<Int?>(null)
    val lockedMicId: StateFlow<Int?> = _lockedMicId.asStateFlow()

    private val deviceInfoMap = LinkedHashMap<Int, AudioDeviceInfo>()
    private var registered = false

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }
    }

    fun startMonitoring() {
        if (!registered) {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
            registered = true
        }
        refreshDevices()
    }

    fun stopMonitoring() {
        if (registered) {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
            registered = false
        }
    }

    fun setAutoLockExternal(enabled: Boolean) {
        _autoLockExternal.value = enabled
        if (enabled) {
            _lockedMicId.value = null
        }
        resolveActiveDevice()
    }

    fun lockSpecificMic(deviceId: Int) {
        _autoLockExternal.value = false
        _lockedMicId.value = deviceId
        resolveActiveDevice()
    }

    fun getActiveAudioDeviceInfo(): AudioDeviceInfo? {
        val activeId = _selectedMic.value?.id ?: return null
        return synchronized(deviceInfoMap) {
            deviceInfoMap[activeId]
        }
    }

    fun refreshDevices() {
        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val parsed = mutableListOf<MicDeviceItem>()

        synchronized(deviceInfoMap) {
            deviceInfoMap.clear()
            for (info in inputs) {
                val micType = classifyDeviceType(info.type) ?: continue
                deviceInfoMap[info.id] = info
                val rawName = info.productName?.toString()?.trim().orEmpty()
                val displayName = formatDeviceDisplayName(micType, rawName)
                parsed += MicDeviceItem(
                    id = info.id,
                    rawProductName = rawName.ifEmpty { displayName },
                    displayName = displayName,
                    type = micType,
                    isExternal = micType != MicType.INTERNAL
                )
            }
        }

        // Deduplicate multiple internal mic nodes while keeping every distinct external mic
        val externalMics = parsed
            .filter { it.isExternal }
            .sortedWith(compareByDescending<MicDeviceItem> { it.type.priority }.thenBy { it.displayName })
        val internalMic = parsed.firstOrNull { !it.isExternal }
        val finalList = buildList {
            addAll(externalMics)
            if (internalMic != null) add(internalMic)
        }

        _detectedMics.value = finalList
        resolveActiveDevice()
    }

    private fun resolveActiveDevice() {
        val list = _detectedMics.value
        if (list.isEmpty()) {
            _selectedMic.value = null
            return
        }

        val lockedId = _lockedMicId.value
        if (!_autoLockExternal.value && lockedId != null) {
            val exactMatch = list.firstOrNull { it.id == lockedId }
            if (exactMatch != null) {
                _selectedMic.value = exactMatch
                return
            }
        }

        // Auto-lock highest-priority external mic (USB-C -> 3.5mm Wired -> Bluetooth -> Internal)
        _selectedMic.value = list.firstOrNull { it.isExternal } ?: list.first()
    }

    private fun classifyDeviceType(type: Int): MicType? {
        return when {
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                type == AudioDeviceInfo.TYPE_USB_ACCESSORY -> MicType.USB

            type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> MicType.WIRED

            type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> MicType.BLUETOOTH

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                type == AudioDeviceInfo.TYPE_BLE_HEADSET -> MicType.BLUETOOTH

            type == AudioDeviceInfo.TYPE_BUILTIN_MIC -> MicType.INTERNAL

            else -> null
        }
    }

    private fun formatDeviceDisplayName(type: MicType, rawProductName: String): String {
        val cleanName = rawProductName
            .replace(Regex("\\s+"), " ")
            .trim()

        return when (type) {
            MicType.INTERNAL -> "Internal Mic"
            MicType.USB -> {
                if (cleanName.isNotEmpty() && !cleanName.equals(Build.MODEL, ignoreCase = true)) {
                    "USB-C: $cleanName"
                } else {
                    "USB-C: External Mic"
                }
            }
            MicType.WIRED -> {
                if (cleanName.isNotEmpty() && !cleanName.equals(Build.MODEL, ignoreCase = true)) {
                    "3.5mm: $cleanName"
                } else {
                    "3.5mm: Wired Mic"
                }
            }
            MicType.BLUETOOTH -> {
                if (cleanName.isNotEmpty() && !cleanName.equals(Build.MODEL, ignoreCase = true)) {
                    "BT: $cleanName"
                } else {
                    "BT: Wireless Mic"
                }
            }
        }
    }
}
