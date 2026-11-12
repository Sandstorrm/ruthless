package me.sandstorm.ruthless.core.command

import me.sandstorm.ruthless.core.model.Command
import me.sandstorm.ruthless.core.model.CommandAck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CommandRunnerTest {
    private var stored: String? = null
    private var clock = 10_000L
    private var runs = 0
    private val ledger = AckLedger({ stored }, { stored = it })
    private val runner = CommandRunner(
        ledger,
        mapOf(
            "sync_policy" to { _ -> runs++; CommandResult.done("Policy up to date") },
            "boom" to { _ -> throw IllegalStateException("no camera") },
        ),
        { clock },
    )

    private fun command(id: String, type: String = "sync_policy", expiresAt: Long? = null) = Command(id, type, issuedAt = 1, expiresAt = expiresAt)

    @Test fun runsAHandlerAndAcksDone() {
        val ack = runner.handle(command("a"))
        assertEquals(CommandAck("a", CommandAck.Status.DONE, 10_000L, "Policy up to date"), ack)
        assertEquals(1, runs)
    }

    @Test fun aRepeatGetsTheSameAckAndDoesNotRunAgain() {
        val first = runner.handle(command("a"))
        clock += 5_000
        assertEquals(first, runner.handle(command("a")))
        assertEquals(1, runs)
    }

    @Test fun repeatsSurviveARestart() {
        runner.handle(command("a"))
        val again = CommandRunner(AckLedger({ stored }, { stored = it }), mapOf("sync_policy" to { _ -> runs++; CommandResult.done() }), { clock })
        assertEquals(CommandAck.Status.DONE, again.handle(command("a")).status)
        assertEquals(1, runs)
    }

    @Test fun anUnknownTypeIsRejected() {
        val ack = runner.handle(command("a", "screenshot"))
        assertEquals(CommandAck.Status.REJECTED, ack.status)
        assertEquals(0, runs)
    }

    @Test fun anExpiredCommandIsNotRun() {
        val ack = runner.handle(command("a", expiresAt = 10_000L))
        assertEquals(CommandAck.Status.EXPIRED, ack.status)
        assertEquals(0, runs)
    }

    @Test fun aCommandJustBeforeExpiryStillRuns() {
        assertEquals(CommandAck.Status.DONE, runner.handle(command("a", expiresAt = 10_001L)).status)
    }

    @Test fun aThrowingHandlerFailsWithItsMessage() {
        val ack = runner.handle(command("a", "boom"))
        assertEquals(CommandAck.Status.FAILED, ack.status)
        assertEquals("no camera", ack.detail)
    }

    @Test fun acksStayUnsentUntilMarked() {
        runner.handle(command("a"))
        runner.handle(command("b"))
        assertEquals(listOf("a", "b"), ledger.unsent().map { it.commandId })
        ledger.markSent("a")
        assertEquals(listOf("b"), ledger.unsent().map { it.commandId })
        assertNotNull(ledger.find("a"))
    }

    @Test fun theLedgerKeepsOnlyTheNewest() {
        for (i in 1..AckLedger.LIMIT + 5) runner.handle(command("c$i"))
        assertEquals(null, ledger.find("c5"))
        assertNotNull(ledger.find("c6"))
        assertNotNull(ledger.find("c${AckLedger.LIMIT + 5}"))
    }

    @Test fun anUnreadableLedgerStartsOver() {
        stored = "garbage"
        assertEquals(CommandAck.Status.DONE, runner.handle(command("a")).status)
    }
}
