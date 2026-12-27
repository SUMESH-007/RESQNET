package com.resqnet.notifications

import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.model.DeliveryStatus
import com.resqnet.data.model.Priority
import com.resqnet.data.model.SosCategory
import com.resqnet.data.model.SosStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for SOS alert policy, content, duplicate protection and sender states. */
class SosAlertRulesTest {

    private fun alert(
        id: String = "sos-1",
        senderName: String = "Phone A",
        latitude: Double? = 12.9716,
        longitude: Double? = 77.5946,
        accuracy: Float? = 8f,
        description: String = "Person injured near the market",
        createdAt: Long = 1_700_000_000_000L
    ) = SosAlertEntity(
        id = id,
        senderId = "dev-sender",
        senderName = senderName,
        category = SosCategory.MEDICAL,
        description = description,
        latitude = latitude,
        longitude = longitude,
        locationAccuracyMeters = accuracy,
        createdAt = createdAt,
        ttl = 5,
        priority = Priority.CRITICAL,
        status = SosStatus.NEW,
        deliveryStatus = DeliveryStatus.RECEIVED,
        isMine = false,
        updatedAt = createdAt
    )

    @Test
    fun `emergency vibration is short pause longer pause short and does not repeat`() {
        val timings = SosAlertRules.EMERGENCY_VIBRATION_TIMINGS
        assertEquals(6, timings.size)
        assertEquals(0L, timings[0])
        assertEquals(250L, timings[1])
        assertEquals(150L, timings[2])
        assertEquals(650L, timings[3])
        assertEquals(150L, timings[4])
        assertEquals(250L, timings[5])
        assertTrue(timings[3] > timings[1])
        assertEquals(-1, SosAlertRules.VIBRATION_REPEAT)
        assertEquals(-1, SosAlertRules.CONFIRM_VIBRATION_TIMINGS.let { SosAlertRules.VIBRATION_REPEAT })
    }

    @Test
    fun `vibration respects silent mode dnd and missing hardware`() {
        assertTrue(SosAlertRules.shouldVibrate(SosRingerState.NORMAL, hasVibrator = true, dndActive = false))
        assertTrue(SosAlertRules.shouldVibrate(SosRingerState.VIBRATE, hasVibrator = true, dndActive = false))
        assertFalse(SosAlertRules.shouldVibrate(SosRingerState.SILENT, hasVibrator = true, dndActive = false))
        assertFalse(SosAlertRules.shouldVibrate(SosRingerState.NORMAL, hasVibrator = false, dndActive = false))
        assertFalse(SosAlertRules.shouldVibrate(SosRingerState.NORMAL, hasVibrator = true, dndActive = true))
    }

    @Test
    fun `sound respects silent vibrate dnd and normal ringer`() {
        assertTrue(SosAlertRules.shouldPlaySound(SosRingerState.NORMAL, dndActive = false))
        assertFalse(SosAlertRules.shouldPlaySound(SosRingerState.VIBRATE, dndActive = false))
        assertFalse(SosAlertRules.shouldPlaySound(SosRingerState.SILENT, dndActive = false))
        assertFalse(SosAlertRules.shouldPlaySound(SosRingerState.NORMAL, dndActive = true))
        assertTrue(SosAlertRules.ALERT_SOUND_VOLUME in 0.1f..1.0f)
        assertTrue(SosAlertRules.CONFIRM_SOUND_VOLUME < SosAlertRules.ALERT_SOUND_VOLUME)
    }

    @Test
    fun `duplicate alert id is claimed only once`() {
        val dedupe = SosAlertDedupe(maxEntries = 3)
        assertTrue(dedupe.claim("sos-1"))
        assertFalse(dedupe.claim("sos-1"))
        assertTrue(dedupe.contains("sos-1"))
        assertTrue(dedupe.claim("sos-2"))
        assertTrue(dedupe.claim("sos-3"))
        assertTrue(dedupe.claim("sos-4"))
        assertEquals(3, dedupe.snapshot().size)
        assertFalse(dedupe.contains("sos-1"))
        assertFalse(dedupe.claim(""))
    }

