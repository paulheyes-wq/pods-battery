package app.podsbattery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager

object Permissions {
    val runtime = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun bluetoothGranted(context: Context) = granted(context, Manifest.permission.BLUETOOTH_CONNECT)

    fun notificationsGranted(context: Context) = granted(context, Manifest.permission.POST_NOTIFICATIONS)

    fun batteryUnrestricted(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
}
