package com.automind.app.shizuku
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

data class ShizukuStatus(val available: Boolean, val authorized: Boolean, val privilege: String) {
    val label get() = when { !available -> "Shizuku not running"; !authorized -> "Authorization required"; else -> "Connected and authorized" }
}
fun readShizukuStatus(): ShizukuStatus {
    val available = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    if (!available) return ShizukuStatus(false, false, "Unavailable")
    val authorized = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
    val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
    val privilege = when (uid) { 0 -> "Root"; 2000 -> "ADB shell"; -1 -> "Unknown"; else -> "UID $uid" }
    return ShizukuStatus(true, authorized, privilege)
}
