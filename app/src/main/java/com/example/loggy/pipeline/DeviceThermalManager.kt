package com.example.loggy.pipeline

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.HardwarePropertiesManager
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class DeviceThermalInfo(
    val cpuTempC: Float? = null,
    val cpuThermalStatus: String? = null,
    val batteryTempC: Float? = null
) {
    val isCpuAvailable: Boolean
        get() = cpuTempC != null || cpuThermalStatus != null

    val isBatteryAvailable: Boolean
        get() = batteryTempC != null
}

class DeviceThermalManager(private val context: Context) {

    private val _thermalInfo = MutableStateFlow(DeviceThermalInfo())
    val thermalInfo: StateFlow<DeviceThermalInfo> = _thermalInfo.asStateFlow()

    private var scope: CoroutineScope? = null
    private var isRunning = false

    private val hardwarePropertiesManager: HardwarePropertiesManager? by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.getSystemService(Context.HARDWARE_PROPERTIES_SERVICE) as? HardwarePropertiesManager
            } else null
        } catch (e: Exception) {
            null
        }
    }

    private val powerManager: PowerManager? by lazy {
        try {
            context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        } catch (e: Exception) {
            null
        }
    }

    // Cache sysfs CPU thermal paths if accessible
    private val readableCpuThermalFiles: List<File> by lazy {
        findReadableCpuThermalPaths()
    }

    fun start() {
        if (isRunning) return
        isRunning = true
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        scope?.launch {
            while (isActive && isRunning) {
                try {
                    val info = sampleThermalData()
                    _thermalInfo.value = info
                } catch (e: Exception) {
                    Log.w("DeviceThermalManager", "Error sampling thermal data: ${e.message}")
                }
                delay(2500L)
            }
        }
    }

    fun stop() {
        isRunning = false
        scope?.cancel()
        scope = null
    }

    private fun sampleThermalData(): DeviceThermalInfo {
        val batteryTemp = readBatteryTemperature()
        val (cpuTemp, cpuStatus) = readCpuThermalData()
        return DeviceThermalInfo(
            cpuTempC = cpuTemp,
            cpuThermalStatus = cpuStatus,
            batteryTempC = batteryTemp
        )
    }

    private fun readBatteryTemperature(): Float? {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val rawTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            if (rawTemp in 1..999) {
                rawTemp / 10.0f
            } else null
        } catch (e: Exception) {
            null
        }
    }

    private fun readCpuThermalData(): Pair<Float?, String?> {
        // 1. Try HardwarePropertiesManager
        val hwCpuTemp = readFromHardwareProperties()
        if (hwCpuTemp != null) {
            return Pair(hwCpuTemp, null)
        }

        // 2. Try Linux sysfs thermal zones
        val sysfsCpuTemp = readFromSysfs()
        if (sysfsCpuTemp != null) {
            return Pair(sysfsCpuTemp, null)
        }

        // 3. Fallback to PowerManager Thermal Status (API 29+)
        val thermalStatusStr = readThermalStatusString()
        return Pair(null, thermalStatusStr)
    }

    private fun readFromHardwareProperties(): Float? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val temps = hardwarePropertiesManager?.getDeviceTemperatures(
                    HardwarePropertiesManager.DEVICE_TEMPERATURE_CPU,
                    HardwarePropertiesManager.TEMPERATURE_CURRENT
                )
                if (temps != null && temps.isNotEmpty()) {
                    val valid = temps.filter { it in 15.0f..115.0f }
                    if (valid.isNotEmpty()) {
                        return valid.maxOrNull()
                    }
                }
            } catch (e: SecurityException) {
                // Not device owner / privileged
            } catch (e: Exception) {
                // Ignore
            }
        }
        return null
    }

    private fun readFromSysfs(): Float? {
        for (file in readableCpuThermalFiles) {
            try {
                val text = file.readText().trim()
                val rawVal = text.toFloatOrNull() ?: continue
                val tempC = if (rawVal > 1000f) rawVal / 1000f else rawVal
                if (tempC in 20.0f..115.0f) {
                    return tempC
                }
            } catch (e: Exception) {
                // Continue checking next
            }
        }
        return null
    }

    private fun findReadableCpuThermalPaths(): List<File> {
        val candidates = mutableListOf<File>()
        val thermalDir = File("/sys/class/thermal")
        if (thermalDir.exists() && thermalDir.isDirectory) {
            val zones = thermalDir.listFiles { f -> f.name.startsWith("thermal_zone") } ?: emptyArray()
            for (zone in zones) {
                val typeFile = File(zone, "type")
                val tempFile = File(zone, "temp")
                if (tempFile.exists() && tempFile.canRead()) {
                    val typeName = try {
                        if (typeFile.exists() && typeFile.canRead()) typeFile.readText().trim().lowercase() else ""
                    } catch (e: Exception) { "" }
                    
                    if (typeName.contains("cpu") || typeName.contains("soc") || 
                        typeName.contains("tsens") || typeName.contains("ap") || 
                        typeName.contains("arm") || typeName.contains("g3d") ||
                        typeName.contains("big") || typeName.contains("little") ||
                        typeName.contains("mtktscpu") || typeName.isEmpty()) {
                        candidates.add(tempFile)
                    }
                }
            }
        }
        return candidates
    }

    private fun readThermalStatusString(): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val status = powerManager?.currentThermalStatus ?: return null
                return when (status) {
                    PowerManager.THERMAL_STATUS_NONE -> "COOL"
                    PowerManager.THERMAL_STATUS_LIGHT -> "NORM"
                    PowerManager.THERMAL_STATUS_MODERATE -> "WARM"
                    PowerManager.THERMAL_STATUS_SEVERE -> "HOT"
                    PowerManager.THERMAL_STATUS_CRITICAL -> "CRIT"
                    PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERG"
                    PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUT"
                    else -> null
                }
            } catch (e: Exception) {
                null
            }
        }
        return null
    }
}
