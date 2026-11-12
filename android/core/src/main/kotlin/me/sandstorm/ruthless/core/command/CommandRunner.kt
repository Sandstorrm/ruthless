package me.sandstorm.ruthless.core.command

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.model.Command
import me.sandstorm.ruthless.core.model.CommandAck

/** What a command handler reports. A handler that throws counts as [CommandAck.Status.FAILED]. */
data class CommandResult(val status: CommandAck.Status, val detail: String? = null) {
    companion object {
        fun done(detail: String? = null) = CommandResult(CommandAck.Status.DONE, detail)
        fun failed(detail: String? = null) = CommandResult(CommandAck.Status.FAILED, detail)
        fun rejected(detail: String? = null) = CommandResult(CommandAck.Status.REJECTED, detail)
    }
}

@Serializable
private data class LedgerEntry(val ack: CommandAck, val sent: Boolean)

/**
 * The acks this Guard has given, newest last, and whether each one went out. The server sends a command again until it
 * has the ack, so the ledger is how a repeat is answered without running it twice. It keeps the last [LIMIT] acks and
 * survives restarts through [load] and [save].
 */
class AckLedger(private val load: () -> String?, private val save: (String) -> Unit) {
    private fun read(): MutableList<LedgerEntry> = try {
        load()?.let { GuardJson.decodeFromString<MutableList<LedgerEntry>>(it) } ?: mutableListOf()
    } catch (e: IllegalArgumentException) {
        mutableListOf() // Unreadable: start over. The server resends what it never got an ack for.
    }

    private fun write(entries: List<LedgerEntry>) = save(GuardJson.encodeToString(entries.takeLast(LIMIT)))

    @Synchronized fun find(commandId: String): CommandAck? = read().firstOrNull { it.ack.commandId == commandId }?.ack

    @Synchronized fun remember(ack: CommandAck) {
        val entries = read()
        if (entries.none { it.ack.commandId == ack.commandId }) write(entries + LedgerEntry(ack, sent = false))
    }

    @Synchronized fun markSent(commandId: String) {
        val entries = read()
        write(entries.map { if (it.ack.commandId == commandId) it.copy(sent = true) else it })
    }

    /** Acks that never made it out, oldest first. */
    @Synchronized fun unsent(): List<CommandAck> = read().filter { !it.sent }.map { it.ack }

    companion object {
        const val LIMIT = 100
    }
}

/**
 * Runs commands from the server and turns each into the ack the server is waiting for. A command is run at most once:
 * a repeat gets the ack it got the first time. One past its `expiresAt` is acked `expired` without running, and a type
 * without a handler is `rejected`.
 */
class CommandRunner(
    private val ledger: AckLedger,
    private val handlers: Map<String, (Command) -> CommandResult>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Synchronized fun handle(command: Command): CommandAck {
        ledger.find(command.id)?.let { return it }
        val handler = handlers[command.type]
        val result = when {
            command.expiresAt != null && now() >= command.expiresAt!! -> CommandResult(CommandAck.Status.EXPIRED, "Past its expiry when it arrived.")
            handler == null -> CommandResult.rejected("This Guard does not support ${command.type}.")
            else -> try {
                handler(command)
            } catch (e: Exception) {
                CommandResult.failed(e.message ?: e.javaClass.simpleName)
            }
        }
        return CommandAck(command.id, result.status, now(), result.detail).also { ledger.remember(it) }
    }
}
