package com.android.serveeasyops.ui.screens.schedule

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScheduleContentTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun largeTextPairsVisibleMetricsAndDispatchesTheSelectedStatusAndVisitId() {
        var selectedStatus: BookingStatus? = null
        var openedId: String? = null
        val mira = Booking(
            "pitch-mira", "Mira Shrestha", "Kitchen deep clean", Instant.parse("2026-12-02T04:45:00Z"),
            "18 Lazimpat Road", 27.7217, 85.3207, "", BookingStatus.PENDING, emptyList(),
        )
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
                ServeEasyOpsTheme(darkTheme = true) {
                    Column(Modifier.width(340.dp)) {
                        TodaySummary(TodayCounts(2, 1, 1), onStatusSelected = { selectedStatus = it })
                        VisitRow(mira, formatLocalSlot = { "10:30" }, onOpen = { openedId = it })
                    }
                }
            }
        }

        compose.onNode(hasClickAction() and hasText("Pending") and hasText("2")).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Confirmed") and hasText("1")).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("In progress") and hasText("1")).performClick()
        compose.onNodeWithText("Kitchen deep clean").assertIsDisplayed()
        compose.onNode(hasText("10:30") and hasText("Pending") and hasClickAction()).assertIsDisplayed()
        compose.onNode(hasText("Mira Shrestha") and hasClickAction()).performClick()
        compose.runOnIdle {
            assertEquals(BookingStatus.IN_PROGRESS, selectedStatus)
            assertEquals("pitch-mira", openedId)
        }
    }

    @Test
    fun loadedZeroesAndWaitingCountsAreDistinct() {
        compose.setContent {
            ServeEasyOpsTheme {
                Column(Modifier.width(340.dp)) {
                    TodaySummary(TodayCounts(), onStatusSelected = null)
                    TodaySummary(null, onStatusSelected = null)
                }
            }
        }
        assertEquals(3, compose.onAllNodesWithText("0").fetchSemanticsNodes().size)
        assertEquals(3, compose.onAllNodesWithText("—").fetchSemanticsNodes().size)
    }
}
