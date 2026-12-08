package mx.duplicados

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Robot
import java.awt.GraphicsEnvironment
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.UIManager
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private suspend fun chooseDirectory(title: String): String? = suspendCancellableCoroutine { continuation ->
    EventQueue.invokeLater {
        if (continuation.isActive) {
            val dialog = JFileChooser().apply {
                dialogTitle = title
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            }
            val selected = if (dialog.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) dialog.selectedFile.absolutePath else null
            if (continuation.isActive) continuation.resume(selected)
        }
    }
}

fun main() {
    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
    application {
        val client = remember { EngineClient() }
        val scope = rememberCoroutineScope()
        var state by remember { mutableStateOf(AppState()) }
        var operation by remember { mutableStateOf<Job?>(null) }
        var confirmDestination by remember { mutableStateOf<String?>(null) }
        var showCloseWarning by remember { mutableStateOf(false) }
        val usableScreen = remember { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }

        fun startScan() {
            val folder = state.folder
            val threads = state.threads
            state = state.copy(busy = true, report = null, selected = emptySet(), message = "", phase = "Preparando análisis…")
            operation = scope.launch {
                try {
                    client.scan(folder, threads) { event -> withContext(Dispatchers.Main) {
                        state = when (event.type) {
                            "progress" -> state.copy(phase = when (event.phase) {
                                "exploring" -> "Explorando carpetas"
                                "hashing" -> "Calculando huellas SHA-256"
                                else -> "Verificando contenido"
                            }, done = event.done, total = event.total)
                            "result" -> state.copy(report = event.report, phase = "Análisis terminado")
                            else -> state
                        }
                    } }
                } catch (e: CancellationException) {
                    state = state.copy(phase = "Análisis cancelado")
                    throw e
                } catch (e: Exception) {
                    state = state.copy(message = e.message ?: "Error de análisis", phase = "No se completó el análisis")
                } finally { state = state.copy(busy = false) }
            }
        }

        Window(onCloseRequest = {
            if (state.moving) showCloseWarning = true
            else { client.cancel(); exitApplication() }
        }, title = "Duplicados · Proyecto final", state = rememberWindowState(width = minOf(1120, usableScreen.width).dp, height = minOf(820, usableScreen.height).dp)) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(minOf(940, usableScreen.width), minOf(620, usableScreen.height))
                val width = minOf(window.width, usableScreen.width)
                val height = minOf(window.height, usableScreen.height)
                window.setBounds(usableScreen.x + (usableScreen.width - width) / 2,
                    usableScreen.y + (usableScreen.height - height) / 2, width, height)
                // Explicit CI mode: real engine scan and real window capture, never a mock.
                val smokeFolder = System.getenv("DUPLICADOS_SMOKE_FOLDER")
                if (!smokeFolder.isNullOrBlank()) {
                    try {
                        val output = System.getenv("DUPLICADOS_SMOKE_OUTPUT") ?: error("Falta ruta de evidencia de UI")
                        state = state.copy(folder = smokeFolder)
                        startScan()
                        withTimeout(120_000) { while (state.busy) delay(100) }
                        val result = state.report ?: error(state.message.ifBlank { "La UI no recibió resultados" })
                        check(result.scanned == 10 && result.groups.size == 3) { "Resultado inesperado de la prueba de interfaz" }
                        delay(1_000)
                        val file = File(output)
                        file.parentFile?.mkdirs()
                        check(ImageIO.write(Robot().createScreenCapture(window.bounds), "png", file))
                        File(output + ".json").writeText(buildJsonObject {
                            put("status", "passed")
                            put("platform", System.getProperty("os.name"))
                            put("scanned", result.scanned)
                            put("groups", result.groups.size)
                            put("screenshot", file.absolutePath)
                            put("scope", "Apertura de ventana, análisis real y captura; no sustituye prueba manual de botones")
                        }.toString())
                        exitApplication()
                    } catch (error: Exception) {
                        error.printStackTrace()
                        kotlin.system.exitProcess(1)
                    }
                }
            }
            App(state,
                chooseFolder = { scope.launch { chooseDirectory("Selecciona la carpeta que deseas analizar")?.let {
                    state = state.copy(folder = it, report = null, selected = emptySet(), message = "", phase = "Lista para analizar")
                } } },
                threadsChanged = { state = state.copy(threads = it) },
                scan = ::startScan,
                cancel = { operation?.cancel(); client.cancel() },
                toggle = { path -> state = state.copy(selected = toggleSelection(state.report?.groups.orEmpty(), state.selected, path)) },
                selectSuggested = { state = state.copy(selected = suggestedSelection(state.report?.groups.orEmpty())) },
                clearSelection = { state = state.copy(selected = emptySet()) },
                move = { scope.launch { confirmDestination = chooseDirectory("Elige una carpeta de revisión FUERA de la carpeta analizada") } },
            )
            if (confirmDestination != null) androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmDestination = null },
                title = { androidx.compose.material3.Text("Mover ${state.selected.size} archivos a revisión") },
                text = { androidx.compose.material3.Text("Destino: $confirmDestination\n\nSe verificará el contenido de nuevo. Se creará una subcarpeta con las copias y un registro de sus ubicaciones originales.") },
                confirmButton = { androidx.compose.material3.TextButton(onClick = {
                    val destination = confirmDestination!!
                    confirmDestination = null
                    val report = state.report ?: return@TextButton
                    val selected = state.selected
                    state = state.copy(busy = true, moving = true, phase = "Verificando y moviendo copias…", message = "")
                    operation = scope.launch {
                        try {
                            client.move(report, selected, destination) { event -> withContext(Dispatchers.Main) {
                                event.result?.let { result ->
                                    state = state.copy(report = null, selected = emptySet(), message = buildString {
                                        append("${result.moved.size} archivos movidos. Registro: ${result.manifest}")
                                        if (result.warnings.isNotEmpty()) append("\n${result.warnings.joinToString("\n")}")
                                    }, phase = "Movimiento terminado. Analiza de nuevo para actualizar los resultados.")
                                }
                            } }
                        } catch (e: Exception) {
                            state = state.copy(report = null, selected = emptySet(), message = (e.message ?: "Error al mover") +
                                "\nSi el proceso se interrumpió, revisa manifest.jsonl en la carpeta de revisión antes de volver a analizar.")
                        } finally { state = state.copy(busy = false, moving = false) }
                    }
                }) { androidx.compose.material3.Text("Confirmar movimiento") } },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmDestination = null }) { androidx.compose.material3.Text("Cancelar") } },
            )
            if (showCloseWarning) androidx.compose.material3.AlertDialog(
                onDismissRequest = { showCloseWarning = false },
                title = { androidx.compose.material3.Text("Movimiento en curso") },
                text = { androidx.compose.material3.Text("Espera a que termine el movimiento para cerrar la aplicación.") },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { showCloseWarning = false }) { androidx.compose.material3.Text("Entendido") } },
            )
        }
    }
}
