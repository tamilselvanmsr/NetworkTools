package io.github.tamilselvanmsr.networktools.ui.screens

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.tamilselvanmsr.networktools.core.Problems
import io.github.tamilselvanmsr.networktools.core.uniqueKeys
import io.github.tamilselvanmsr.networktools.platform.NetworkToolsApp
import io.github.tamilselvanmsr.networktools.platform.Problem
import io.github.tamilselvanmsr.networktools.platform.ProblemKind
import io.github.tamilselvanmsr.networktools.ui.Tool
import io.github.tamilselvanmsr.networktools.ui.components.EmptyState
import io.github.tamilselvanmsr.networktools.ui.components.IconTile
import io.github.tamilselvanmsr.networktools.ui.components.ListRow
import io.github.tamilselvanmsr.networktools.ui.components.Notice
import io.github.tamilselvanmsr.networktools.ui.components.ToolScreen
import io.github.tamilselvanmsr.networktools.ui.components.dateTime
import io.github.tamilselvanmsr.networktools.ui.components.shareText
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What has gone wrong in the app itself. */
class ProblemsModel(application: Application) : AndroidViewModel(application) {
    private val services = (application as NetworkToolsApp).services

    /** Null until they have been read. */
    var all by mutableStateOf<List<Problem>?>(null)
        private set

    /** A crash that nobody has looked at yet. */
    var fresh by mutableStateOf<Problem?>(null)
        private set

    fun look(isPage: Boolean) {
        viewModelScope.launch(Problems.handler) {
            val found = withContext(Dispatchers.IO) { services.problems.list() }
            all = found
            val seenAt = services.store.text(SEEN).toLongOrNull() ?: 0
            fresh = if (isPage) null else found.firstOrNull { (it.kind == ProblemKind.CRASH || it.kind == ProblemKind.FROZEN) && it.time > seenAt && !it.isOld }
            if (isPage) dismiss()
        }
    }

    fun dismiss() {
        services.store.setText(SEEN, "${System.currentTimeMillis()}")
        fresh = null
    }

    fun clear() {
        viewModelScope.launch(Problems.handler) {
            withContext(Dispatchers.IO) { services.problems.clear() }
            all = emptyList()
        }
    }

    private companion object {
        const val SEEN = "problems.seen"
    }
}

private val ProblemKind.icon: ImageVector
    get() = when (this) {
        ProblemKind.CRASH -> Icons.Rounded.BugReport
        ProblemKind.SURVIVED -> Icons.Rounded.Warning
        ProblemKind.FROZEN -> Icons.Rounded.HourglassEmpty
        ProblemKind.ENDED -> Icons.Rounded.Memory
    }

@Composable
fun ProblemsScreen(onBack: () -> Unit, model: ProblemsModel = viewModel()) {
    val context = LocalContext.current
    var opened by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(Unit) { model.look(isPage = true) }
    val all = model.all.orEmpty()
    ToolScreen(
        Tool.PROBLEMS.title, onBack, onRefresh = { model.look(isPage = true) },
        actions = {
            if (all.isNotEmpty()) {
                IconButton(onClick = model::clear) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete all reports") }
                IconButton(onClick = { context.shareText("problem reports", all.take(8).joinToString("\n\n----------\n\n") { "${it.kind.title}, ${dateTime(it.time)}\n${it.brief}\n${it.text}" }.take(180_000)) }) { Icon(Icons.Rounded.Share, contentDescription = "Share the reports") }
            }
        },
    ) {
        if (model.all != null && all.isEmpty()) item { EmptyState(Icons.Rounded.Verified, "Nothing has gone wrong", "If the app ever stops by itself, the reason appears here.") }
        if (all.isNotEmpty()) item { Notice("These reports stay on this phone. They say what the app was doing, and may hold addresses of your network. Share one with the developer to get it fixed.") }
        itemsIndexed(all, key = uniqueKeys(all) { problem -> "${problem.time} ${problem.kind}" }) { index, problem ->
            ListRow(index == 0, index == all.lastIndex) {
                val isOpen = opened == problem.time
                Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (isOpen) "Close" else "Show the report") { opened = if (isOpen) 0L else problem.time }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(problem.kind.icon)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(problem.kind.title, style = MaterialTheme.typography.titleSmall)
                            Text(dateTime(problem.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(problem.brief, style = MaterialTheme.typography.bodySmall, maxLines = if (isOpen) 6 else 2)
                        }
                    }
                    if (isOpen) {
                        SelectionContainer { Text(problem.text.take(12_000), style = AppTheme.mono.copy(fontSize = 11.sp, lineHeight = 15.sp)) }
                        OutlinedButton(onClick = { context.shareText("problem report", "${problem.kind.title}, ${dateTime(problem.time)}\n${problem.brief}\n${problem.text}".take(180_000)) }, shape = MaterialTheme.shapes.medium) { Text("Share this report") }
                    }
                }
            }
        }
    }
}
