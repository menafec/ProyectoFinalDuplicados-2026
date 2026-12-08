package mx.duplicados

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.encodeToJsonElement

class EngineClient {
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var process: Process? = null

    fun cancel() { process?.destroyForcibly() }

    private fun executable(): File {
        val name = if (System.getProperty("os.name").startsWith("Windows")) "duplicados-engine.exe" else "duplicados-engine"
        val resources = System.getProperty("compose.application.resources.dir")
        if (System.getenv("DUPLICADOS_REQUIRE_PACKAGED_ENGINE") == "1") {
            val bundled = resources?.let { File(it, name) }
            check(bundled != null && bundled.isFile) { "El paquete no contiene el motor Rust" }
            return bundled
        }
        val candidates = listOfNotNull(
            System.getenv("DUPLICADOS_ENGINE")?.let(::File),
            resources?.let { File(it, name) },
            File("engine/target/release/$name"),
            File("../engine/target/release/$name"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("No se encontró el motor Rust. Ejecuta primero el script de compilación.")
    }

    private suspend fun request(payload: String, onEvent: suspend (EngineEvent) -> Unit) = withContext(Dispatchers.IO) {
        val bytes = payload.toByteArray(Charsets.UTF_8)
        check(bytes.size <= 32 * 1024 * 1024) { "Solicitud demasiado grande. Analiza una subcarpeta más pequeña." }
        val active = ProcessBuilder(executable().absolutePath).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        process = active
        try {
            currentCoroutineContext().ensureActive()
            active.outputStream.use { it.write(bytes); it.write(10) }
            var terminal = false
            active.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    val event = json.decodeFromString<EngineEvent>(line)
                    if (event.type == "error") error(event.message)
                    if (event.type == "result" || event.type == "moved") terminal = true
                    onEvent(event)
                }
            }
            val status = active.waitFor()
            check(status == 0 && terminal) { "El motor terminó sin un resultado válido (código $status)." }
        } finally {
            active.destroyForcibly()
            if (process === active) process = null
        }
    }

    suspend fun scan(path: String, threads: Int, onEvent: suspend (EngineEvent) -> Unit) = request(
        buildJsonObject { put("command", "scan"); put("path", path); put("threads", threads) }.toString(), onEvent,
    )

    suspend fun move(report: Report, selected: Set<String>, destination: String, onEvent: suspend (EngineEvent) -> Unit) = request(
        buildJsonObject {
            put("command", "move")
            put("report", json.encodeToJsonElement(report))
            put("selected", json.encodeToJsonElement(selected.toList()))
            put("destination", destination)
        }.toString(), onEvent,
    )
}
