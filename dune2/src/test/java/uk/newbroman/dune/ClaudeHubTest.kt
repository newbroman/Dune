package uk.newbroman.dune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClaudeHubTest {
    @Test fun parsesProjects() {
        val p = ClaudeProjects.parse("""
            # my projects
            Dune | | newbroman/Dune
            Hydrology | 019cf956-94fd-7027-a812-2bed2b53855d | https://github.com/newbroman/Newborough_Hydrology/
            Novel | https://claude.ai/project/abc
            | nothing
        """.trimIndent())
        assertEquals(3, p.size)
        assertEquals("", p[0].link); assertEquals("newbroman/Dune", p[0].repo)
        assertEquals("https://claude.ai/project/019cf956-94fd-7027-a812-2bed2b53855d", p[1].link)
        assertEquals("newbroman/Newborough_Hydrology", p[1].repo)
        assertNull(p[2].repo)
    }

    @Test fun parsesScripts() {
        val s = ClaudeProjects.parseScripts("""
            # phone scripts
            relay | pcr
            status | l14 --status | head -5
            pcr
            | nothing
            empty |
        """.trimIndent())
        assertEquals(listOf(PhoneScript("relay", "pcr"), PhoneScript("status", "l14 --status | head -5"), PhoneScript("pcr", "pcr")), s)
    }

    @Test fun codeSessionLinks() {
        assertEquals("https://claude.ai/new", ClaudeProjects.chatUrl(" "))
        assertEquals("https://claude.ai/new?q=what%27s%20next%3F", ClaudeProjects.chatUrl("what's next?"))
        assertEquals("https://claude.ai/code/new", ClaudeProjects.codeUrl(null, null))
        assertEquals("https://claude.ai/code/new?repo=newbroman%2FDune", ClaudeProjects.codeUrl(" ", "newbroman/Dune"))
        assertEquals("https://claude.ai/code/new?q=fix%20the%20map%20%26%20test%3F&repo=newbroman%2FDune",
            ClaudeProjects.codeUrl("fix the map & test?", "newbroman/Dune"))
    }
}
