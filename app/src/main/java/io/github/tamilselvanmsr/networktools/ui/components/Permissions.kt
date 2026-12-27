package io.github.tamilselvanmsr.networktools.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp

@Stable
class PermissionState(private val context: Context, private val permissions: List<String>, private val required: String) {
    var granted by mutableStateOf(check())
        internal set

    /** Android stops showing its dialog after two refusals; only the settings page helps then. */
    var blocked by mutableStateOf(false)
        internal set
    internal var launch: (Array<String>) -> Unit = {}

    internal fun check() = ContextCompat.checkSelfPermission(context, required) == PackageManager.PERMISSION_GRANTED

    internal fun answered() {
        granted = check()
        val activity = context.activity()
        blocked = !granted && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, required)
    }

    fun request() {
        if (blocked) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } else {
            launch(permissions.toTypedArray())
        }
    }
}

/** Whether the app may show notifications. From Android 13 on, that is for the person to say. */
@Stable
class NotificationAccess(private val context: Context, private val permission: PermissionState?) {
    var isAllowed by mutableStateOf(check())
        internal set

    internal fun check() = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun ask() {
        if (permission != null && !permission.granted) permission.request() else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }

    /** For things that work without notifications as well. Nobody wants to be asked twice about those. */
    fun askOnce() {
        val store = (context.applicationContext as NetworkToolsApp).services.store
        if (permission == null || permission.granted || store.flag("notifications.asked", false)) return
        store.setFlag("notifications.asked", true)
        permission.request()
    }
}

@Composable
fun rememberNotifications(): NotificationAccess {
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) rememberPermissions(listOf(Manifest.permission.POST_NOTIFICATIONS)) else null
    val access = remember { NotificationAccess(context, permission) }
    LifecycleResumeEffect(permission?.granted) {
        access.isAllowed = access.check()
        onPauseOrDispose { }
    }
    return access
}

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()

@Composable
fun rememberPermissions(permissions: List<String>, required: String = permissions.first()): PermissionState {
    val context = LocalContext.current
    val state = remember { PermissionState(context, permissions, required) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { state.answered() }
    state.launch = { launcher.launch(it) }
    LifecycleResumeEffect(Unit) {
        state.granted = state.check()
        onPauseOrDispose { }
    }
    return state
}
