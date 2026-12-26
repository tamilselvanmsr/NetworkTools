package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp

/** An app's own icon, or a stand-in for parts of the system that have none. */
@Composable
fun AppIcon(packageName: String, modifier: Modifier = Modifier, size: Dp = 40.dp, fallback: ImageVector = Icons.Rounded.Android) {
    val apps = (LocalContext.current.applicationContext as NetworkToolsApp).services.apps
    val icon by produceState(apps.cachedIcon(packageName), packageName) { value = if (packageName.contains('.')) apps.icon(packageName) else null }
    val picture = icon
    if (picture == null) IconTile(fallback, modifier, size = size) else Box(modifier.size(size)) { Image(picture, contentDescription = null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) }
}
