package com.example.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class FirebaseAiErrorMapperTest {

    @Test
    fun `classifies HTTP 403 App attestation failed and blocks failover`() {
        val err = RuntimeException("Error returned from API. code: 403 body: App attestation failed.")

        assertEquals(FirebaseAiErrorKind.APP_CHECK_ATTESTATION_FAILED, FirebaseAiErrorMapper.classify(err))
        assertFalse(FirebaseAiErrorMapper.isTransientForFailover(err))

        val debugMessage = FirebaseAiErrorMapper.toUserMessage(err, isDebugBuild = true)
        assertTrue(debugMessage.contains("Manage debug tokens"))
        assertFalse(debugMessage.contains("Error returned from API"))

        val releaseMessage = FirebaseAiErrorMapper.toUserMessage(err, isDebugBuild = false)
        assertTrue(releaseMessage.contains("official JH Music release"))
        assertFalse(releaseMessage.contains("Error returned from API"))
    }

    @Test
    fun `classifies expired App Check token separately from 403 attestation failure`() {
        val err = IllegalStateException("Firebase App Check token is invalid or expired.")

        assertEquals(FirebaseAiErrorKind.APP_CHECK_TOKEN_EXPIRED_OR_INVALID, FirebaseAiErrorMapper.classify(err))
        assertFalse(FirebaseAiErrorMapper.isTransientForFailover(err))
        assertTrue(FirebaseAiErrorMapper.toUserMessage(err).contains("session expired"))
    }

    @Test
    fun `classifies App Check cooldown rate limit`() {
        val err = RuntimeException("Firebase App Check token is invalid. (Too many attempts.)")

        assertEquals(FirebaseAiErrorKind.APP_CHECK_RATE_LIMITED, FirebaseAiErrorMapper.classify(err))
        assertFalse(FirebaseAiErrorMapper.isTransientForFailover(err))
        assertTrue(FirebaseAiErrorMapper.toUserMessage(err).contains("cooling down"))
    }

    @Test
    fun `classifies network failure without triggering failover`() {
        val err = UnknownHostException("Unable to resolve host firebasevertexai.googleapis.com")

        assertEquals(FirebaseAiErrorKind.NETWORK_UNAVAILABLE, FirebaseAiErrorMapper.classify(err))
        assertFalse(FirebaseAiErrorMapper.isTransientForFailover(err))
        assertTrue(FirebaseAiErrorMapper.toUserMessage(err).contains("No internet connection"))
    }

    @Test
    fun `classifies timeouts and quota and 503 as transient for failover`() {
        val timeoutErr = SocketTimeoutException("Read timed out")
        val quotaErr = RuntimeException("HTTP 429 RESOURCE_EXHAUSTED: Quota exceeded")
        val unavailableErr = RuntimeException("HTTP 503 Service Unavailable: model overloaded")

        assertEquals(FirebaseAiErrorKind.TIMEOUT, FirebaseAiErrorMapper.classify(timeoutErr))
        assertTrue(FirebaseAiErrorMapper.isTransientForFailover(timeoutErr))

        assertEquals(FirebaseAiErrorKind.QUOTA_EXCEEDED, FirebaseAiErrorMapper.classify(quotaErr))
        assertTrue(FirebaseAiErrorMapper.isTransientForFailover(quotaErr))

        assertEquals(FirebaseAiErrorKind.SERVICE_UNAVAILABLE, FirebaseAiErrorMapper.classify(unavailableErr))
        assertTrue(FirebaseAiErrorMapper.isTransientForFailover(unavailableErr))
    }

    @Test
    fun `classifies HTTP 400 configuration errors as non transient`() {
        val err = RuntimeException("HTTP 400 Bad Request: API key not valid")

        assertEquals(FirebaseAiErrorKind.AI_CONFIGURATION_ERROR, FirebaseAiErrorMapper.classify(err))
        assertFalse(FirebaseAiErrorMapper.isTransientForFailover(err))
    }
}
