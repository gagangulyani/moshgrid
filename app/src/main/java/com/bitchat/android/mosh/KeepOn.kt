package com.bitchat.android.mosh

import android.content.Context
import android.os.Build

/**
 * 1.8.2: the set-up step "Keep MoshGrid on in your pocket" (owner, 2026-12-23: set-up can't finish without it).
 * Android can read the battery and unused-app switches; the makers' own switches it can't, so the person says when
 * they're done. A row the phone doesn't offer can be passed, so nobody is stuck in set-up. Pure, so it can be tested.
 */
object KeepOn {
    enum class Row { BATTERY, AUTOSTART, SLEEPING, UNUSED_APPS }

    data class Facts(
        val unrestricted: Boolean,
        val backgroundRestricted: Boolean,
        val losesPermissions: Boolean,
        val maker: String,
        /** Rows the person marked done or "my phone doesn't have this". */
        val confirmed: Set<Row> = emptySet(),
    )

    /** Makers whose own battery software stops apps unless their switch is on. */
    fun makerRow(maker: String): Row? = when (maker.lowercase().trim()) {
        "xiaomi", "redmi", "poco", "oppo", "realme", "vivo", "iqoo", "oneplus" -> Row.AUTOSTART
        "samsung" -> Row.SLEEPING
        else -> null
    }

    fun rows(f: Facts): List<Row> = listOfNotNull(Row.BATTERY, makerRow(f.maker), Row.UNUSED_APPS)

    fun done(row: Row, f: Facts): Boolean = row in f.confirmed || when (row) {
        Row.BATTERY -> f.unrestricted && !f.backgroundRestricted
        Row.UNUSED_APPS -> !f.losesPermissions
        Row.AUTOSTART, Row.SLEEPING -> false
    }

    fun left(f: Facts): Int = rows(f).count { !done(it, f) }

    /** People who set up before this step: asked once, at the next launch, if anything is left. */
    fun askExisting(asked: Boolean, left: Int): Boolean = !asked && left > 0

    fun leftLine(n: Int): String = "$n left before you can go on"

    fun read(context: Context, confirmed: Set<Row>) = Facts(
        unrestricted = KeepRunning.unrestricted(context),
        backgroundRestricted = KeepRunning.backgroundOff(context),
        losesPermissions = KeepRunning.losesPermissions(context),
        maker = Build.MANUFACTURER,
        confirmed = confirmed,
    )
}
