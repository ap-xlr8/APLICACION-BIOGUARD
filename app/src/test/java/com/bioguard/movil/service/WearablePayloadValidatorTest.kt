package com.bioguard.movil.service

import com.bioguard.movil.network.HeartbeatRequest
import com.bioguard.movil.network.LecturaSensorRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearablePayloadValidatorTest {
    @Test
    fun `accepts supported durable telemetry`() {
        val reading = LecturaSensorRequest(
            pulsoBpm = 72.0,
            temperaturaC = 0.0,
            sudoracionGsr = 0.0,
            hrv = 41.2,
            spo2 = null,
            pasos = 123,
            timestamp = "2026-08-09T18:20:30Z"
        )
        assertTrue(WearablePayloadValidator.isValid(reading))
        assertTrue(WearablePayloadValidator.isAllowedPath("/bioguard/telemetry/42"))
    }

    @Test
    fun `rejects non finite and physiologically impossible readings`() {
        assertFalse(
            WearablePayloadValidator.isValid(
                LecturaSensorRequest(
                    pulsoBpm = Double.NaN,
                    temperaturaC = 36.5,
                    sudoracionGsr = 1.0,
                    hrv = null,
                    spo2 = null,
                    pasos = null,
                    timestamp = "2026-08-09T18:20:30Z"
                )
            )
        )
        assertFalse(
            WearablePayloadValidator.isValid(
                LecturaSensorRequest(
                    pulsoBpm = 72.0,
                    temperaturaC = 36.5,
                    sudoracionGsr = 1.0,
                    hrv = null,
                    spo2 = 140.0,
                    pasos = null,
                    timestamp = "2026-08-09T18:20:30Z"
                )
            )
        )
    }

    @Test
    fun `rejects unknown or prefix-confused paths`() {
        assertFalse(WearablePayloadValidator.isAllowedPath("/bioguard/telemetryevil/42"))
        assertFalse(WearablePayloadValidator.isAllowedPath("/commands/alert"))
        assertTrue(WearablePayloadValidator.isAllowedPath("/bioguard/pair/ack"))
    }

    @Test
    fun `bounds heartbeat metadata`() {
        assertTrue(WearablePayloadValidator.isValid(HeartbeatRequest(bateria = 80, sensoresActivos = listOf("pulso", "hrv"))))
        assertFalse(WearablePayloadValidator.isValid(HeartbeatRequest(bateria = 101)))
        assertFalse(WearablePayloadValidator.isValid(HeartbeatRequest(sensoresActivos = listOf("x".repeat(65)))))
    }
}
