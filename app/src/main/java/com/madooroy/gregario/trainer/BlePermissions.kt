package com.madooroy.gregario.trainer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * What Android asks for before Gregario may look for and talk to a SmartSpin2K over Bluetooth.
 * Android 12+: "Nearby devices" (scan and connect; Gregario never uses the scan for location).
 * Android 6-11 (Peloton tablets run 7 and 10): location, because a Bluetooth search could reveal it. On those versions
 * the tablet's Location setting must be on as well, or the search finds nothing (a saved SmartSpin2K still connects).
 */
object BlePermissions {
    val needed: Array<String> get() =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else if (Build.VERSION.SDK_INT >= 23) arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        else emptyArray()

    fun granted(context: Context): Boolean = Build.VERSION.SDK_INT < 23 || needed.all {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    /** Android 6-11 also needs the Location setting on for a Bluetooth search. */
    fun locationOffBlocksSearch(context: Context): Boolean {
        if (Build.VERSION.SDK_INT !in 23..30) return false
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= 28) !lm.isLocationEnabled
            else !lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) &&
                !lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }
}
