package com.resqnet.core

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Base64 helper that works on API 24+ (java.util.Base64 requires API 26). */
@OptIn(ExperimentalEncodingApi::class)
object B64 {
    fun encode(bytes: ByteArray): String = Base64.Default.encode(bytes)
    fun decode(value: String): ByteArray? = runCatching { Base64.Default.decode(value) }.getOrNull()
    fun encodeNoPadding(bytes: ByteArray): String = Base64.Default.encode(bytes).trimEnd('=')
}
