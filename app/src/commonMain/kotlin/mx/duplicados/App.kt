package mx.duplicados

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private val Ink = Color(0xFF172A32)
private val Teal = Color(0xFF007D72)

@Composable
fun App(
    state: AppState,
    chooseFolder: () -> Unit,
    threadsChanged: (Int) -> Unit,
    scan: () -> Unit,
    cancel: () -> Unit,
    toggle: (String) -> Unit,
    selectSuggested: () -> Unit,
    clearSelection: () -> Unit,
    move: () -> Unit,
) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Teal, background = Color(0xFFF3F6F5), onBackground = Ink)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < 760.dp
            Column(Modifier.fillMaxSize().padding(if (compact) 16.dp else 28.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        if (!compact) Text("DUPLICADOS", style = MaterialTheme.typography.labelLarge, color = Teal)
                        Text("Más orden. Más espacio.", style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        if (!compact) Text("Encuentra copias exactas sin enviar tus archivos a internet.", color = Color(0xFF53676D))
                    }
                    Text("RUST + KOTLIN", style = MaterialTheme.typography.labelMedium, color = Teal)
                }

                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(if (compact) 12.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = chooseFolder, enabled = !state.busy) { Text("Elegir carpeta") }
                            SelectionContainer(Modifier.weight(1f)) {
                                Text(state.folder.ifEmpty { "Ninguna carpeta seleccionada" }, style = MaterialTheme.typography.bodyMedium)
                            }
                            Button(onClick = scan, enabled = state.folder.isNotEmpty() && !state.busy) { Text("Analizar") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Tareas:", style = MaterialTheme.typography.labelLarge)
                            listOf(1, 2, 4, 8).forEach { threads ->
                                FilterChip(selected = state.threads == threads, enabled = !state.busy,
                                    onClick = { threadsChanged(threads) }, label = { Text(if (threads == 1) "1 · secuencial" else "$threads") })
                            }
                            Spacer(Modifier.weight(1f))
                            Text("SHA-256 + verificación de contenido", style = MaterialTheme.typography.labelMedium, color = Teal)
                        }
                        if (state.busy) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(state.phase + if (state.total > 0) " · ${state.done}/${state.total}" else "", Modifier.weight(1f))
                                if (!state.moving) TextButton(onClick = cancel) { Text("Cancelar") }
                            }
                        } else Text(state.phase, style = MaterialTheme.typography.bodySmall)
                    }
                }

                val report = state.report
                if (report != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Metric("Archivos revisados", "${report.scanned}", Modifier.weight(1f), compact)
                        Metric("Grupos duplicados", "${report.groups.size}", Modifier.weight(1f), compact)
                        Metric("Espacio recuperable*", formatBytes(recoverableBytes(report.groups)), Modifier.weight(1f), compact)
                        Metric("Tiempo de análisis", "${report.elapsed_ms} ms", Modifier.weight(1f), compact)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Resultados", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = selectSuggested, enabled = !state.busy && report.groups.isNotEmpty()) { Text("Seleccionar copias extra") }
                        TextButton(onClick = clearSelection, enabled = !state.busy && state.selected.isNotEmpty()) { Text("Limpiar selección") }
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (report.groups.isEmpty()) item {
                            Text("No se encontraron archivos duplicados exactos.", Modifier.padding(24.dp))
                        }
                        items(report.groups, key = { it.id }) { group ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    Text("${group.files.size} copias · ${formatBytes(group.size)} por archivo", fontWeight = FontWeight.SemiBold)
                                    group.files.forEach { path ->
                                        val selected = path in state.selected
                                        val lastCopy = !selected && group.files.count { it !in state.selected } == 1
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(modifier = Modifier.testTag("copy:$path"), checked = selected, enabled = !state.busy && !lastCopy, onCheckedChange = { toggle(path) })
                                            val visiblePath = path.removePrefix("\\\\?\\")
                                            val visibleRoot = report.root.removePrefix("\\\\?\\").trimEnd('/', '\\')
                                            val relativePath = visiblePath.removePrefix(visibleRoot).trimStart('/', '\\')
                                            SelectionContainer(Modifier.weight(1f)) { Text(relativePath, style = MaterialTheme.typography.bodySmall) }
                                            if (lastCopy) Text("Conservar", color = Teal, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                        if (report.warnings.isNotEmpty()) item {
                            Text("Avisos del análisis (${report.warnings.size})", fontWeight = FontWeight.Bold)
                            SelectionContainer { Text(report.warnings.joinToString("\n"), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("${state.selected.size} seleccionados · ${formatBytes(selectedBytes(report.groups, state.selected))}", fontWeight = FontWeight.SemiBold)
                            Text("Se conserva al menos una copia de cada grupo.", style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = move, enabled = !state.busy && state.selected.isNotEmpty()) { Text("Mover a revisión…") }
                    }
                } else {
                    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Tu biblioteca, sin copias de más", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(10.dp))
                        Text("1. Elige una carpeta   →   2. Compara   →   3. Revisa tus duplicados", color = Color(0xFF53676D))
                    }
                }
                if (state.message.isNotBlank()) {
                    Surface(color = Color(0xFFE0EDE8), shape = MaterialTheme.shapes.medium) {
                        SelectionContainer { Text(state.message, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodySmall) }
                    }
                }
                Text("* Tamaño lógico estimado. Mover a revisión no libera espacio hasta eliminar esas copias. No modifiques los archivos durante el proceso.",
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF53676D))
            }
          }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier, compact: Boolean) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = Color.White) {
        Column(Modifier.padding(if (compact) 10.dp else 16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color(0xFF53676D))
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Ink)
        }
    }
}
