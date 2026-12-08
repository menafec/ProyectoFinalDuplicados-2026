package mx.duplicados

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue

class AppInteractionTest {
    @get:Rule val compose = createComposeRule()

    private val paths = listOf("C:\\demo\\a.txt", "C:\\demo\\b.txt", "C:\\demo\\c.txt")
    private val groups = listOf(DuplicateGroup("hash:0", 100, paths))
    private val report = Report("C:\\demo", 3, 3, 1, 4, groups)

    @Test fun selectingExtraCopiesKeepsOneAndEnablesReview() {
        var state by mutableStateOf(AppState(folder = "C:\\demo", report = report))
        compose.setContent {
            App(state, {}, {}, {}, {},
                toggle = { state = state.copy(selected = toggleSelection(groups, state.selected, it)) },
                selectSuggested = { state = state.copy(selected = suggestedSelection(groups)) },
                clearSelection = { state = state.copy(selected = emptySet()) }, move = {})
        }
        compose.onNodeWithText("Mover a revisión…").assertIsNotEnabled()
        compose.onNodeWithText("Seleccionar copias extra").performClick()
        compose.onNodeWithText("2 seleccionados · 200 B").assertIsDisplayed()
        compose.onNodeWithTag("copy:${paths[0]}").assertIsOff().assertIsNotEnabled()
        compose.onNodeWithText("Mover a revisión…").assertIsEnabled()
        compose.onNodeWithTag("copy:${paths[1]}").performClick()
        compose.onNodeWithTag("copy:${paths[0]}").assertIsEnabled().performClick()
        compose.onNodeWithTag("copy:${paths[1]}").assertIsOff().assertIsNotEnabled()
        compose.onNodeWithText("Limpiar selección").performClick()
        compose.onNodeWithText("Mover a revisión…").assertIsNotEnabled()
    }

    @Test fun analysisDisablesActionsAndKeepsCancelAvailable() {
        var cancelled = false
        val state = AppState(folder = "C:\\demo", busy = true, phase = "Analizando")
        compose.setContent { App(state, {}, {}, {}, { cancelled = true }, {}, {}, {}, {}) }
        compose.onNodeWithText("Elegir carpeta").assertIsNotEnabled()
        compose.onNodeWithText("Analizar").assertIsNotEnabled()
        compose.onNodeWithText("Cancelar").assertIsEnabled().performClick()
        compose.runOnIdle { assertTrue(cancelled) }
    }
}
