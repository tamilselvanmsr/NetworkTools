package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import io.github.tamilselvanmsr.networktools.core.capture.FlowApp
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An app as people know it. */
data class InstalledApp(val uid: Int, val label: String, val packageName: String, val isSystem: Boolean)

/** Names and icons of the apps on this phone. Reads each only once. */
class Apps(private val context: Context) {
    private val packages: PackageManager = context.packageManager
    private val known = ConcurrentHashMap<Int, FlowApp>()
    private val icons = LruCache<String, ImageBitmap>(200)

    /** The app that a Linux user id stands for. Android gives every app one of its own; a few system parts share theirs. */
    fun of(uid: Int): FlowApp? = if (uid < 0) null else known.getOrPut(uid) { lookUp(uid) }

    private fun lookUp(uid: Int): FlowApp {
        special[uid]?.let { return FlowApp(uid, it.first, it.second) }
        val names = runCatching { packages.getPackagesForUid(uid) }.getOrNull().orEmpty()
        // Of several apps that share an id, the one that people can open is the one they know.
        val best = names.firstOrNull { packages.getLaunchIntentForPackage(it) != null } ?: names.firstOrNull() ?: return FlowApp(uid, "Background app", "uid $uid")
        val label = runCatching { packages.getApplicationInfo(best, 0).loadLabel(packages).toString() }.getOrDefault(best)
        return FlowApp(uid, if (names.size > 1 && packages.getLaunchIntentForPackage(best) == null) "$label and ${names.size - 1} more" else label, best)
    }

    /** What to call an app that is only known by its package: a part of Android, or an app that is gone. */
    fun nameOf(packageName: String): String = special.values.firstOrNull { it.second == packageName }?.first ?: if (packageName.startsWith("uid ")) "Background app" else runCatching { packages.getApplicationInfo(packageName, 0).loadLabel(packages).toString() }.getOrDefault(packageName)

    /** Forgets the names, for when apps have been installed or removed. */
    fun forget() = known.clear()

    fun isInstalled(packageName: String): Boolean = runCatching { packages.getApplicationInfo(packageName, 0) }.isSuccess

    suspend fun icon(packageName: String): ImageBitmap? = icons.get(packageName) ?: withContext(Dispatchers.IO) {
        runCatching { packages.getApplicationIcon(packageName).toBitmap(ICON, ICON).asImageBitmap() }.getOrNull()?.also { icons.put(packageName, it) }
    }

    fun cachedIcon(packageName: String): ImageBitmap? = icons.get(packageName)

    /** Every app that may use the internet, by name. */
    fun installed(): List<InstalledApp> = packages.getInstalledApplications(0).filter { packages.checkPermission(android.Manifest.permission.INTERNET, it.packageName) == PackageManager.PERMISSION_GRANTED && it.packageName != context.packageName }
        .map { InstalledApp(it.uid, it.loadLabel(packages).toString(), it.packageName, it.flags and ApplicationInfo.FLAG_SYSTEM != 0 && packages.getLaunchIntentForPackage(it.packageName) == null) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })

    fun settingsOf(packageName: String): Intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        private const val ICON = 96

        /** Ids that belong to parts of Android instead of apps. */
        private val special = mapOf(
            0 to ("Android core" to "root"), Process.SYSTEM_UID to ("Android system" to "android"), 1013 to ("Media" to "media"), 1020 to ("Device discovery" to "mdns"), 1021 to ("Location" to "gps"), 1051 to ("DNS" to "netd"),
            1052 to ("DNS over tethering" to "dns_tether"), 1073 to ("Network system" to "network_stack"), 2000 to ("Debugging shell" to "shell"),
        )
    }
}
