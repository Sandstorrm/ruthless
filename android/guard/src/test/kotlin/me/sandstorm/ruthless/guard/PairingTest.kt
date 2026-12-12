package me.sandstorm.ruthless.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class PairingTest {
    @Test fun anOldPairingHasJustItsPrimaryAddress() =
        assertEquals(listOf("http://a:1"), Pairing("http://a:1", "d", "u", "t").addresses)

    @Test fun thePrimaryComesFirstAndRepeatsAreDropped() =
        assertEquals(listOf("http://a:1", "http://b", "https://c"), Pairing("http://a:1", "d", "u", "t", null, listOf("http://b", "http://a:1/", "https://c")).addresses)
}
