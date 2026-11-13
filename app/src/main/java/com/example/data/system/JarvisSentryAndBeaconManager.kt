package com.example.data.system

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Implements two hardware security & locator subsystems:
 * 1. Sentry Intruder & Anti-Theft Mode ("Jarvis activate Sentry Mode" / "Guard my phone"):
 *    Monitors hardware accelerometer delta and triggers an immediate security alarm + LED strobe if moved.
 * 2. "Where Are You Jarvis?" Audio Beacon Locator:
 *    Overrides silent/vibrate mode, raises alarm stream to 100%, flashes LED strobe, and emits an acoustic beacon.
 */
class JarvisSentryAndBeaconManager(
    private val context: Context,
    private val onSentryTriggered: (String) -> Unit = {}
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    @Volatile
    var isSentryArmed: Boolean = false
        private set

    @Volatile
    var isSentryAlarmTripped: Boolean = false
        private set

    private var baselineX = 0f
    private var baselineY = 0f
    private var baselineZ = 0f
    private var hasBaseline = false
    private var beaconOrAlarmJob: Job? = null

    fun armSentryMode(scope: CoroutineScope): String {
        val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return "Accelerometer sensor unavailable on this device"

        hasBaseline = false
        isSentryArmed = true
        isSentryAlarmTripped = false
        sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
        return "Sentry Mode ARMED · Motion anti-theft sensor active"
    }

    fun disarmSentryMode(): String {
        isSentryArmed = false
        isSentryAlarmTripped = false
        hasBaseline = false
        runCatching { sensorManager?.unregisterListener(this) }
        stopBeaconOrAlarm()
        return "Sentry Mode DISARMED"
    }

    fun triggerWhereAreYouBeacon(scope: CoroutineScope, onSpeak: (String) -> Unit): String {
        stopBeaconOrAlarm()
        runCatching {
            audioManager?.ringerMode = AudioManager.RINGER_MODE_NORMAL
            val maxAlarm = audioManager?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 7
            audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, maxAlarm, 0)
            val maxMusic = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusic, 0)
        }

        beaconOrAlarmJob = scope.launch(Dispatchers.Default) {
            val toneGen = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()
            val camId = runCatching { cameraManager?.cameraIdList?.firstOrNull() }.getOrNull()
            var torchOn = false
            try {
                repeat(12) {
                    if (!isActive) return@launch
                    toneGen?.startTone(ToneGenerator.TONE_CDMA_HIGH_L, 180)
                    torchOn = !torchOn
                    if (camId != null) {
                        runCatching { cameraManager?.setTorchMode(camId, torchOn) }
                    }
                    delay(260L)
                }
            } finally {
                if (camId != null) {
                    runCatching { cameraManager?.setTorchMode(camId, false) }
                }
                runCatching { toneGen?.release() }
            }
        }
        onSpeak("Right here, Sir. Audio and strobe beacon activated.")
        return "Audio & Strobe Beacon Active (100% Volume)"
    }

    fun stopBeaconOrAlarm() {
        beaconOrAlarmJob?.cancel()
        beaconOrAlarmJob = null
        val camId = runCatching { cameraManager?.cameraIdList?.firstOrNull() }.getOrNull()
        if (camId != null) {
            runCatching { cameraManager?.setTorchMode(camId, false) }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !isSentryArmed || isSentryAlarmTripped) return
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            if (!hasBaseline) {
                baselineX = x
                baselineY = y
                baselineZ = z
                hasBaseline = true
                return
            }
            val dx = x - baselineX
            val dy = y - baselineY
            val dz = z - baselineZ
            val delta = sqrt(dx * dx + dy * dy + dz * dz)
            if (delta > 3.2f) {
                isSentryAlarmTripped = true
                onSentryTriggered("Warning! Unauthorized physical movement detected. Security protocol engaged.")
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
