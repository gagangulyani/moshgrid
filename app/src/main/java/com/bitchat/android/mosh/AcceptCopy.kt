package com.bitchat.android.mosh

/**
 * 1.9 (boards AcceptMaya, Requests): Accept asks once, because a friend sees where you are and gets your calls for help.
 * Pure, so it can be tested.
 */
object AcceptCopy {
    /** How the request came: they scanned my code (proven), said so over Bluetooth (not proven), or used my link. */
    enum class How { CODE, NEARBY, LINK }

    data class Ask(val title: String, val text: String, val warning: String?, val yes: String, val no: String, val key: String? = null)

    fun how(inPerson: Boolean, viaBluetooth: Boolean): How = when {
        !inPerson -> How.LINK
        viaBluetooth -> How.NEARBY
        else -> How.CODE
    }

    /** Under the name in a request row. */
    fun line(how: How): String = if (how == How.LINK) "Used your link" else "Scanned your code"

    fun sameName(name: String, friendNames: List<String>): Boolean = friendNames.any { it.trim().equals(name.trim(), ignoreCase = true) }

    fun of(name: String, how: How, sameNameFriend: Boolean, keyStart: String? = null): Ask {
        val came = when (how) {
            How.CODE -> "$name scanned your code. "
            How.NEARBY -> "Only if you just showed $name your code. "
            How.LINK -> "$name used your link. "
        }
        return Ask("Add $name?", came + "Friends see where you are and get your calls for help.",
            "Already have a friend called $name? Check it's really them.".takeIf { sameNameFriend }, "Add $name", "Not now",
            keyStart?.let { "Their key starts $it." })
    }
}
