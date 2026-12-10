package com.github.mytv.box.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverLayoutTest {

    @Test
    fun defaultsKeepFeaturedFirstAndTopHidden() {
        val layout = DiscoverLayout()
        assertEquals(listOf("featured", "airing", "douban", "trending", "genres", "top"), layout.order)
        assertEquals(setOf("top"), layout.hidden)
        assertEquals(listOf("featured", "airing", "douban", "trending", "genres"), layout.visibleOrder)
    }

    @Test
    fun parseFillsMissingSectionsAndDropsUnknownIds() {
        val layout = DiscoverLayout.parse("unknown,top,featured,douban", "unknown,featured")
        assertEquals("featured", layout.order.first())
        assertEquals(listOf("featured", "top", "douban", "airing", "trending", "genres"), layout.order)
        assertEquals(setOf("featured"), layout.hidden)
        assertFalse(layout.isVisible("featured"))
        assertTrue(layout.isVisible("top"))
    }

    @Test
    fun moveDoesNotCrossFeaturedOrLeaveBounds() {
        val layout = DiscoverLayout()
        assertEquals(layout, layout.move("airing", -1))
        assertEquals(layout, layout.move("featured", 1))
        assertEquals(layout, layout.move("top", 1))
        val moved = layout.move("douban", -1)
        assertEquals(listOf("featured", "douban", "airing", "trending", "genres", "top"), moved.order)
    }

    @Test
    fun hidingAndShowingOnlyChangesHiddenSet() {
        val layout = DiscoverLayout()
        val shown = layout.setVisible("top", true)
        assertTrue(shown.isVisible("top"))
        assertEquals(layout.order, shown.order)
        val hidden = shown.setVisible("airing", false)
        assertFalse(hidden.isVisible("airing"))
        assertTrue(hidden.visibleOrder.none { it == "airing" })
    }

    @Test
    fun providerListParsesEmptyAsAllOff() {
        assertEquals(DiscoverProvider.entries.toSet(), DiscoverProviders.parse(null))
        assertEquals(emptySet<DiscoverProvider>(), DiscoverProviders.parse(""))
        assertEquals(setOf(DiscoverProvider.Douban), DiscoverProviders.parse("douban"))
        assertEquals("tmdb,douban", DiscoverProviders.format(DiscoverProvider.entries.toSet()))
    }

    @Test
    fun prefsKnowWhichProvidersAreUsable() {
        val onlyDouban = DiscoverPrefs(providers = setOf(DiscoverProvider.Douban))
        assertTrue(onlyDouban.hasProvider)
        assertTrue(onlyDouban.providerEnabled(DiscoverProvider.Douban))
        assertFalse(onlyDouban.providerEnabled(DiscoverProvider.Tmdb))
        assertFalse(DiscoverPrefs(providers = emptySet()).hasProvider)
    }
}
