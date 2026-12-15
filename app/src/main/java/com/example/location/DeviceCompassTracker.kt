package com.example.location

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tracks real hardware device compass azimuth (0°..360° clockwise from North) using
 * Sensor.TYPE_ROTATION_VECTOR with automatic fallback to Accelerometer + Magnetometer.
 * Applies circular low-pass filtering so the AirTag-style arrow rotates smoothly with zero jitter.
 */
@Composable
fun rememberDeviceCompassHeading(enabled: Boolean): State<Float> {
    val context = LocalContext.current
    val headingState = remember { mutableFloatStateOf(0f) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            onDispose {}
        } else {
            val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            if (sensorManager == null) {
                onDispose {}
            } else {
                val rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                val magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

                val rotationMatrix = FloatArray(9)
                val remappedMatrix = FloatArray(9)
                val orientationAngles = FloatArray(3)
                var lastAccel: FloatArray? = null
                var lastMag: FloatArray? = null
                var hasInitial = false
                var smoothedSin = 0.0
                var smoothedCos = 1.0
                var lastEmitNs = 0L

                fun updateSmoothedAzimuth(rawDegrees: Float) {
                    val nowNs = System.nanoTime()
                    // Cap Compose state updates to ~30 Hz for smooth animation with minimal recomposition
                    if (hasInitial && (nowNs - lastEmitNs) < 33_000_000L) return
                    val normalized = ((rawDegrees % 360f) + 360f) % 360f
                    val rad = Math.toRadians(normalized.toDouble())
                    if (!hasInitial) {
                        smoothedSin = sin(rad)
                        smoothedCos = cos(rad)
                        hasInitial = true
                    } else {
                        val alpha = 0.22
                        smoothedSin = smoothedSin + alpha * (sin(rad) - smoothedSin)
                        smoothedCos = smoothedCos + alpha * (cos(rad) - smoothedCos)
                    }
                    val filteredDeg = ((Math.toDegrees(atan2(smoothedSin, smoothedCos)).toFloat() % 360f) + 360f) % 360f
                    headingState.floatValue = filteredDeg
                    lastEmitNs = nowNs
                }

                fun extractDisplayAdjustedAzimuth(matrix: FloatArray): Float {
                    val displayRotation = runCatching {
                        @Suppress("DEPRECATION")
                        (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation
                    }.getOrNull() ?: Surface.ROTATION_0

                    val (axisX, axisY) = when (displayRotation) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                    }
                    val ok = SensorManager.remapCoordinateSystem(matrix, axisX, axisY, remappedMatrix)
                    SensorManager.getOrientation(if (ok) remappedMatrix else matrix, orientationAngles)
                    return Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
                }

                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        when (event.sensor.type) {
                            Sensor.TYPE_ROTATION_VECTOR -> {
                                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                                updateSmoothedAzimuth(extractDisplayAdjustedAzimuth(rotationMatrix))
                            }
                            Sensor.TYPE_ACCELEROMETER -> {
                                lastAccel = event.values.clone()
                                val m = lastMag ?: return
                                if (SensorManager.getRotationMatrix(rotationMatrix, null, lastAccel, m)) {
                                    updateSmoothedAzimuth(extractDisplayAdjustedAzimuth(rotationMatrix))
                                }
                            }
                            Sensor.TYPE_MAGNETIC_FIELD -> {
                                lastMag = event.values.clone()
                                val a = lastAccel ?: return
                                if (SensorManager.getRotationMatrix(rotationMatrix, null, a, lastMag)) {
                                    updateSmoothedAzimuth(extractDisplayAdjustedAzimuth(rotationMatrix))
                                }
                            }
                        }
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }

                if (rotationVectorSensor != null) {
                    sensorManager.registerListener(listener, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
                } else {
                    if (accelSensor != null) {
                        sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
                    }
                    if (magSensor != null) {
                        sensorManager.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_UI)
                    }
                }

                onDispose {
                    sensorManager.unregisterListener(listener)
                }
            }
        }
    }

    return headingState
}
