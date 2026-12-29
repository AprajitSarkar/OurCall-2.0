package com.example.call

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioEndpointType {
    SPEAKER,
    EARPIECE,
    WIRED_HEADSET,
    BLUETOOTH,
    USB_HEADSET
}

data class AudioEndpoint(
    val id: Int,
    val label: String,
    val type: AudioEndpointType,
    val isInputCapable: Boolean,
    val isOutputCapable: Boolean
)

data class AudioRouteState(
    val availableEndpoints: List<AudioEndpoint> = emptyList(),
    val activeEndpoint: AudioEndpoint? = null,
    val isSpeakerOn: Boolean = false
)

/**
 * Manages call audio input & output routing across Phone Earpiece, Speakerphone,
 * Wired/USB headsets, and multiple simultaneously connected Bluetooth earphones/mics.
 */
class AudioRouteManager(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isMonitoring = false

    private val ringerLock = Any()
    private var incomingRingtonePlayer: MediaPlayer? = null
    private var incomingRingtoneFallback: Ringtone? = null
    private var isIncomingRinging = false

    private val _state = MutableStateFlow(AudioRouteState())
    val state: StateFlow<AudioRouteState> = _state.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshEndpoints()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshEndpoints()
        }
    }

    private var commDeviceListener: Any? = null
    private var audioFocusRequest: Any? = null
    private var preferSpeakerForCurrentCall = true
    private var preferredOutputTypeForCall: AudioEndpointType? = null
    private var lastSelectedEndpointId: Int? = null
    private var lastSelectedEndpointType: AudioEndpointType? = null
    private var lastManualSelectionAtMs: Long = 0L

    @Volatile
    private var isCallActive: Boolean = false

    @Volatile
    private var userMicMuted: Boolean = false

    @Volatile
    var onAudioFocusRestored: (() -> Unit)? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (!isCallActive) return@OnAudioFocusChangeListener
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK -> {
                mainHandler.post {
                    if (!isCallActive) return@post
                    ensureActiveRoute()
                    onAudioFocusRestored?.invoke()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Screen share / app switch / notification briefly stole focus; reclaim gently if call is still live
                mainHandler.postDelayed({
                    if (!isCallActive) return@postDelayed
                    if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                        requestVoiceAudioFocus()
                        ensureActiveRoute()
                        onAudioFocusRestored?.invoke()
                    }
                }, 1_100L)
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                mainHandler.postDelayed({
                    if (!isCallActive) return@postDelayed
                    requestVoiceAudioFocus()
                    ensureActiveRoute()
                    onAudioFocusRestored?.invoke()
                }, 1_600L)
            }
        }
    }

    fun setUserMicMuted(muted: Boolean) {
        userMicMuted = muted
    }

    /**
     * Returns the best matching non-earpiece AudioDeviceInfo for `USAGE_MEDIA` screen-share
     * audio so it follows Bluetooth / Wired Headset / USB / Speaker cleanly.
     */
    fun getPreferredMediaOutputDevice(): AudioDeviceInfo? {
        return try {
            val activeType = _state.value.activeEndpoint?.type ?: return null
            if (activeType == AudioEndpointType.EARPIECE) return null
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            when (activeType) {
                AudioEndpointType.BLUETOOTH -> outputs.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
                }
                AudioEndpointType.WIRED_HEADSET -> outputs.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                }
                AudioEndpointType.USB_HEADSET -> outputs.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE
                }
                AudioEndpointType.SPEAKER -> outputs.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                AudioEndpointType.EARPIECE -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun requestVoiceAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonVoiceAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                (audioFocusRequest as? AudioFocusRequest)?.let {
                    audioManager.abandonAudioFocusRequest(it)
                }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(focusChangeListener)
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Plays the system default incoming call ringtone and/or vibration strictly matching
     * the Android device's current ringer mode:
     * - RINGER_MODE_NORMAL: Loops default call ringtone (+ vibrates if system "Vibrate for calls" is enabled)
     * - RINGER_MODE_VIBRATE: Vibrates only (no sound)
     * - RINGER_MODE_SILENT / Total Silence DND: Completely silent, no vibration
     */
    fun startIncomingRinging() {
        synchronized(ringerLock) {
            stopIncomingRingingLocked()
            val notifManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (notifManager?.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE) {
                return
            }

            val ringerMode = try {
                audioManager.ringerMode
            } catch (_: Exception) {
                AudioManager.RINGER_MODE_NORMAL
            }

            when (ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> {
                    // Respect system Silent mode strictly: no sound, no vibration.
                    return
                }
                AudioManager.RINGER_MODE_VIBRATE -> {
                    isIncomingRinging = true
                    startIncomingVibrationLocked()
                }
                AudioManager.RINGER_MODE_NORMAL -> {
                    isIncomingRinging = true
                    startIncomingRingtoneAudioLocked()
                    if (shouldVibrateInNormalRingerMode()) {
                        startIncomingVibrationLocked()
                    }
                }
            }
        }
    }

    fun startIncomingVibrationOnly() {
        synchronized(ringerLock) {
            val notifManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (notifManager?.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE) {
                return
            }
            val ringerMode = try {
                audioManager.ringerMode
            } catch (_: Exception) {
                AudioManager.RINGER_MODE_NORMAL
            }
            if (ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return
            }
            isIncomingRinging = true
            startIncomingVibrationLocked()
        }
    }

    fun stopIncomingRinging() {
        synchronized(ringerLock) {
            stopIncomingRingingLocked()
        }
    }

    private fun stopIncomingRingingLocked() {
        isIncomingRinging = false
        try {
            incomingRingtonePlayer?.apply {
                if (isPlaying) stop()
                reset()
                release()
            }
        } catch (_: Exception) {
        }
        incomingRingtonePlayer = null

        try {
            incomingRingtoneFallback?.stop()
        } catch (_: Exception) {
        }
        incomingRingtoneFallback = null

        try {
            getSystemVibrator()?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun startIncomingRingtoneAudioLocked() {
        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return

        val ringAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // Prefer MediaPlayer on USAGE_NOTIFICATION_RINGTONE for reliable looping across all OEMs
        val startedMediaPlayer = try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(ringAttrs)
                setDataSource(appContext, ringtoneUri)
                isLooping = true
                prepare()
                start()
            }
            incomingRingtonePlayer = mp
            true
        } catch (_: Exception) {
            false
        }

        if (!startedMediaPlayer) {
            try {
                val ringtone = RingtoneManager.getRingtone(appContext, ringtoneUri)
                if (ringtone != null) {
                    ringtone.audioAttributes = ringAttrs
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.isLooping = true
                    }
                    ringtone.play()
                    incomingRingtoneFallback = ringtone
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun shouldVibrateInNormalRingerMode(): Boolean {
        return try {
            val sysSetting = Settings.System.getInt(appContext.contentResolver, "vibrate_when_ringing", -1)
            if (sysSetting != -1) {
                sysSetting != 0
            } else {
                val ringIntensity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Settings.System.getInt(appContext.contentResolver, "ring_vibration_intensity", 1)
                } else {
                    1
                }
                ringIntensity > 0
            }
        } catch (_: Exception) {
            true
        }
    }

    private fun startIncomingVibrationLocked() {
        val vibrator = getSystemVibrator() ?: return
        if (!vibrator.hasVibrator()) return
        val pattern = longArrayOf(0L, 700L, 500L)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_RINGTONE)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttrs)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, 0)
            }
        } catch (_: Exception) {
        }
    }

    private fun getSystemVibrator(): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    fun startForCall(
        defaultToSpeaker: Boolean,
        preferredOutputType: AudioEndpointType? = null
    ) {
        stopIncomingRinging()
        isCallActive = true
        userMicMuted = false
        preferSpeakerForCurrentCall = defaultToSpeaker
        preferredOutputTypeForCall = preferredOutputType
        lastSelectedEndpointId = null
        lastSelectedEndpointType = preferredOutputType
        lastManualSelectionAtMs = 0L
        requestVoiceAudioFocus()
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isMicrophoneMute = false
        } catch (_: Exception) {
        }
        if (!isMonitoring) {
            isMonitoring = true
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val listener = AudioManager.OnCommunicationDeviceChangedListener {
                    refreshEndpoints()
                }
                commDeviceListener = listener
                try {
                    audioManager.addOnCommunicationDeviceChangedListener(
                        { command -> mainHandler.post(command) },
                        listener
                    )
                } catch (_: Exception) {
                }
            }
        }
        applyPreferredRoute(defaultToSpeaker, preferredOutputType)
    }

    /**
     * Re-asserts MODE_IN_COMMUNICATION, unmuted mic, and the active communication device
     * once WebRTC transitions to CONNECTED so OEM audio policies never drop call audio.
     */
    fun ensureActiveRoute() {
        if (!isCallActive) return
        val modeNeedsFix = try {
            audioManager.mode != AudioManager.MODE_IN_COMMUNICATION
        } catch (_: Exception) {
            false
        }
        val targetId = lastSelectedEndpointId
        val deviceNeedsFix = if (targetId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                audioManager.communicationDevice?.id != targetId
            } catch (_: Exception) {
                false
            }
        } else {
            targetId == null
        }

        try {
            if (modeNeedsFix) {
                requestVoiceAudioFocus()
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            }
            if (!userMicMuted && audioManager.isMicrophoneMute) {
                audioManager.isMicrophoneMute = false
            }
        } catch (_: Exception) {
        }

        if (!deviceNeedsFix && !modeNeedsFix) return
        if (targetId != null) {
            selectEndpoint(targetId)
        } else {
            applyPreferredRoute(preferSpeakerForCurrentCall, preferredOutputTypeForCall)
        }
    }

    private fun applyPreferredRoute(
        defaultToSpeaker: Boolean,
        preferredOutputType: AudioEndpointType? = preferredOutputTypeForCall
    ) {
        refreshEndpoints()
        val current = _state.value.availableEndpoints
        val savedMatch = preferredOutputType?.let { wanted ->
            current.firstOrNull { it.type == wanted }
        }
        val preferred = savedMatch ?: current.firstOrNull {
            it.type == AudioEndpointType.BLUETOOTH ||
                it.type == AudioEndpointType.WIRED_HEADSET ||
                it.type == AudioEndpointType.USB_HEADSET
        } ?: if (defaultToSpeaker) {
            current.firstOrNull { it.type == AudioEndpointType.SPEAKER }
        } else {
            current.firstOrNull { it.type == AudioEndpointType.EARPIECE }
                ?: current.firstOrNull { it.type == AudioEndpointType.SPEAKER }
        }
        if (preferred != null) {
            selectEndpoint(preferred.id)
        } else {
            setLegacySpeaker(defaultToSpeaker)
            refreshEndpoints()
        }
    }

    fun stopAfterCall() {
        isCallActive = false
        userMicMuted = false
        stopIncomingRinging()
        if (isMonitoring) {
            isMonitoring = false
            try {
                audioManager.unregisterAudioDeviceCallback(deviceCallback)
            } catch (_: Exception) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (commDeviceListener as? AudioManager.OnCommunicationDeviceChangedListener)?.let {
                    try {
                        audioManager.removeOnCommunicationDeviceChangedListener(it)
                    } catch (_: Exception) {
                    }
                }
                commDeviceListener = null
                try {
                    audioManager.clearCommunicationDevice()
                } catch (_: Exception) {
                }
            } else {
                @Suppress("DEPRECATION")
                try {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = false
                } catch (_: Exception) {
                }
            }
        }
        try {
            audioManager.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        }
        abandonVoiceAudioFocus()
        lastSelectedEndpointId = null
        lastSelectedEndpointType = null
        preferredOutputTypeForCall = null
        lastManualSelectionAtMs = 0L
        _state.value = AudioRouteState()
    }

    fun toggleSpeaker(): Boolean {
        refreshEndpoints()
        val currentlySpeaker = _state.value.isSpeakerOn
        val endpoints = _state.value.availableEndpoints
        if (currentlySpeaker) {
            val fallback = endpoints.firstOrNull {
                it.type == AudioEndpointType.BLUETOOTH ||
                    it.type == AudioEndpointType.WIRED_HEADSET ||
                    it.type == AudioEndpointType.USB_HEADSET ||
                    it.type == AudioEndpointType.EARPIECE
            }
            if (fallback != null) {
                selectEndpoint(fallback.id)
            } else {
                setLegacySpeaker(false)
            }
            return false
        } else {
            val speaker = endpoints.firstOrNull { it.type == AudioEndpointType.SPEAKER }
            if (speaker != null) {
                selectEndpoint(speaker.id)
            } else {
                setLegacySpeaker(true)
            }
            return true
        }
    }

    fun selectEndpoint(endpointId: Int) {
        val knownEndpoint = _state.value.availableEndpoints.firstOrNull { it.id == endpointId }
        lastSelectedEndpointId = endpointId
        if (knownEndpoint != null) {
            lastSelectedEndpointType = knownEndpoint.type
        }
        lastManualSelectionAtMs = System.currentTimeMillis()

        // Emit immediate optimistic active state so the UI checkmark moves instantly without snapping back
        if (knownEndpoint != null) {
            _state.value = _state.value.copy(
                activeEndpoint = knownEndpoint,
                isSpeakerOn = knownEndpoint.type == AudioEndpointType.SPEAKER
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val commDevices = try {
                audioManager.availableCommunicationDevices
            } catch (_: Exception) {
                emptyList()
            }
            val target = commDevices.firstOrNull { it.id == endpointId }
                ?: knownEndpoint?.let { ep -> commDevices.firstOrNull { mapDeviceType(it.type) == ep.type } }
            if (target != null) {
                lastSelectedEndpointId = target.id
                mapDeviceType(target.type)?.let { lastSelectedEndpointType = it }
                try {
                    val ok = audioManager.setCommunicationDevice(target)
                    if (!ok) {
                        if (target.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                            setLegacySpeaker(true)
                        } else if (target.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                            setLegacySpeaker(false)
                        }
                    }
                } catch (_: Exception) {
                    if (target.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                        setLegacySpeaker(true)
                    } else if (target.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                        setLegacySpeaker(false)
                    }
                }
            } else {
                if (knownEndpoint?.type == AudioEndpointType.SPEAKER) setLegacySpeaker(true)
                else if (knownEndpoint?.type == AudioEndpointType.EARPIECE) setLegacySpeaker(false)
            }
        } else {
            when (knownEndpoint?.type) {
                AudioEndpointType.SPEAKER -> setLegacySpeaker(true)
                AudioEndpointType.BLUETOOTH -> {
                    @Suppress("DEPRECATION")
                    try {
                        audioManager.isSpeakerphoneOn = false
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    } catch (_: Exception) {
                    }
                }
                else -> setLegacySpeaker(false)
            }
        }
        refreshEndpoints()
        // Re-verify once Android's asynchronous setCommunicationDevice settles
        mainHandler.postDelayed({ refreshEndpoints() }, 320L)
    }

    @Suppress("DEPRECATION")
    private fun setLegacySpeaker(enabled: Boolean) {
        try {
            if (enabled) {
                audioManager.stopBluetoothSco()
                audioManager.isBluetoothScoOn = false
            }
            audioManager.isSpeakerphoneOn = enabled
        } catch (_: Exception) {
        }
    }

    fun refreshEndpoints() {
        val list = mutableListOf<AudioEndpoint>()
        var activeId: Int? = null

        var activeTypeFromSystem: AudioEndpointType? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val commDevices = try {
                audioManager.availableCommunicationDevices
            } catch (_: Exception) {
                emptyList()
            }
            val currentComm = try {
                audioManager.communicationDevice
            } catch (_: Exception) {
                null
            }
            activeId = currentComm?.id
            activeTypeFromSystem = currentComm?.let { mapDeviceType(it.type) }

            val inputs = try {
                audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).map { it.type }.toSet()
            } catch (_: Exception) {
                emptySet()
            }

            commDevices.forEach { dev ->
                val endpointType = mapDeviceType(dev.type) ?: return@forEach
                val friendlyName = buildFriendlyLabel(dev, endpointType)
                list.add(
                    AudioEndpoint(
                        id = dev.id,
                        label = friendlyName,
                        type = endpointType,
                        isInputCapable = dev.isSource || hasMatchingMic(dev.type, inputs),
                        isOutputCapable = true
                    )
                )
            }
        } else {
            val outputs = try {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            } catch (_: Exception) {
                emptyArray()
            }
            val seenTypes = mutableSetOf<AudioEndpointType>()
            outputs.forEach { dev ->
                val endpointType = mapDeviceType(dev.type) ?: return@forEach
                if (endpointType == AudioEndpointType.BLUETOOTH || seenTypes.add(endpointType)) {
                    list.add(
                        AudioEndpoint(
                            id = dev.id,
                            label = buildFriendlyLabel(dev, endpointType),
                            type = endpointType,
                            isInputCapable = true,
                            isOutputCapable = true
                        )
                    )
                }
            }
            @Suppress("DEPRECATION")
            val activeType = when {
                audioManager.isBluetoothScoOn -> AudioEndpointType.BLUETOOTH
                audioManager.isSpeakerphoneOn -> AudioEndpointType.SPEAKER
                else -> AudioEndpointType.EARPIECE
            }
            activeTypeFromSystem = activeType
            activeId = list.firstOrNull { it.type == activeType }?.id
        }

        // Ensure Speaker & Earpiece are always cleanly represented even on emulators
        if (list.none { it.type == AudioEndpointType.SPEAKER }) {
            list.add(
                AudioEndpoint(
                    id = -1,
                    label = "Phone Speaker",
                    type = AudioEndpointType.SPEAKER,
                    isInputCapable = true,
                    isOutputCapable = true
                )
            )
        }
        if (list.none { it.type == AudioEndpointType.EARPIECE }) {
            list.add(
                AudioEndpoint(
                    id = -2,
                    label = "Phone Earpiece",
                    type = AudioEndpointType.EARPIECE,
                    isInputCapable = true,
                    isOutputCapable = true
                )
            )
        }

        val distinctSorted = list
            .distinctBy { "${it.type}_${it.label}_${it.id}" }
            .sortedBy {
                when (it.type) {
                    AudioEndpointType.BLUETOOTH -> 0
                    AudioEndpointType.WIRED_HEADSET -> 1
                    AudioEndpointType.USB_HEADSET -> 2
                    AudioEndpointType.SPEAKER -> 3
                    AudioEndpointType.EARPIECE -> 4
                }
            }

        val manualMatch = lastSelectedEndpointId?.let { id -> distinctSorted.firstOrNull { it.id == id } }
            ?: lastSelectedEndpointType?.let { type -> distinctSorted.firstOrNull { it.type == type } }
        val systemMatch = activeId?.let { id -> distinctSorted.firstOrNull { it.id == id } }
            ?: activeTypeFromSystem?.let { type -> distinctSorted.firstOrNull { it.type == type } }

        val withinSettleWindow = (System.currentTimeMillis() - lastManualSelectionAtMs) < 1_800L
        val active = when {
            withinSettleWindow && manualMatch != null -> manualMatch
            systemMatch != null -> systemMatch
            manualMatch != null -> manualMatch
            preferSpeakerForCurrentCall -> distinctSorted.firstOrNull { it.type == AudioEndpointType.SPEAKER }
            else -> distinctSorted.firstOrNull { it.type == AudioEndpointType.EARPIECE }
                ?: distinctSorted.firstOrNull { it.type == AudioEndpointType.SPEAKER }
        }
        val isSpeaker = active?.type == AudioEndpointType.SPEAKER

        _state.value = AudioRouteState(
            availableEndpoints = distinctSorted,
            activeEndpoint = active,
            isSpeakerOn = isSpeaker
        )
    }

    private fun mapDeviceType(type: Int): AudioEndpointType? {
        return when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioEndpointType.SPEAKER
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioEndpointType.EARPIECE
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> AudioEndpointType.WIRED_HEADSET
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> AudioEndpointType.USB_HEADSET
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioEndpointType.BLUETOOTH
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    type == AudioDeviceInfo.TYPE_BLE_HEADSET
                ) {
                    AudioEndpointType.BLUETOOTH
                } else {
                    null
                }
            }
        }
    }

    private fun hasMatchingMic(outputType: Int, inputTypes: Set<Int>): Boolean {
        return when (outputType) {
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioDeviceInfo.TYPE_BLUETOOTH_SCO in inputTypes
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> AudioDeviceInfo.TYPE_WIRED_HEADSET in inputTypes
            AudioDeviceInfo.TYPE_USB_HEADSET -> AudioDeviceInfo.TYPE_USB_HEADSET in inputTypes
            else -> true
        }
    }

    private fun buildFriendlyLabel(dev: AudioDeviceInfo, type: AudioEndpointType): String {
        val product = dev.productName?.toString()?.trim().orEmpty()
        return when (type) {
            AudioEndpointType.SPEAKER -> "Speaker"
            AudioEndpointType.EARPIECE -> "Phone Earpiece"
            AudioEndpointType.WIRED_HEADSET ->
                if (product.isNotBlank() && !product.equals("Android", ignoreCase = true)) product else "Wired Headset"
            AudioEndpointType.USB_HEADSET ->
                if (product.isNotBlank()) product else "USB-C Audio"
            AudioEndpointType.BLUETOOTH ->
                if (product.isNotBlank()) product else "Bluetooth Audio"
        }
    }
}
