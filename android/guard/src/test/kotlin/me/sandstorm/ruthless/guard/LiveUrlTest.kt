package me.sandstorm.ruthless.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveUrlTest {
    @Test fun httpBecomesWs() = assertEquals("ws://10.0.0.5:3010/v1/live", liveUrl("http://10.0.0.5:3010"))

    @Test fun httpsBecomesWss() = assertEquals("wss://mdm.example/v1/live", liveUrl("https://mdm.example/"))

    @Test fun surroundingSpaceAndSlashesAreIgnored() = assertEquals("ws://host/v1/live", liveUrl(" http://host// "))
}
