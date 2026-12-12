package com.bitchat.android.mosh

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 1.8.1: the three things Android asks people about, and what stops working without each. MoshGrid opens and runs
 * without any of them; the banners say what is missing.
 */
object Allowed {
    val LOCATION = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val NOTIFICATIONS: List<String> = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()

    /** Android 12 and newer ask for Bluetooth as "Nearby devices"; older phones have it from the install. */
    val BLUETOOTH: List<String> = if (Build.VERSION.SDK_INT >= 31)
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE) else emptyList()

    fun has(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun bluetooth(context: Context) = BLUETOOTH.all { has(context, it) }
    fun notifications(context: Context) = NOTIFICATIONS.all { has(context, it) }
    /** Precise: "Approximate" can't point at anyone, and Android then hides nearby phones from Bluetooth too. */
    fun location(context: Context) = has(context, Manifest.permission.ACCESS_FINE_LOCATION)
    fun roughLocation(context: Context) = !location(context) && has(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Changes when any answer changed, so the radios and the service can be started again. */
    fun answers(context: Context): List<Boolean> = listOf(bluetooth(context), notifications(context), location(context), roughLocation(context))
}
