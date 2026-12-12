package me.sandstorm.ruthless.admin.pairing

/** What a tablet a Dock sees needs next (`server/src/lib/dock-need.ts`): the words shown in the pairing dialog's Dock step. */
private val NEED_TEXT = mapOf(
    "allow" to "Waiting for you to allow USB debugging on the device's screen.",
    "no_debugging" to "Plugged in, but USB debugging is off. Turn it on in Settings > Developer options, then unplug and replug the device.",
    "adb_blocked" to "Plugged in with USB debugging on, but the Dock's adb cannot see it. Another adb server on the Dock's computer may hold it: run adb kill-server there, then unplug and replug the device.",
    "offline" to "The device is attached but not answering. Unplug it and plug it in again.",
    "busy" to "Setting up.",
    "set_up" to "The Guard is already set up here.",
    "foreign_owner" to "Another app is already Device Owner. A factory reset is needed.",
    "accounts" to "Accounts are signed in. Remove them (or factory reset) so the Guard can become Device Owner.",
    "reprovision" to "Known to the Server, but the Guard is gone. Set it up again.",
    "new" to "A new device. Ready to set up.",
)

/** What panel readers call an account type, for the ones a tablet is likely to hold. Anything else is shown as its raw type. */
private val ACCOUNT_NAMES = mapOf(
    "com.google" to "Google",
    "com.facebook.auth.login" to "Facebook",
    "com.osp.app.signin" to "Samsung",
    "com.microsoft.workaccount" to "Microsoft",
    "com.android.exchange" to "Exchange",
    "com.whatsapp" to "WhatsApp",
)

/** Account types that Settings > Accounts lists; any other may be an account an app keeps for itself, which Settings hides. */
private val LISTED_IN_SETTINGS = setOf("com.google", "com.osp.app.signin", "com.microsoft.workaccount", "com.android.exchange")

/** The sentence for a tablet's [need]. For `accounts` it says which kinds of account are signed in, and where to look for hidden ones. */
fun needText(need: String, accountTypes: List<String>? = null): String {
    if (need != "accounts" || accountTypes.isNullOrEmpty()) return NEED_TEXT[need] ?: need
    val names = accountTypes.map { ACCOUNT_NAMES[it] ?: it }.distinct()
    val hidden = accountTypes.any { it !in LISTED_IN_SETTINGS }
    val one = accountTypes.size == 1
    return "${names.joinToString(", ")} ${if (names.size == 1 && one) "account is" else "accounts are"} signed in. Remove ${if (one) "it" else "them"} in Settings > Accounts, or factory reset, so the Guard can become Device Owner." +
        if (hidden) " Settings hides an account whose app is switched off (some devices leave Facebook that way). Switch that app on in Settings > Apps, remove the account, then refresh. A factory reset also clears it." else ""
}
