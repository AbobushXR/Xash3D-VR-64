package su.xash.engine.util

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager

class GyroscopeHandler(
    private val sensorManager: SensorManager,
    private val sensor: Sensor
) : Runnable {
    private var running = false

    fun start() {
        if (running) return
        running = true
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        running = false
        sensorManager.unregisterListener(this)
    }

    override fun run() {
        if (!running) return
        // TODO: мапить event.values на вращение камеры в Source‑движке
    }
}
