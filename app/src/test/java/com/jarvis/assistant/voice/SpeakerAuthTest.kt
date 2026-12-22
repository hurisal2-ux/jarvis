package com.jarvis.assistant.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Speaker verification helpers: cosine similarity, best enrolled match, and the app-private fingerprint file format. */
class SpeakerAuthTest {

    @Test fun cosineRanksSameVoiceHigherThanAnother() {
        val a = floatArrayOf(1f, 2f, 3f)
        val b = floatArrayOf(1f, 2f, 3f)
        val c = floatArrayOf(3f, -1f, 0f)
        assertEquals(1f, SpeakerAuth.cosine(a, b), 1e-5f)
        assertTrue(SpeakerAuth.cosine(a, c) < 0.5f)
        assertEquals(0f, SpeakerAuth.cosine(a, floatArrayOf()), 1e-5f)
        assertEquals(0f, SpeakerAuth.cosine(floatArrayOf(0f, 0f), floatArrayOf(1f, 1f)), 1e-5f)
    }

    @Test fun bestScoreUsesTheClosestEnrolledSentence() {
        val enrolled = listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f))
        assertEquals(1f, SpeakerAuth.bestScore(floatArrayOf(0f, 2f), enrolled), 1e-5f)
        assertEquals(0f, SpeakerAuth.bestScore(floatArrayOf(1f, 0f), emptyList()), 1e-5f)
    }

    @Test fun voiceprintsRoundTripThroughTheFileFormat() {
        val list = listOf(floatArrayOf(0.1f, 0.2f, 0.3f), floatArrayOf(-0.5f, 0.25f, 0.75f))
        val decoded = SpeakerAuth.decode(SpeakerAuth.encode(list))
        assertEquals(2, decoded.size)
        assertEquals(3, decoded[0].size)
        assertEquals(0.3f, decoded[0][2], 1e-6f)
        assertEquals(-0.5f, decoded[1][0], 1e-6f)
    }

    @Test fun corruptVoiceprintDataIsIgnored() {
        assertTrue(SpeakerAuth.decode(byteArrayOf(1, 2, 3)).isEmpty())
        assertTrue(SpeakerAuth.decode(ByteArray(24)).isEmpty())
        assertTrue(SpeakerAuth.decode(SpeakerAuth.encode(emptyList())).isEmpty())
    }
}
