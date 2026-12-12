package me.sandstorm.ruthless.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressesTest {
    @Test fun oneAddressPerLineKeepsOrderAndCleansThem() {
        val r = parseAddressList(" http://192.168.1.10:3010/ \n\nhttps://mdm.example\r\nhttp://192.168.1.10:3010\n")
        assertEquals(AddressList.Valid(listOf("http://192.168.1.10:3010", "https://mdm.example")), r)
    }

    @Test fun anEmptyBoxIsRefused() {
        assertTrue(parseAddressList("  \n \n") is AddressList.Invalid)
    }

    @Test fun oneBadLineRefusesTheWholeListAndNamesIt() {
        val r = parseAddressList("http://ok\nftp://nope\nhttps://also-ok") as AddressList.Invalid
        assertTrue(r.message.contains("ftp://nope"))
        assertTrue(parseAddressList("mdm.example") is AddressList.Invalid)
        assertTrue(parseAddressList("http://") is AddressList.Invalid)
        assertTrue(parseAddressList("http://a b") is AddressList.Invalid)
    }

    @Test fun addressShape() {
        assertTrue(isServerAddress("http://10.0.0.5:3010"))
        assertTrue(isServerAddress("https://mdm.example/ruthless"))
        assertFalse(isServerAddress("https://"))
        assertFalse(isServerAddress("http:/x"))
    }

    @Test fun onlyNewAddressesAreChecked() {
        val checked = mutableListOf<String>()
        val r = saveAddresses("http://old\nhttp://new", listOf("http://old/")) { checked += it; null }
        assertEquals(AddressSaveResult.Saved(listOf("http://old", "http://new")), r)
        assertEquals(listOf("http://new"), checked)
    }

    @Test fun anAddressThatFailsTheCheckRefusesTheSave() {
        val r = saveAddresses("http://a\nhttp://b\nhttp://c", emptyList()) { if (it == "http://b") "did not prove its identity" else null }
        assertEquals(AddressSaveResult.Refused("http://b: did not prove its identity"), r)
    }

    @Test fun nothingIsCheckedWhenTheListItselfIsRefused() {
        var calls = 0
        assertTrue(saveAddresses("nonsense", emptyList()) { calls++; null } is AddressSaveResult.Refused)
        assertEquals(0, calls)
    }

    @Test fun reorderingAndRemovingNeedNoChecks() {
        var calls = 0
        val r = saveAddresses("http://b\nhttp://a", listOf("http://a", "http://b", "http://c")) { calls++; null }
        assertEquals(AddressSaveResult.Saved(listOf("http://b", "http://a")), r)
        assertEquals(0, calls)
    }
}
