package io.github.tamilselvanmsr.networktools.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tamilselvanmsr.networktools.core.cell.FactGroup
import io.github.tamilselvanmsr.networktools.core.cell.Grade
import io.github.tamilselvanmsr.networktools.core.cell.Scale
import io.github.tamilselvanmsr.networktools.core.cell.Terms
import io.github.tamilselvanmsr.networktools.ui.theme.AppTheme

val Grade.color: Color
    @Composable get() = when (this) {
        Grade.POOR -> AppTheme.signals.critical
        Grade.FAIR -> AppTheme.signals.warning
        Grade.GOOD -> AppTheme.signals.series3
        Grade.BEST -> AppTheme.signals.good
    }

/** From red to green, with a mark where the reading is. */
@Composable
fun ScaleBar(scale: Scale, value: Double, modifier: Modifier = Modifier, isSlim: Boolean = false) {
    val height = if (isSlim) 6.dp else 10.dp
    val mark = if (isSlim) 10.dp else 18.dp
    val grade = scale.gradeOf(value)
    BoxWithConstraints(modifier.fillMaxWidth().height(mark).semantics { contentDescription = "${scale.text(value)}, ${grade.label.lowercase()}" }, contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(height).background(Brush.horizontalGradient(Grade.entries.map { it.color.copy(alpha = 0.85f) }), RoundedCornerShape(height / 2)))
        Box(Modifier.offset(x = (maxWidth - mark) * scale.part(value).toFloat()).size(mark).background(MaterialTheme.colorScheme.onSurface, CircleShape).padding(if (isSlim) 2.dp else 3.5.dp).background(grade.color, CircleShape))
    }
}

/** Facts from the world of mobile networks. A touch on one says what it means. */
@Composable
fun TermPanel(group: FactGroup, onExplain: (String, String) -> Unit) {
    val pictured = group.facts.any { factIcon(it.first) != null }
    Section(group.title) {
        for ((label, value) in group.facts) {
            val term = Terms.of(label)
            Fact(label, value, mono = value.firstOrNull()?.isDigit() == true && value.length > 24, pictured = pictured, onClick = if (term == null) null else ({ onExplain(label, value) }))
            val number = term?.scale?.let { Terms.numberIn(value) }
            if (number != null && group.title == "Signal") ScaleBar(term.scale, number, Modifier.padding(start = if (pictured) 32.dp else 0.dp, bottom = 6.dp), isSlim = true)
        }
    }
}

/** What a term means, how good the reading is, and what else it could be. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TermSheet(label: String, value: String, onClose: () -> Unit) {
    val term = Terms.of(label) ?: return
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                factIcon(label)?.let { IconTile(it) }
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.titleLarge)
                }
                IconButton(onClick = { context.copyText(label, value) }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", Modifier.size(20.dp)) }
            }
            val scale = term.scale
            val number = scale?.let { Terms.numberIn(value) }
            if (scale != null && number != null) {
                val worst = if (scale.part(scale.from) == 0.0) scale.from else scale.to
                val best = if (worst == scale.from) scale.to else scale.from
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScaleBar(scale, number)
                    Row(Modifier.fillMaxWidth()) {
                        Text("Worst ${scale.text(worst)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Best ${scale.text(best)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(term.text, style = MaterialTheme.typography.bodyLarge)
            if (scale != null) {
                val own = number?.let(scale::gradeOf)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((grade, text) in scale.steps) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(grade.color, CircleShape))
                        Text(grade.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (grade == own) FontWeight.Bold else FontWeight.Normal))
                        Text(text + if (grade == own) "  ←" else "", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (grade == own) FontWeight.Bold else FontWeight.Normal))
                    }
                }
            }
            if (term.range.isNotEmpty()) Text("Can be: ${term.range}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
