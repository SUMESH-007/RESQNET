package com.resqnet.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object IdFactory {
    fun message(): String = "msg-" + UUID.randomUUID().toString().replace("-", "").take(24)
    fun sos(): String = "sos-" + UUID.randomUUID().toString().replace("-", "").take(24)
    fun broadcast(): String = "bc-" + UUID.randomUUID().toString().replace("-", "").take(24)
    fun envelope(): String = "env-" + UUID.randomUUID().toString().replace("-", "").take(24)
    fun device(): String = "dev-" + UUID.randomUUID().toString().replace("-", "").take(20)
    fun assignment(): String = "asg-" + UUID.randomUUID().toString().replace("-", "").take(20)
    fun cancellation(): String = "cnl-" + UUID.randomUUID().toString().replace("-", "").take(20)
}

object ByteCodec {
    fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    fun fromHex(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun longToBytes(value: Long): ByteArray {
        val out = ByteArray(8)
        for (i in 0 until 8) {
            out[i] = ((value ushr (56 - 8 * i)) and 0xFF).toByte()
        }
        return out
    }

    fun bytesToLong(bytes: ByteArray, offset: Int = 0): Long {
        var value = 0L
        for (i in 0 until 8) {
            value = (value shl 8) or ((bytes[offset + i].toLong()) and 0xFF)
        }
        return value
    }

    private val HEX = "0123456789abcdef".toCharArray()
}

object TimeUtil {
    private const val TIME_PATTERN = "HH:mm"
    private const val DATE_TIME_PATTERN = "dd MMM yyyy, HH:mm"
    private const val DAY_PATTERN = "dd MMM"

    // Formatters are created per call: SimpleDateFormat is not thread-safe and it must follow the
    // locale in force when the string is produced, not the locale at class-load time.
    fun clock(timestamp: Long): String = format(TIME_PATTERN, timestamp)

    fun dateTime(timestamp: Long): String = format(DATE_TIME_PATTERN, timestamp)

    fun shortDate(timestamp: Long): String = format(DAY_PATTERN, timestamp)

    private fun format(pattern: String, timestamp: Long): String =
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(timestamp))

    fun relative(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val delta = now - timestamp
        return when {
            delta < 0 -> "in the future"
            delta < 60_000 -> "just now"
            delta < 3_600_000 -> "${delta / 60_000} min ago"
            delta < 86_400_000 -> "${delta / 3_600_000} h ago"
            else -> "${delta / 86_400_000} d ago"
        }
    }

    fun duration(ms: Long): String {
        val minutes = ms / 60_000
        return when {
            minutes < 60 -> "$minutes min"
            minutes < 1_440 -> "${minutes / 60} h"
            else -> "${minutes / 1_440} d"
        }
    }

    fun isSameDay(a: Long, b: Long): Boolean {
        val ca = java.util.Calendar.getInstance()
        val cb = java.util.Calendar.getInstance()
        ca.timeInMillis = a
        cb.timeInMillis = b
        return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) &&
            ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
    }
}

object Formatters {
    fun coordinates(latitude: Double?, longitude: Double?): String {
        if (latitude == null || longitude == null) return "Location unavailable"
        // Six decimals is about 0.11 m at the equator. The stored value keeps full precision; this is
        // only the printed form, and distance is always calculated from the unrounded numbers.
        return String.format(Locale.US, "%.6f, %.6f", latitude, longitude)
    }

    fun coordinatesShort(latitude: Double?, longitude: Double?): String {
        if (latitude == null || longitude == null) return "--"
        return String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
    }

    fun accuracy(meters: Float?): String =
        if (meters == null || meters <= 0f) "unknown" else String.format(Locale.US, "±%.0f m", meters)
}
