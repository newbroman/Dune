package uk.newbroman.dune

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSlotTest {
    @Test fun `a page that doesn't start is replaced once, then not again for ten minutes`() {
        assertTrue(WebWatch.mayReplace(now = 20_000, last = 0))
        assertFalse(WebWatch.mayReplace(now = 35_000, last = 20_000))
        assertTrue(WebWatch.mayReplace(now = 620_000, last = 20_000))
    }
}
