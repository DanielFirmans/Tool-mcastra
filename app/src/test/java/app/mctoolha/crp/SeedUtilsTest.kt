package app.mctoolha.crp

import app.mctoolha.crp.model.McCatalog
import app.mctoolha.crp.model.SeedUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedUtilsTest {
    @Test
    fun parseNumericSeed_preserves64BitValue() {
        assertEquals(-8293544266878610950L, SeedUtils.parseSeed("-8293544266878610950"))
        assertEquals(0L, SeedUtils.parseSeed("   "))
    }

    @Test
    fun parseTextSeed_usesJavaHashCode() {
        assertEquals("minecraft".hashCode().toLong(), SeedUtils.parseSeed("minecraft"))
    }

    @Test
    fun formatBiomeName_formatsSnakeCase() {
        assertEquals("Flower Forest", SeedUtils.formatBiomeName("flower_forest"))
        assertEquals("Deep Dark", SeedUtils.formatBiomeName("deep_dark"))
    }

    @Test
    fun resolveVersion_fallsBackSafely() {
        val javaLatest = McCatalog.resolveVersion(false, "nonexistent")
        assertEquals("26.4.1", javaLatest.label)
        val bedrockLatest = McCatalog.resolveVersion(true, "26.71")
        assertTrue(bedrockLatest.isBedrock)
        assertTrue(bedrockLatest.supports3D)
    }
}
