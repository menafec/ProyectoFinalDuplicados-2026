package mx.duplicados

import kotlinx.serialization.Serializable

@Serializable
data class DuplicateGroup(val id: String, val size: Long, val files: List<String>)

@Serializable
data class Report(
    val root: String,
    val scanned: Int,
    val candidates: Int,
    val elapsed_ms: Long,
    val threads: Int,
    val groups: List<DuplicateGroup>,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class MovedResult(
    val moved: List<List<String>>,
    val warnings: List<String>,
    val manifest: String,
)

@Serializable
data class EngineEvent(
    val type: String,
    val phase: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val message: String = "",
    val report: Report? = null,
    val result: MovedResult? = null,
)

data class AppState(
    val folder: String = "",
    val threads: Int = 4,
    val busy: Boolean = false,
    val moving: Boolean = false,
    val phase: String = "Selecciona una carpeta para comenzar",
    val done: Int = 0,
    val total: Int = 0,
    val report: Report? = null,
    val selected: Set<String> = emptySet(),
    val message: String = "",
)

// Pure functions: they return new values and never touch files or mutate UI state.
fun recoverableBytes(groups: List<DuplicateGroup>): Long =
    groups.sumOf { it.size * (it.files.size - 1).coerceAtLeast(0) }

fun suggestedSelection(groups: List<DuplicateGroup>): Set<String> =
    groups.flatMap { it.files.drop(1) }.toSet()

fun toggleSelection(groups: List<DuplicateGroup>, selected: Set<String>, path: String): Set<String> {
    if (path in selected) return selected - path
    val group = groups.find { path in it.files } ?: return selected
    return if (group.files.count { it !in selected } > 1) selected + path else selected
}

fun selectedBytes(groups: List<DuplicateGroup>, selected: Set<String>): Long =
    groups.sumOf { group -> group.size * group.files.count { it in selected } }

fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) { value /= 1024; unit++ }
    val tenths = (value * 10).toLong()
    return if (unit == 0) "$bytes B" else "${tenths / 10}.${tenths % 10} ${units[unit]}"
}
