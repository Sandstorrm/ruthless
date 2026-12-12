package me.sandstorm.ruthless.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingCodeTest {
    @Test fun readsWhatThePanelMakes() =
        assertEquals(PairingCode("http://192.168.1.10:3010", "abc"), parsePairingCode("""{"ruthless":"pair","server":"http://192.168.1.10:3010","token":"abc"}"""))

    @Test fun ignoresSurroundingSpace() =
        assertEquals(PairingCode("https://mdm.example", "t"), parsePairingCode("""{"ruthless":"pair","server":" https://mdm.example ","token":" t "}"""))

    @Test fun refusesOtherCodes() {
        assertNull(parsePairingCode("http://192.168.1.10:3010/v1/guard.apk"))
        assertNull(parsePairingCode("""{"server":"http://x","token":"t"}"""))
        assertNull(parsePairingCode("""{"ruthless":"other","server":"http://x","token":"t"}"""))
        assertNull(parsePairingCode("not json"))
        assertNull(parsePairingCode("[1,2]"))
    }

    @Test fun refusesIncompleteOrOddFields() {
        assertNull(parsePairingCode("""{"ruthless":"pair","server":"http://x"}"""))
        assertNull(parsePairingCode("""{"ruthless":"pair","server":"http://x","token":""}"""))
        assertNull(parsePairingCode("""{"ruthless":"pair","server":"ftp://x","token":"t"}"""))
        assertNull(parsePairingCode("""{"ruthless":"pair","server":{"a":1},"token":"t"}"""))
    }

    @Test
    fun readsThePairingCodeFromTheSetupWizardExtras() {
        val extras = mapOf("ruthless" to "pair", "server" to " https://mdm.example ", "token" to "t")
        assertEquals(PairingCode("https://mdm.example", "t"), pairingFromExtras { extras[it] })
    }

    @Test
    fun ignoresExtrasThatAreNotOurs() {
        assertNull(pairingFromExtras { null })
        assertNull(pairingFromExtras { mapOf("server" to "http://x", "token" to "t")[it] })
        assertNull(pairingFromExtras { mapOf("ruthless" to "pair", "server" to "ftp://x", "token" to "t")[it] })
        assertNull(pairingFromExtras { mapOf("ruthless" to "pair", "server" to "http://x", "token" to " ")[it] })
    }

    @Test fun readsTheServerListAndKeyFromTheQrCode() {
        val code = parsePairingCode("""{"ruthless":"pair","server":"http://a:1","servers":["http://a:1"," https://b ","ftp://c",5],"key":" KEY= ","token":"t"}""")
        assertEquals(PairingCode("http://a:1", "t", listOf("http://a:1", "https://b"), "KEY="), code)
    }

    @Test fun serversAndKeyAreOptionalAndOddOnesAreIgnored() {
        assertEquals(PairingCode("http://a", "t", emptyList(), null), parsePairingCode("""{"ruthless":"pair","server":"http://a","token":"t","servers":"not an array","key":""}"""))
        assertEquals(PairingCode("http://a", "t"), parsePairingCode("""{"ruthless":"pair","server":"http://a","token":"t","servers":[],"key":null}"""))
    }

    @Test fun readsTheServerListAndKeyFromTheExtras() {
        val extras = mapOf("ruthless" to "pair", "server" to "http://a:1", "servers" to " http://a:1  https://b nope ", "key" to "KEY=", "token" to "t")
        assertEquals(PairingCode("http://a:1", "t", listOf("http://a:1", "https://b"), "KEY="), pairingFromExtras { extras[it] })
    }

    @Test fun extrasWithoutServersOrKeyStillPair() {
        val extras = mapOf("ruthless" to "pair", "server" to "http://a", "token" to "t")
        assertEquals(PairingCode("http://a", "t"), pairingFromExtras { extras[it] })
    }

    @Test fun theBroadcastsServerListIsSplitOnSpaces() {
        assertEquals(listOf("http://a", "https://b"), parseServerList("http://a   https://b\nftp://x"))
        assertEquals(emptyList<String>(), parseServerList(null))
    }
}
