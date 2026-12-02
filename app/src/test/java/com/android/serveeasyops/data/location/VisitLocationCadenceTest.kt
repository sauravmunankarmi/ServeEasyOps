package com.android.serveeasyops.data.location

import org.junit.Assert.assertEquals
import org.junit.Test

class VisitLocationCadenceTest {
    @Test
    fun normalAttemptKeepsNextMinuteAndSlowAttemptSkipsMissedSlot() {
        assertEquals(61_000L, nextLocationAttempt(1_000L, 3_000L))
        assertEquals(121_000L, nextLocationAttempt(1_000L, 61_000L))
        assertEquals(181_000L, nextLocationAttempt(1_000L, 130_000L))
    }
}
