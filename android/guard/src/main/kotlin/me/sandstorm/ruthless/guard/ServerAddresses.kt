package me.sandstorm.ruthless.guard

import java.net.URI
import me.sandstorm.ruthless.core.api.cleanAddress

/** What the PIN panel's "Server addresses" box holds, read: one address per line, or why it cannot be used. */
sealed interface AddressList {
    data class Valid(val urls: List<String>) : AddressList
    data class Invalid(val message: String) : AddressList
}

/** True for an `http` or `https` address with a host, with no space in it. A path is allowed (a Server behind a proxy). */
fun isServerAddress(address: String): Boolean {
    if (address.any { it.isWhitespace() }) return false
    if (!(address.startsWith("http://") || address.startsWith("https://"))) return false
    return try {
        !URI(address).host.isNullOrEmpty()
    } catch (e: java.net.URISyntaxException) {
        false
    }
}

/**
 * Reads the box: a line each, trimmed, no trailing slash, blanks and repeats dropped, order kept (the first is the primary).
 * One bad line refuses the whole list, named, so nothing is saved half way. An empty box is refused: a Guard needs an address.
 */
fun parseAddressList(text: String): AddressList {
    val urls = text.lines().map(::cleanAddress).filter { it.isNotEmpty() }.distinct()
    if (urls.isEmpty()) return AddressList.Invalid("Enter at least one address.")
    urls.firstOrNull { !isServerAddress(it) }?.let { return AddressList.Invalid("$it is not an http or https address.") }
    return AddressList.Valid(urls)
}

sealed interface AddressSaveResult {
    data class Saved(val urls: List<String>) : AddressSaveResult
    data class Refused(val message: String) : AddressSaveResult
}

/**
 * Decides what saving the box does. Addresses already in [current] are kept as they are; every other one is put to [check],
 * which returns null when the address passes the hello check against the pinned key, or why it did not. The first that fails
 * refuses the save (nothing is stored), so the list is only ever made of addresses that proved themselves.
 */
fun saveAddresses(text: String, current: List<String>, check: (String) -> String?): AddressSaveResult {
    val urls = when (val parsed = parseAddressList(text)) {
        is AddressList.Invalid -> return AddressSaveResult.Refused(parsed.message)
        is AddressList.Valid -> parsed.urls
    }
    val known = current.map(::cleanAddress).toSet()
    for (address in urls) {
        if (address in known) continue
        check(address)?.let { return AddressSaveResult.Refused("$address: $it") }
    }
    return AddressSaveResult.Saved(urls)
}
