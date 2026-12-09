package uk.newbroman.dune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommsAccountsTest {
    private val main = "martin@example.com"
    private val dev = "dev.console@example.com"
    private fun e(t: Long, who: String, text: String, account: String = "", kind: String = "email", pkg: String = "com.google.android.gm") =
        InboxLog.Entry(t, pkg, "Gmail", who, text, kind, account)
    private fun n(t: Long, who: String, text: String, account: String = "", kind: String = "email") =
        NotifItem("k$t", "com.google.android.gm", who, text, t, null, false, kind = kind, account = account)

    @Test fun accountComesFromTheNotificationsSubText() {
        assertEquals(dev, Accounts.of("  Dev.Console@Example.com "))
        assertEquals("", Accounts.of("3 new messages"))
        assertEquals("", Accounts.of("Inbox"))
        assertEquals("", Accounts.of("a@b"))
        assertEquals("", Accounts.of("two words@example.com"))
        assertEquals("", Accounts.of(null))
    }

    @Test fun shortNames() {
        assertEquals("martin", Accounts.short(main, listOf(main, dev)))
        assertEquals("dev.console", Accounts.short(dev, listOf(main, dev)))
        val twin = "martin@other.org"
        assertEquals(main, Accounts.short(main, listOf(main, twin)))
        assertEquals(twin, Accounts.short(twin, listOf(main, twin)))
    }

    @Test fun conversationsKnowTheirAccounts() {
        val c = Convos.build(
            listOf(e(1, "Google Play", "Your app is live", dev), e(2, "Ann", "Lunch?", main), e(3, "Ann", "Invoice", dev), e(4, "Bob", "hi", kind = "message", pkg = "com.whatsapp")),
            listOf(n(5, "Ann", "Still on?", main)))
        assertEquals(listOf("Ann", "Bob", "Google Play"), c.map { it.who })
        assertEquals(listOf(main, dev), c[0].accounts)
        assertEquals(emptyList<String>(), c[1].accounts)
        assertEquals(listOf(dev), c[2].accounts)
    }

    @Test fun onlyKeepsWhatCameToThatAccount() {
        val c = Convos.build(
            listOf(e(1, "Google Play", "Your app is live", dev), e(2, "Ann", "Lunch?", main), e(3, "Ann", "Invoice", dev), e(4, "Bob", "hi", kind = "message", pkg = "com.whatsapp")),
            listOf(n(5, "Ann", "Still on?", main)))
        val devOnly = c.mapNotNull { Convos.only(it, dev) }
        assertEquals(listOf("Ann", "Google Play"), devOnly.map { it.who })
        assertEquals(listOf("Invoice"), devOnly[0].entries.map { it.text })
        assertEquals(0, devOnly[0].live.size)
        assertEquals(3L, devOnly[0].last)
        assertEquals("Invoice", devOnly[0].preview)
        val mainOnly = c.mapNotNull { Convos.only(it, main) }
        assertEquals(listOf("Ann"), mainOnly.map { it.who })
        assertEquals(5L, mainOnly[0].last)
        assertEquals("Still on?", mainOnly[0].preview)
        assertNull(Convos.only(c[1], dev))   // a WhatsApp chat belongs to no email account
    }

    @Test fun olderLogEntriesHaveNoAccount() {
        assertEquals("", InboxLog.Entry(1, "p", "a", "t", "x", "email").account)
    }
}
