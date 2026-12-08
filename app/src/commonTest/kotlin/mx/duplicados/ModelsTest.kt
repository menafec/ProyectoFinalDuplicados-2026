package mx.duplicados

import kotlin.test.*

class ModelsTest {
    private val groups = listOf(DuplicateGroup("abc:0", 100, listOf("a", "b", "c")))

    @Test fun keepsAtLeastOneCopy() {
        val chosen = suggestedSelection(groups)
        assertEquals(setOf("b", "c"), chosen)
        assertEquals(chosen, toggleSelection(groups, chosen, "a"))
        assertEquals(setOf("c"), toggleSelection(groups, chosen, "b"))
    }

    @Test fun ignoresUnknownPathsAndPreservesInput() {
        val original = setOf("b")
        assertEquals(original, toggleSelection(groups, original, "missing"))
        assertEquals(setOf("b", "c"), toggleSelection(groups, original, "c"))
        assertEquals(setOf("b"), original)
    }

    @Test fun calculatesLogicalSizes() {
        assertEquals(200L, recoverableBytes(groups))
        assertEquals(100L, selectedBytes(groups, setOf("b")))
        assertEquals(0L, recoverableBytes(emptyList()))
        assertEquals("1.0 KB", formatBytes(1024))
    }
}
