package io.github.tamilselvanmsr.networktools.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.telephony.TelephonyManager

/** Bytes in both directions. */
data class Amount(val received: Long = 0, val sent: Long = 0) {
    val total: Long get() = received + sent

    operator fun plus(other: Amount) = Amount(received + other.received, sent + other.sent)
}

/** What one app has moved over the network in some time. */
data class AppUsage(val uid: Int, val label: String, val packageName: String, val wifi: Amount, val mobile: Amount, /** The part that happened while the app was not on screen. */ val hidden: Amount) {
    val total: Amount get() = wifi + mobile
}

/** Android's own record of who used how much data. Apps may read it once the user has allowed "usage access". */
class UsageSource(private val context: Context, private val apps: Apps) {
    private val statistics = context.getSystemService(NetworkStatsManager::class.java)

    @Suppress("DEPRECATION")
    val isAllowed: Boolean
        get() {
            val operations = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = if (Build.VERSION.SDK_INT >= 29) operations.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) else operations.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            return if (mode == AppOpsManager.MODE_DEFAULT) context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED else mode == AppOpsManager.MODE_ALLOWED
        }

    /** The settings page where usage access is given, for this app alone where the phone has such a page. */
    fun askForAccess() {
        val page = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(Intent(page).setData(Uri.fromParts("package", context.packageName, null))) }.recoverCatching { context.startActivity(page) }
    }

    /** Everything between two times, the biggest first. Android keeps these numbers in blocks of two hours. */
    fun read(from: Long, to: Long): List<AppUsage> {
        val wifi = HashMap<Int, Amount>()
        val mobile = HashMap<Int, Amount>()
        val hidden = HashMap<Int, Amount>()
        collect(ConnectivityManager.TYPE_WIFI, null, from, to, wifi, hidden)
        collect(ConnectivityManager.TYPE_MOBILE, subscriber(), from, to, mobile, hidden)
        return (wifi.keys + mobile.keys).map { uid ->
            val (label, packageName) = when (uid) {
                NetworkStats.Bucket.UID_REMOVED -> "Removed apps" to ""
                NetworkStats.Bucket.UID_TETHERING -> "Hotspot and tethering" to ""
                NetworkStats.Bucket.UID_ALL -> "Everything else" to ""
                else -> apps.of(uid)?.let { it.label to it.packageName } ?: ("User $uid" to "")
            }
            AppUsage(uid, label, packageName, wifi[uid] ?: Amount(), mobile[uid] ?: Amount(), hidden[uid] ?: Amount())
        }.filter { it.total.total > 0 }.sortedByDescending { it.total.total }
    }

    @Suppress("DEPRECATION")
    private fun collect(kind: Int, subscriber: String?, from: Long, to: Long, into: HashMap<Int, Amount>, hidden: HashMap<Int, Amount>) {
        runCatching {
            statistics?.querySummary(kind, subscriber, from, to)?.use { stats ->
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val amount = Amount(bucket.rxBytes, bucket.txBytes)
                    into[bucket.uid] = (into[bucket.uid] ?: Amount()) + amount
                    if (bucket.state == NetworkStats.Bucket.STATE_DEFAULT) hidden[bucket.uid] = (hidden[bucket.uid] ?: Amount()) + amount
                }
            }
        }
    }

    /** Before Android 10 the numbers of mobile data are kept by SIM. Later versions take "whichever". */
    @SuppressLint("MissingPermission", "HardwareIds")
    @Suppress("DEPRECATION")
    private fun subscriber(): String? = if (Build.VERSION.SDK_INT >= 29) null else runCatching { context.getSystemService(TelephonyManager::class.java)?.subscriberId }.getOrNull()
}
