package com.github.mytv.box.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceEntryRulesTest {

    @Test
    fun fabStaysHiddenUntilHeroHasCompletelyLeft() {
        assertFalse(sourceFabVisible(0f, contentScrolling = false, pageScrolling = false))
        assertFalse(sourceFabVisible(.98f, contentScrolling = false, pageScrolling = false))
        assertTrue(sourceFabVisible(1f, contentScrolling = false, pageScrolling = false))
    }

    @Test
    fun fabHidesDuringContentAndChannelScrolling() {
        assertFalse(sourceFabVisible(1f, contentScrolling = true, pageScrolling = false))
        assertFalse(sourceFabVisible(1f, contentScrolling = false, pageScrolling = true))
    }

    @Test
    fun tvLongPressRequiresCurrentPageAndThreshold() {
        assertFalse(tvSourceLongPress(selected = true, elapsedMs = TvSourceLongPressMs - 1))
        assertTrue(tvSourceLongPress(selected = true, elapsedMs = TvSourceLongPressMs))
        assertTrue(tvSourceLongPress(selected = true, elapsedMs = TvSourceLongPressMs + 500))
        assertFalse(tvSourceLongPress(selected = false, elapsedMs = TvSourceLongPressMs * 2))
    }
}
