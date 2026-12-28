package uk.newbroman.dune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProjectsTest {
    @Test fun parsesLinks() {
        val l = AppLinks.parse("My apps | https://claude.ai/code/project/example\n\n# note\nReviews | https://claude.ai/artifact/example\nhttps://www.example.com/x\nBad | javascript:alert(1)\nNo link")
        assertEquals(listOf("My apps", "Reviews", "example.com"), l.map { it.name })
        assertEquals(listOf(false, true, false), l.map { it.isPage })
    }
    @Test fun addsOnce() {
        val one = AppLinks.add("", AppLink("Apps | plan\nx", "https://claude.ai/chat/a"))!!
        assertEquals("Apps plan x | https://claude.ai/chat/a", one)
        assertNull(AppLinks.add(one, AppLink("again", "https://claude.ai/chat/a/")))
        assertNull(AppLinks.add(one, AppLink("plain", "http://claude.ai/chat/b")))
        assertEquals(2, AppLinks.parse(AppLinks.add(one, AppLink("b", "https://claude.ai/chat/b"))!!).size)
    }
    @Test fun savesWhatItReads() {
        val l = listOf(AppLink("Apps", "https://claude.ai/chat/a"), AppLink("Reviews", "https://claude.ai/artifact/b"))
        assertEquals(l, AppLinks.parse(AppLinks.format(l)))
        assertEquals("", AppLinks.format(emptyList()))
    }
    @Test fun hubIsRegistered() { assertTrue(Hubs.byId("appprojects") === AppProjectsHub) }
}
