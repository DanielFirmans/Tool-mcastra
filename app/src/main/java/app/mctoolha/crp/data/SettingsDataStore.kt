package app.mctoolha.crp.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.mctoolha.crp.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "mcastra_prefs")

enum class ShaderQuality(val label: String) {
    AUTO("Auto"),
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

enum class TimeOfDay(val label: String) {
    SUNRISE("Sunrise"),
    NOON("Noon"),
    SUNSET("Sunset"),
    NIGHT("Night")
}

enum class WeatherMode(val label: String) {
    CLEAR("Clear"),
    MISTY("Misty"),
    RAIN("Rain"),
    STORM("Storm")
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.AMOLED,
    val dynamicColor: Boolean = true,
    val lastSeed: String = "-8293544266878610950",
    val isBedrock: Boolean = false,
    val versionLabel: String = "26.4.1",
    val largeBiomes: Boolean = false,
    val showBiomeBorders: Boolean = true,
    val showBiomeLabels: Boolean = true,
    val showChunkGrid: Boolean = false,
    val showSlimeChunks: Boolean = false,
    val dimUnhighlightedBiomes: Boolean = true,
    val show3dWhenZoomed: Boolean = true,
    val showFpsCounter: Boolean = false,
    val flyRenderChunks: Int = 8,
    val watermarkOnScreenshot: Boolean = true,
    val shaderQuality: ShaderQuality = ShaderQuality.HIGH,
    val timeOfDay: TimeOfDay = TimeOfDay.NOON,
    val weather: WeatherMode = WeatherMode.CLEAR,
    val showClouds: Boolean = true
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val LAST_SEED = stringPreferencesKey("last_seed")
        val IS_BEDROCK = booleanPreferencesKey("is_bedrock")
        val VERSION_LABEL = stringPreferencesKey("version_label")
        val LARGE_BIOMES = booleanPreferencesKey("large_biomes")
        val SHOW_BORDERS = booleanPreferencesKey("show_borders")
        val SHOW_LABELS = booleanPreferencesKey("show_labels")
        val SHOW_GRID = booleanPreferencesKey("show_grid")
        val SHOW_SLIME = booleanPreferencesKey("show_slime")
        val DIM_BIOMES = booleanPreferencesKey("dim_biomes")
        val SHOW_3D = booleanPreferencesKey("show_3d")
        val SHOW_FPS = booleanPreferencesKey("show_fps")
        val FLY_CHUNKS = intPreferencesKey("fly_chunks")
        val WATERMARK = booleanPreferencesKey("watermark")
        val SHADER_QUALITY = stringPreferencesKey("shader_quality")
        val TIME_OF_DAY = stringPreferencesKey("time_of_day")
        val WEATHER = stringPreferencesKey("weather")
        val SHOW_CLOUDS = booleanPreferencesKey("show_clouds")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { p ->
        UserPreferences(
            themeMode = p[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.AMOLED,
            dynamicColor = p[Keys.DYNAMIC_COLOR] ?: true,
            lastSeed = p[Keys.LAST_SEED] ?: "-8293544266878610950",
            isBedrock = p[Keys.IS_BEDROCK] ?: false,
            versionLabel = p[Keys.VERSION_LABEL] ?: "26.4.1",
            largeBiomes = p[Keys.LARGE_BIOMES] ?: false,
            showBiomeBorders = p[Keys.SHOW_BORDERS] ?: true,
            showBiomeLabels = p[Keys.SHOW_LABELS] ?: true,
            showChunkGrid = p[Keys.SHOW_GRID] ?: false,
            showSlimeChunks = p[Keys.SHOW_SLIME] ?: false,
            dimUnhighlightedBiomes = p[Keys.DIM_BIOMES] ?: true,
            show3dWhenZoomed = p[Keys.SHOW_3D] ?: true,
            showFpsCounter = p[Keys.SHOW_FPS] ?: false,
            flyRenderChunks = p[Keys.FLY_CHUNKS] ?: 8,
            watermarkOnScreenshot = p[Keys.WATERMARK] ?: true,
            shaderQuality = p[Keys.SHADER_QUALITY]?.let { runCatching { ShaderQuality.valueOf(it) }.getOrNull() }
                ?: ShaderQuality.HIGH,
            timeOfDay = p[Keys.TIME_OF_DAY]?.let { runCatching { TimeOfDay.valueOf(it) }.getOrNull() }
                ?: TimeOfDay.NOON,
            weather = p[Keys.WEATHER]?.let { runCatching { WeatherMode.valueOf(it) }.getOrNull() }
                ?: WeatherMode.CLEAR,
            showClouds = p[Keys.SHOW_CLOUDS] ?: true
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun saveWorldConfig(seed: String, isBedrock: Boolean, versionLabel: String, largeBiomes: Boolean) {
        context.dataStore.edit {
            it[Keys.LAST_SEED] = seed
            it[Keys.IS_BEDROCK] = isBedrock
            it[Keys.VERSION_LABEL] = versionLabel
            it[Keys.LARGE_BIOMES] = largeBiomes
        }
    }

    suspend fun updateDisplay(
        showBiomeBorders: Boolean? = null,
        showBiomeLabels: Boolean? = null,
        showChunkGrid: Boolean? = null,
        showSlimeChunks: Boolean? = null,
        dimUnhighlightedBiomes: Boolean? = null,
        show3dWhenZoomed: Boolean? = null,
        showFpsCounter: Boolean? = null,
        flyRenderChunks: Int? = null,
        watermarkOnScreenshot: Boolean? = null,
        shaderQuality: ShaderQuality? = null,
        timeOfDay: TimeOfDay? = null,
        weather: WeatherMode? = null,
        showClouds: Boolean? = null
    ) {
        context.dataStore.edit { p ->
            showBiomeBorders?.let { p[Keys.SHOW_BORDERS] = it }
            showBiomeLabels?.let { p[Keys.SHOW_LABELS] = it }
            showChunkGrid?.let { p[Keys.SHOW_GRID] = it }
            showSlimeChunks?.let { p[Keys.SHOW_SLIME] = it }
            dimUnhighlightedBiomes?.let { p[Keys.DIM_BIOMES] = it }
            show3dWhenZoomed?.let { p[Keys.SHOW_3D] = it }
            showFpsCounter?.let { p[Keys.SHOW_FPS] = it }
            flyRenderChunks?.let { p[Keys.FLY_CHUNKS] = it }
            watermarkOnScreenshot?.let { p[Keys.WATERMARK] = it }
            shaderQuality?.let { p[Keys.SHADER_QUALITY] = it.name }
            timeOfDay?.let { p[Keys.TIME_OF_DAY] = it.name }
            weather?.let { p[Keys.WEATHER] = it.name }
            showClouds?.let { p[Keys.SHOW_CLOUDS] = it }
        }
    }
}
