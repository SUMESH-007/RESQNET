package com.resqnet.location

import android.content.Context
import android.os.BatteryManager

/** Reads the real battery percentage from the platform. Returns null when it is not reported. */
object BatteryInfo {
    fun percent(context: Context): Int? = runCatching {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val value = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        EmergencyLocationRules.sanitizeBatteryPercent(value)
    }.getOrNull()
}