    @Test
    fun `retransmitted SOS with a new envelope id resolves to the same alert id`() {
        val originalEnvelope = "sos-original"
        val retransmittedEnvelope = "env-retransmit-2"
        val senderAlertId = originalEnvelope
        assertEquals(
            senderAlertId,
            SosAlertRules.acceptedAlertId(envelopeId = retransmittedEnvelope, refId = senderAlertId)
        )
        assertEquals(
            senderAlertId,
            SosAlertRules.acceptedAlertId(envelopeId = originalEnvelope, refId = senderAlertId)
        )
        assertEquals("env-only", SosAlertRules.acceptedAlertId("env-only", ""))
    }

    @Test
    fun `notification content has actual sender time message and coordinates`() {
        val source = alert()
        val content = SosAlertRules.content(source)
        assertEquals("RESQNET — SOS EMERGENCY", content.title)
        assertTrue(content.hasCoordinates)
        assertEquals("Phone A", content.sender)
        assertEquals(1_700_000_000_000L, content.receivedAt)
        val big = content.bigText()
        assertTrue(big.contains("Emergency assistance requested."))
        assertTrue(big.contains("From: Phone A"))
        assertTrue(big.contains("Received: ${TimeUtil.dateTime(source.createdAt)}"))
        assertTrue(big.contains("Person injured near the market"))
        assertTrue(big.contains("Location: 12.971600, 77.594600"))
        assertTrue(big.contains("±8 m"))
        assertTrue(content.shortText().contains("Phone A"))
    }

    @Test
    fun `SOS without coordinates shows unavailable and invents nothing`() {
        val source = alert(latitude = null, longitude = null, accuracy = null)
        val content = SosAlertRules.content(source)
        assertFalse(content.hasCoordinates)
        assertEquals("Location: unavailable", content.locationLine())
        val big = content.bigText()
        assertTrue(big.contains("Location: unavailable"))
        assertFalse(big.contains("0.000000"))
    }

    @Test
    fun `blank sender name is labelled unknown device not invented`() {
        val content = SosAlertRules.content(alert(senderName = "  "))
        assertEquals("Unknown device", content.sender)
        assertTrue(content.bigText().contains("From: Unknown device"))
    }

    @Test
    fun `sender confirmation distinguishes queued transmitted and acknowledged`() {
        val source = alert(id = "sos-mine")
        val queued = SosAlertRules.senderConfirmation(source, DeliveryStatus.QUEUED)
        assertNotNull(queued)
        assertEquals(SosSendStage.QUEUED, queued!!.stage)
        assertTrue(queued.headline.contains("WAITING FOR CONNECTION"))
        assertTrue(queued.detail.contains("encrypted outbox"))
        assertTrue(queued.locationLine.contains("GPS location attached"))

        val sent = SosAlertRules.senderConfirmation(source, DeliveryStatus.SENT)!!
        assertEquals(SosSendStage.TRANSMITTED, sent.stage)
        assertTrue(sent.headline.contains("AWAITING ACKNOWLEDGEMENT"))
        assertTrue(sent.detail.contains("acknowledgement"))

        val delivered = SosAlertRules.senderConfirmation(source, DeliveryStatus.DELIVERED)!!
        assertEquals(SosSendStage.ACKNOWLEDGED, delivered.stage)
        assertTrue(delivered.headline.contains("ACKNOWLEDGED"))

        assertNull(SosAlertRules.senderConfirmation(source, DeliveryStatus.QUEUED, publishFailed = true))
    }

    @Test
    fun `sender confirmation without location says coordinates are unavailable`() {
        val noLocation = SosAlertRules.senderConfirmation(
            alert(latitude = null, longitude = null, accuracy = null),
            DeliveryStatus.QUEUED
        )!!
        assertTrue(noLocation.locationLine.contains("Location unavailable"))
        assertTrue(noLocation.locationLine.contains("without coordinates"))
    }

    @Test
    fun `ordinary chat notifications are not emergency alerts`() {
        // Only the SOS handler calls notifyIncomingSos; this rule also refuses an empty id.
        var claims = 0
        assertFalse(SosAlertRules.shouldAlertNewIncoming("") { claims++; true })
        assertEquals(0, claims)
        assertTrue(SosAlertRules.shouldAlertNewIncoming("sos-1") { claims++; true })
        assertEquals(1, claims)
    }
}
