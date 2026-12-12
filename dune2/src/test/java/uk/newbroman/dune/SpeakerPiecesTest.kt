package uk.newbroman.dune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerPiecesTest {
    @Test fun shortPhraseIsOnePiece() = assertEquals(listOf("Dzień dobry, jak się masz?"), Speaker.pieces("Dzień dobry, jak się masz?"))
    @Test fun longTextSplitsUnderTheLimit() {
        val t = (1..60).joinToString(" ") { "słowo$it" }
        val p = Speaker.pieces(t)
        assertTrue(p.size > 1); assertTrue(p.all { it.length <= 180 }); assertEquals(t, p.joinToString(" "))
    }
}
