package com.rehearsecam.perception

import android.content.Context
import android.hardware.*
import android.os.SystemClock
import com.rehearsecam.contracts.ImuObs
import kotlin.math.*

internal class MotionSensors(context: Context) : SensorEventListener, AutoCloseable {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val display = context.getSystemService(android.view.WindowManager::class.java).defaultDisplay
    private val rotation = FloatArray(9)
    private val angles = FloatArray(3)
    @Volatile private var roll = 0f
    @Volatile private var pitch = 0f
    @Volatile private var gyro = 0f
    @Volatile private var shockUntil = 0L

    init {
        listOf(Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_LINEAR_ACCELERATION).forEach { type ->
            manager.getDefaultSensor(type)?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotation, v)
                SensorManager.getOrientation(rotation, angles)
                // Gravity projected onto the screen stays well conditioned on an upright tripod.
                val gx = rotation[6].toDouble()
                val gy = rotation[7].toDouble()
                if (hypot(gx, gy) > .2) {
                    val angle = Math.toDegrees(atan2(-gx, gy)) + display.rotation * 90.0
                    roll = (((angle + 270.0) % 180.0) - 90.0).toFloat()
                }
                pitch = Math.toDegrees(angles[1].toDouble()).toFloat()
            }
            Sensor.TYPE_GYROSCOPE -> gyro = sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2])
            Sensor.TYPE_LINEAR_ACCELERATION -> if (v[0]*v[0]+v[1]*v[1]+v[2]*v[2] > 36f)
                shockUntil = event.timestamp + 200_000_000
        }
    }
    fun read() = ImuObs(roll, pitch, gyro, SystemClock.elapsedRealtimeNanos() < shockUntil)
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun close() = manager.unregisterListener(this)
}
