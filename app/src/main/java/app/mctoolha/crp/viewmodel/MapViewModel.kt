package app.mctoolha.crp.viewmodel

import android.app.Activity
import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.View
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mctoolha.crp.data.AppDatabase
import app.mctoolha.crp.data.PinEntity
import app.mctoolha.crp.data.SettingsRepository
import app.mctoolha.crp.data.ShaderQuality
import app.mctoolha.crp.data.TimeOfDay
import app.mctoolha.crp.data.UserPreferences
import app.mctoolha.crp.data.WeatherMode
import app.mctoolha.crp.engine.CubiomesNative
import app.mctoolha.crp.gl.BlockTextureAtlas
import app.mctoolha.crp.model.LootContainerItem
import app.mctoolha.crp.model.LootMarker
import app.mctoolha.crp.model.MapStructureMarker
import app.mctoolha.crp.model.McCatalog
import app.mctoolha.crp.model.McDimension
import app.mctoolha.crp.model.SeedUtils
import app.mctoolha.crp.model.SelectedPoint
import app.mctoolha.crp.model.SlimeClusterResult
import app.mctoolha.crp.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

enum class ActiveSheet {
    NONE, SEED, VERSIONS, FIND, STRUCTURES, LOOT, BIOMES, PINS, DISPLAY, GOTO, SLIME
}

data class Terrain3DData(
    val gridSize: Int,
    val blockStep: Int,
    val centerX: Int,
    val centerZ: Int,
    val seed: Long,
    val mcVersion: Int,
    val dim: Int,
    val largeBiomes: Boolean,
    val packedHeightAndColor: IntArray
)

data class CaveVolumeData(
    val seed: Long,
    val mcVersion: Int,
    val largeBiomes: Boolean,
    val centerX: Int,
    val centerZ: Int,
    val gridXZ: Int,
    val stepXZ: Int,
    val yMin: Int,
    val yMax: Int,
    val stepY: Int,
    val cells: ByteArray
)

data class TileKey(
    val tx: Int,
    val tz: Int,
    val bpp: Int,
    val dim: Int,
    val yBucket: Int,
    val flags: Int,
    val epoch: Int
)

data class RenderedTile(
    val key: TileKey,
    val bitmap: ImageBitmap
)

data class BiomeLabel(
    val name: String,
    val worldX: Int,
    val worldZ: Int
)

data class MapUiState(
    val seedRaw: String = "-8293544266878610950",
    val seedInputDraft: String = "-8293544266878610950",
    val seedLong: Long = -8293544266878610950L,
    val isBedrock: Boolean = false,
    val versionLabel: String = "26.4.1",
    val largeBiomes: Boolean = false,
    val dimension: McDimension = McDimension.OVERWORLD,
    val centerX: Float = 0f,
    val centerZ: Float = 0f,
    val yLevel: Int = 74,
    val flyCameraY: Float = 96f,
    val surfaceApproxY: Int = 74,
    val blocksPerPixel: Float = 2.5f,
    val viewportWidthPx: Int = 720,
    val viewportHeightPx: Int = 1080,
    val cameraYawDeg: Float = 35f,
    val cameraPitchDeg: Float = 34f,
    val cameraDistance3D: Float = 40f,
    val is3DMode: Boolean = false,
    val isFlyMode: Boolean = false,
    val flySpeed: Int = 32,
    val isFullscreen: Boolean = false,
    val ySliderExpanded: Boolean = false,
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val visibleTiles: List<RenderedTile> = emptyList(),
    val biomeLabels: List<BiomeLabel> = emptyList(),
    val tileVersion: Int = 0,
    val worldSpawnX: Int = 0,
    val worldSpawnZ: Int = 0,
    val enabledStructures: Set<Int> = McCatalog.structures.filter { it.defaultEnabled }.map { it.cubiomesType }.toSet(),
    val showStructuresGlobal: Boolean = true,
    val structureMarkers: List<MapStructureMarker> = emptyList(),
    val highlightedBiomes: Set<Int> = emptySet(),
    val lootContainers: List<LootContainerItem> = McCatalog.defaultLootContainers,
    val lootMarkers: List<LootMarker> = emptyList(),
    val showLootOverlay: Boolean = false,
    val selectedPoint: SelectedPoint? = null,
    val findResults: List<SelectedPoint> = emptyList(),
    val findResultIndex: Int = 0,
    val isSearching: Boolean = false,
    val slimeClusters: List<SlimeClusterResult> = emptyList(),
    val terrain3D: Terrain3DData? = null,
    val farTerrain3D: Terrain3DData? = null,
    val caveVolume: CaveVolumeData? = null,
    val customPackLoaded: Boolean = false,
    val toastMessage: String? = null
) {
    /** Horizontal span of the viewport in Minecraft blocks. */
    val viewportBlocksWide: Int get() = (viewportWidthPx * blocksPerPixel).roundToInt().coerceAtLeast(1)

    /** Remaining blocks before auto-entering 3D mode (threshold = 200 blocks). */
    val blocksUntil3D: Int get() = (viewportBlocksWide - 200).coerceAtLeast(0)
}

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val settingsRepo = SettingsRepository(application)
    private val pinDao = AppDatabase.getInstance(application).pinDao()

    val preferences: StateFlow<UserPreferences> = settingsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    private val _ui = MutableStateFlow(
        MapUiState(customPackLoaded = BlockTextureAtlas.hasCustomPack(application))
    )
    val ui: StateFlow<MapUiState> = _ui.asStateFlow()

    val currentPins: StateFlow<List<PinEntity>> = _ui
        .combine(preferences) { s, _ -> s.seedLong to s.dimension.cubiomesDim }
        .flatMapLatest { (seed, dim) -> pinDao.observePins(seed, dim) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // LRU Tile Cache — keeps up to 110 crisp 128x128 tiles in memory for instant 60 FPS panning
    private val tilePx = 128
    private val tileCache: MutableMap<TileKey, ImageBitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<TileKey, ImageBitmap>(120, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TileKey, ImageBitmap>?): Boolean {
                return size > 110
            }
        }
    )
    private val inFlightTiles = ConcurrentHashMap.newKeySet<TileKey>()
    private val cacheEpoch = AtomicInteger(0)

    private var labelJob: Job? = null
    private var structJob: Job? = null
    private var searchJob: Job? = null
    private var terrainJob: Job? = null
    private var caveJob: Job? = null
    private var lastMapPrefsSig: Int = 0

    init {
        viewModelScope.launch(Dispatchers.IO) {
            pinDao.ensureLoaded()
        }
        viewModelScope.launch {
            preferences.collect { prefs ->
                val cur = _ui.value
                val parsed = SeedUtils.parseSeed(prefs.lastSeed)
                val changedWorld = cur.seedRaw != prefs.lastSeed ||
                    cur.isBedrock != prefs.isBedrock ||
                    cur.versionLabel != prefs.versionLabel ||
                    cur.largeBiomes != prefs.largeBiomes
                val mapPrefsSig = (if (prefs.showBiomeBorders) 1 else 0) or
                    (if (prefs.showBiomeLabels) 2 else 0) or
                    (if (prefs.showChunkGrid) 4 else 0) or
                    (if (prefs.showSlimeChunks) 8 else 0) or
                    (if (prefs.dimUnhighlightedBiomes) 16 else 0)
                if (changedWorld) {
                    lastMapPrefsSig = mapPrefsSig
                    clearTileCache()
                    _ui.update {
                        it.copy(
                            seedRaw = prefs.lastSeed,
                            seedInputDraft = prefs.lastSeed,
                            seedLong = parsed,
                            isBedrock = prefs.isBedrock,
                            versionLabel = prefs.versionLabel,
                            largeBiomes = prefs.largeBiomes,
                            terrain3D = null,
                            farTerrain3D = null,
                            caveVolume = null
                        )
                    }
                    refreshWorldSpawn()
                    requestVisibleTiles()
                    scheduleOverlaysAndLabels()
                } else if (mapPrefsSig != lastMapPrefsSig) {
                    lastMapPrefsSig = mapPrefsSig
                    clearTileCache()
                    requestVisibleTiles()
                    scheduleOverlaysAndLabels()
                }
            }
        }
        refreshWorldSpawn()
    }

    private fun clearTileCache() {
        cacheEpoch.incrementAndGet()
        tileCache.clear()
        inFlightTiles.clear()
    }

    fun updateViewportSize(widthPx: Int, heightPx: Int) {
        val cur = _ui.value
        if (widthPx > 32 && heightPx > 32 && (widthPx != cur.viewportWidthPx || heightPx != cur.viewportHeightPx)) {
            _ui.update { it.copy(viewportWidthPx = widthPx, viewportHeightPx = heightPx) }
            requestVisibleTiles()
            scheduleOverlaysAndLabels()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDynamicColor(enabled) }
    }

    fun updateDisplay(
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
        viewModelScope.launch {
            settingsRepo.updateDisplay(
                showBiomeBorders, showBiomeLabels, showChunkGrid,
                showSlimeChunks, dimUnhighlightedBiomes, show3dWhenZoomed,
                showFpsCounter, flyRenderChunks, watermarkOnScreenshot,
                shaderQuality, timeOfDay, weather, showClouds
            )
            if (showBiomeLabels != null) scheduleOverlaysAndLabels(includeStructures = false)
            if (flyRenderChunks != null && (_ui.value.is3DMode || _ui.value.isFlyMode)) {
                refreshTerrain3D()
            }
        }
    }

    fun importResourcePack(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val matched = BlockTextureAtlas.importResourcePackZip(appContext, uri)
            withContext(Dispatchers.Main) {
                _ui.update { it.copy(customPackLoaded = BlockTextureAtlas.hasCustomPack(appContext)) }
                if (matched > 0) {
                    showToast("Resource Pack dimuat ($matched tekstur blok)")
                } else {
                    showToast("File .zip tidak berisi tekstur blok standar")
                }
            }
        }
    }

    fun resetResourcePack() {
        viewModelScope.launch(Dispatchers.IO) {
            BlockTextureAtlas.clearCustomPack(appContext)
            withContext(Dispatchers.Main) {
                _ui.update { it.copy(customPackLoaded = false) }
                showToast("Kembali ke tekstur bawaan Astra Tool")
            }
        }
    }

    fun updateSeedDraft(draft: String) {
        _ui.update { it.copy(seedInputDraft = draft) }
    }

    fun randomizeSeed(): String {
        val r = Random.nextLong().toString()
        _ui.update { it.copy(seedInputDraft = r) }
        return r
    }

    fun loadWorld(seedRaw: String, isBedrock: Boolean, versionLabel: String, largeBiomes: Boolean) {
        val cleaned = seedRaw.ifBlank { "0" }
        val parsed = SeedUtils.parseSeed(cleaned)
        clearTileCache()
        _ui.update {
            it.copy(
                seedRaw = cleaned,
                seedInputDraft = cleaned,
                seedLong = parsed,
                isBedrock = isBedrock,
                versionLabel = versionLabel,
                largeBiomes = largeBiomes,
                selectedPoint = null,
                findResults = emptyList(),
                slimeClusters = emptyList(),
                terrain3D = null,
                farTerrain3D = null,
                caveVolume = null,
                lootMarkers = emptyList(),
                lootContainers = it.lootContainers.map { c -> c.copy(estimatedCount = 0) },
                activeSheet = ActiveSheet.NONE
            )
        }
        viewModelScope.launch {
            settingsRepo.saveWorldConfig(cleaned, isBedrock, versionLabel, largeBiomes)
        }
        refreshWorldSpawn()
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
        if (_ui.value.is3DMode || _ui.value.isFlyMode) refreshTerrain3D()
    }

    private fun refreshWorldSpawn() {
        val s = _ui.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
        viewModelScope.launch(Dispatchers.Default) {
            val sp = CubiomesNative.getWorldSpawn(s.seedLong, ver.cubiomesMc, s.largeBiomes)
            if (sp.size >= 2) {
                _ui.update { it.copy(worldSpawnX = sp[0], worldSpawnZ = sp[1]) }
            }
        }
    }

    fun setDimension(dim: McDimension) {
        clearTileCache()
        _ui.update {
            it.copy(
                dimension = dim,
                selectedPoint = null,
                findResults = emptyList(),
                terrain3D = null,
                farTerrain3D = null,
                caveVolume = null,
                lootMarkers = emptyList(),
                lootContainers = it.lootContainers.map { c -> c.copy(estimatedCount = 0) }
            )
        }
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
        if (_ui.value.is3DMode || _ui.value.isFlyMode) refreshTerrain3D()
    }

    fun setActiveSheet(sheet: ActiveSheet) {
        _ui.update {
            it.copy(activeSheet = if (it.activeSheet == sheet) ActiveSheet.NONE else sheet)
        }
    }

    fun closeSheet() {
        _ui.update { it.copy(activeSheet = ActiveSheet.NONE) }
    }

    fun toggleYSlider() {
        _ui.update { it.copy(ySliderExpanded = !it.ySliderExpanded) }
    }

    fun setYLevel(y: Int) {
        val clamped = y.coerceIn(-64, 320)
        val prev = _ui.value
        _ui.update {
            it.copy(
                yLevel = clamped,
                selectedPoint = it.selectedPoint?.copy(y = clamped)
            )
        }
        // In 3D mode, GPU fragment shader handles uCutY instantaneously (0 ms, no mesh rebuild).
        if (!prev.is3DMode && !prev.isFlyMode) {
            requestVisibleTiles()
            scheduleOverlaysAndLabels(includeStructures = false)
        } else {
            refreshCaveVolumeIfNeeded()
        }
    }

    fun adjustFlyAltitude(delta: Float) {
        _ui.update { it.copy(flyCameraY = (it.flyCameraY + delta).coerceIn(-56f, 320f)) }
        refreshCaveVolumeIfNeeded()
    }

    fun jumpToSurface() { setYLevel(_ui.value.surfaceApproxY) }
    fun jumpToUnderground() { setYLevel(-28) }

    fun panByPixels(dxPx: Float, dyPx: Float) {
        _ui.update { s ->
            s.copy(
                centerX = s.centerX - dxPx * s.blocksPerPixel,
                centerZ = s.centerZ - dyPx * s.blocksPerPixel
            )
        }
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
    }

    fun pan3D(dxPx: Float, dyPx: Float) {
        val s = _ui.value
        // Scale sensitivity by orbit distance so panning feels anchored under your finger
        val scale = (s.cameraDistance3D / 650f).coerceIn(0.025f, 0.28f)
        val rad = Math.toRadians(s.cameraYawDeg.toDouble())
        val cosY = cos(rad).toFloat()
        val sinY = sin(rad).toFloat()
        // Screen right = (cosY, sinY), screen down = (-sinY, cosY) in world XZ
        val worldDx = (-dxPx * cosY + dyPx * sinY) * scale
        val worldDz = (-dxPx * sinY - dyPx * cosY) * scale
        val nextX = s.centerX + worldDx
        val nextZ = s.centerZ + worldDz
        _ui.update { it.copy(centerX = nextX, centerZ = nextZ) }
        val td = s.terrain3D
        if (td == null || abs(nextX - td.centerX) > 20f || abs(nextZ - td.centerZ) > 20f) {
            refreshTerrain3D()
        }
    }

    private fun exitBlocksPerPixel(widthPx: Int): Float =
        (320f / widthPx.coerceAtLeast(1)).coerceIn(0.28f, 3.0f)

    fun zoomBy(factor: Float) {
        val prefs = preferences.value
        val cur = _ui.value
        if (cur.is3DMode || cur.isFlyMode) {
            val nextDist = (cur.cameraDistance3D / factor).coerceIn(10f, 140f)
            if (nextDist >= 136f && !cur.isFlyMode) {
                // Smooth auto-return from 3D back to 2D with proportional span outside threshold
                _ui.update {
                    it.copy(
                        is3DMode = false,
                        blocksPerPixel = exitBlocksPerPixel(cur.viewportWidthPx),
                        cameraDistance3D = 42f
                    )
                }
                requestVisibleTiles()
                scheduleOverlaysAndLabels()
            } else {
                _ui.update { it.copy(cameraDistance3D = nextDist) }
            }
            return
        }

        val minBpp = 0.12f
        val nextBpp = (cur.blocksPerPixel / factor).coerceIn(minBpp, 32f)
        val span = (cur.viewportWidthPx * nextBpp).roundToInt()
        if (prefs.show3dWhenZoomed && span < 200 && factor > 1f) {
            // Auto-enter 3D mode when zooming in closer than ~200 blocks
            _ui.update {
                it.copy(
                    blocksPerPixel = nextBpp,
                    is3DMode = true,
                    cameraDistance3D = 44f
                )
            }
            refreshTerrain3D()
            return
        }

        _ui.update { it.copy(blocksPerPixel = nextBpp) }
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
    }

    fun resetNorth() {
        _ui.update { it.copy(cameraYawDeg = 0f) }
        showToast("Kompas direset ke Utara (N)")
    }

    fun resetView() {
        _ui.update { s ->
            s.copy(
                centerX = s.worldSpawnX.toFloat(),
                centerZ = s.worldSpawnZ.toFloat(),
                blocksPerPixel = 2.5f,
                yLevel = s.surfaceApproxY,
                cameraYawDeg = 35f,
                cameraPitchDeg = 34f,
                cameraDistance3D = 40f,
                flyCameraY = (s.surfaceApproxY + 18).toFloat(),
                is3DMode = false,
                isFlyMode = false
            )
        }
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
    }

    fun toggleFullscreen() {
        _ui.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    private fun getLocalTerrainHeight(s: MapUiState): Int {
        val td = s.terrain3D ?: return s.surfaceApproxY
        val n = td.gridSize
        val half = n / 2
        val gx = (s.centerX.roundToInt() - td.centerX + half).coerceIn(0, n - 1)
        val gz = (s.centerZ.roundToInt() - td.centerZ + half).coerceIn(0, n - 1)
        return td.packedHeightAndColor[(gz * n + gx) * 2].coerceIn(-64, 320)
    }

    fun setFlyMode(enabled: Boolean) {
        _ui.update {
            val safeFloor = maxOf(getLocalTerrainHeight(it), if (it.dimension == McDimension.OVERWORLD) 62 else 32)
            it.copy(
                isFlyMode = enabled,
                is3DMode = if (enabled) true else it.is3DMode,
                cameraPitchDeg = if (enabled) 12f else 34f,
                flyCameraY = if (enabled) (safeFloor + 18).toFloat().coerceAtLeast(it.yLevel + 4f) else it.flyCameraY,
                activeSheet = if (enabled) ActiveSheet.NONE else it.activeSheet
            )
        }
        if (enabled) {
            refreshTerrain3D()
            refreshCaveVolumeIfNeeded()
        }
    }

    fun exit3DTo2D() {
        _ui.update {
            it.copy(
                is3DMode = false,
                isFlyMode = false,
                blocksPerPixel = exitBlocksPerPixel(it.viewportWidthPx)
            )
        }
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
    }

    fun adjustFlySpeed(delta: Int) {
        _ui.update { it.copy(flySpeed = (it.flySpeed + delta).coerceIn(4, 128)) }
    }

    fun moveFlyContinuous(forward: Float, strafe: Float, dtSeconds: Float) {
        if (abs(forward) < 0.02f && abs(strafe) < 0.02f) return
        val s = _ui.value
        val rad = Math.toRadians(s.cameraYawDeg.toDouble())
        val dist = s.flySpeed * dtSeconds
        val dx = (sin(rad) * forward + cos(rad) * strafe).toFloat() * dist
        val dz = (-cos(rad) * forward + sin(rad) * strafe).toFloat() * dist
        val nextX = s.centerX + dx
        val nextZ = s.centerZ + dz
        _ui.update { it.copy(centerX = nextX, centerZ = nextZ) }
        val td = s.terrain3D
        if (td == null || abs(nextX - td.centerX) > 20f || abs(nextZ - td.centerZ) > 20f) {
            refreshTerrain3D()
        }
    }

    fun rotateCamera3D(deltaYaw: Float, deltaPitch: Float) {
        _ui.update {
            it.copy(
                cameraYawDeg = (it.cameraYawDeg + deltaYaw) % 360f,
                cameraPitchDeg = (it.cameraPitchDeg + deltaPitch).coerceIn(if (it.isFlyMode) -35f else 18f, 78f)
            )
        }
    }

    fun goToCoordinates(x: Int, z: Int) {
        _ui.update {
            it.copy(
                centerX = x.toFloat(),
                centerZ = z.toFloat(),
                activeSheet = ActiveSheet.NONE
            )
        }
        selectWorldPoint(x, z)
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
        if (_ui.value.is3DMode || _ui.value.isFlyMode) refreshTerrain3D()
    }

    fun goToWorldSpawn() {
        val s = _ui.value
        goToCoordinates(s.worldSpawnX, s.worldSpawnZ)
    }

    fun selectBlock3D(x: Int, y: Int, z: Int, blockName: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val existingPin = currentPins.value.firstOrNull {
                abs(it.x - x) <= 4 && abs(it.z - z) <= 4
            }
            _ui.update {
                it.copy(
                    selectedPoint = SelectedPoint(
                        title = existingPin?.name ?: blockName,
                        x = x,
                        y = y,
                        z = z,
                        category = "block",
                        isPinned = existingPin != null,
                        pinId = existingPin?.id
                    )
                )
            }
        }
    }

    fun selectWorldPoint(blockX: Int, blockZ: Int, customTitle: String? = null, category: String = "point") {
        val s = _ui.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
        viewModelScope.launch(Dispatchers.Default) {
            val title = customTitle ?: run {
                val bId = CubiomesNative.getBiomeAt(
                    s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                    blockX, s.yLevel, blockZ
                )
                SeedUtils.formatBiomeName(CubiomesNative.getBiomeName(ver.cubiomesMc, bId))
            }
            val existingPin = currentPins.value.firstOrNull {
                abs(it.x - blockX) <= 8 && abs(it.z - blockZ) <= 8
            }
            _ui.update {
                it.copy(
                    selectedPoint = SelectedPoint(
                        title = existingPin?.name ?: title,
                        x = blockX,
                        y = it.yLevel,
                        z = blockZ,
                        category = category,
                        isPinned = existingPin != null,
                        pinId = existingPin?.id
                    )
                )
            }
        }
    }

    fun clearSelection() { _ui.update { it.copy(selectedPoint = null) } }

    fun toggleSelectedPin() {
        val sel = _ui.value.selectedPoint ?: return
        val s = _ui.value
        viewModelScope.launch(Dispatchers.IO) {
            if (sel.isPinned && sel.pinId != null) {
                pinDao.deletePinById(sel.pinId)
                _ui.update { st ->
                    val cur = st.selectedPoint
                    if (cur != null && cur.pinId == sel.pinId) st.copy(selectedPoint = cur.copy(isPinned = false, pinId = null)) else st
                }
                showToast("Pin dihapus (Unpinned)")
            } else {
                val id = pinDao.insertPin(
                    PinEntity(
                        seed = s.seedLong,
                        dim = s.dimension.cubiomesDim,
                        name = sel.title,
                        x = sel.x,
                        y = sel.y,
                        z = sel.z,
                        category = sel.category
                    )
                )
                _ui.update { st ->
                    val cur = st.selectedPoint
                    if (cur != null && cur.x == sel.x && cur.z == sel.z) st.copy(selectedPoint = cur.copy(isPinned = true, pinId = id)) else st
                }
                showToast("Pin disimpan offline: ${sel.title}")
            }
        }
    }

    fun deletePin(pin: PinEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            pinDao.deletePin(pin)
            val sel = _ui.value.selectedPoint
            if (sel != null && sel.pinId == pin.id) {
                _ui.update { it.copy(selectedPoint = sel.copy(isPinned = false, pinId = null)) }
            }
            showToast("Pin dihapus")
        }
    }

    fun renamePin(pin: PinEntity, newName: String) {
        val cleaned = newName.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            pinDao.renamePin(pin.id, cleaned)
            val sel = _ui.value.selectedPoint
            if (sel != null && sel.pinId == pin.id) {
                _ui.update { it.copy(selectedPoint = sel.copy(title = cleaned)) }
            }
            showToast("Nama pin diperbarui")
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        _ui.update { it.copy(isSearching = false) }
        showToast("Pencarian dibatalkan")
    }

    fun toggleStructure(type: Int) {
        _ui.update { s ->
            val next = if (type in s.enabledStructures) s.enabledStructures - type else s.enabledStructures + type
            s.copy(enabledStructures = next)
        }
        scheduleOverlaysAndLabels()
    }

    fun setStructuresPreset(preset: String) {
        val dim = _ui.value.dimension
        val allForDim = McCatalog.structures.filter { it.dim == dim }
        val next = when (preset) {
            "all" -> allForDim.map { it.cubiomesType }.toSet()
            "none" -> emptySet()
            else -> allForDim.filter { it.defaultEnabled }.map { it.cubiomesType }.toSet()
        }
        _ui.update { it.copy(enabledStructures = next) }
        scheduleOverlaysAndLabels()
    }

    fun toggleShowStructuresGlobal(enabled: Boolean) {
        _ui.update { it.copy(showStructuresGlobal = enabled) }
        scheduleOverlaysAndLabels()
    }

    fun toggleBiomeHighlight(biomeId: Int) {
        clearTileCache()
        _ui.update { s ->
            val next = if (biomeId in s.highlightedBiomes) s.highlightedBiomes - biomeId else s.highlightedBiomes + biomeId
            s.copy(highlightedBiomes = next)
        }
        requestVisibleTiles()
    }

    fun clearBiomeHighlights() {
        clearTileCache()
        _ui.update { it.copy(highlightedBiomes = emptySet()) }
        requestVisibleTiles()
    }

    fun toggleLootContainer(key: String) {
        _ui.update { s ->
            s.copy(lootContainers = s.lootContainers.map { if (it.key == key) it.copy(enabled = !it.enabled) else it })
        }
    }

    fun toggleLootOverlay(enabled: Boolean) {
        _ui.update { it.copy(showLootOverlay = enabled) }
        if (enabled) scheduleOverlaysAndLabels(includeStructures = true)
    }

    fun findNearestStructure(structureType: Int, originX: Int, originZ: Int, villageBiomeFilter: Int) {
        searchJob?.cancel()
        val s = _ui.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
        val item = McCatalog.structures.firstOrNull { it.cubiomesType == structureType }
        _ui.update { it.copy(isSearching = true) }

        searchJob = viewModelScope.launch(Dispatchers.Default) {
            val raw = CubiomesNative.findNearestStructures(
                s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                structureType, originX, originZ, villageBiomeFilter, 10
            )
            val list = mutableListOf<SelectedPoint>()
            var i = 0
            while (i + 2 < raw.size) {
                list.add(SelectedPoint(item?.name ?: "Structure", raw[i], s.yLevel, raw[i + 1], item?.key ?: "structure"))
                i += 3
            }
            withContext(Dispatchers.Main) {
                if (list.isNotEmpty()) {
                    val first = list.first()
                    _ui.update {
                        it.copy(
                            isSearching = false,
                            findResults = list,
                            findResultIndex = 0,
                            centerX = first.x.toFloat(),
                            centerZ = first.z.toFloat(),
                            selectedPoint = first,
                            activeSheet = ActiveSheet.NONE
                        )
                    }
                    requestVisibleTiles()
                    scheduleOverlaysAndLabels()
                    if (_ui.value.is3DMode || _ui.value.isFlyMode) refreshTerrain3D()
                    showToast("Ditemukan ${list.size} ${first.title} terdekat")
                } else {
                    _ui.update { it.copy(isSearching = false) }
                    showToast("Tidak ditemukan dalam radius pencarian")
                }
            }
        }
    }

    fun findNearestBiome(biomeId: Int, biomeName: String, originX: Int, originZ: Int) {
        searchJob?.cancel()
        val s = _ui.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
        _ui.update { it.copy(isSearching = true) }

        searchJob = viewModelScope.launch(Dispatchers.Default) {
            val res = CubiomesNative.findNearestBiome(
                s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                biomeId, originX, originZ, s.yLevel, 8000
            )
            withContext(Dispatchers.Main) {
                if (res.size >= 2) {
                    val pt = SelectedPoint(biomeName, res[0], s.yLevel, res[1], "biome")
                    _ui.update {
                        it.copy(
                            isSearching = false,
                            centerX = pt.x.toFloat(),
                            centerZ = pt.z.toFloat(),
                            selectedPoint = pt,
                            activeSheet = ActiveSheet.NONE
                        )
                    }
                    requestVisibleTiles()
                    scheduleOverlaysAndLabels()
                    if (_ui.value.is3DMode || _ui.value.isFlyMode) refreshTerrain3D()
                    showToast("$biomeName ditemukan di (${pt.x}, ${pt.z})")
                } else {
                    _ui.update { it.copy(isSearching = false) }
                    showToast("$biomeName tidak ditemukan dalam 8000 blok")
                }
            }
        }
    }

    fun stepFindResult(delta: Int) {
        val s = _ui.value
        if (s.findResults.isEmpty()) return
        val nextIdx = (s.findResultIndex + delta + s.findResults.size) % s.findResults.size
        val target = s.findResults[nextIdx]
        _ui.update {
            it.copy(
                findResultIndex = nextIdx,
                centerX = target.x.toFloat(),
                centerZ = target.z.toFloat(),
                selectedPoint = target
            )
        }
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
        if (_ui.value.is3DMode || _ui.value.isFlyMode) refreshTerrain3D()
    }

    fun jumpToSlimeCluster(x: Int, z: Int) {
        viewModelScope.launch {
            settingsRepo.updateDisplay(showSlimeChunks = true)
            clearTileCache()
            goToCoordinates(x, z)
        }
    }

    fun searchSlimeClusters(w: Int, h: Int, maxDist: Int) {
        searchJob?.cancel()
        val s = _ui.value
        _ui.update { it.copy(isSearching = true) }
        searchJob = viewModelScope.launch(Dispatchers.Default) {
            val raw = CubiomesNative.findSlimeClusters(s.seedLong, s.isBedrock, w, h, maxDist, 15)
            val list = mutableListOf<SlimeClusterResult>()
            var i = 0
            while (i + 2 < raw.size) {
                list.add(SlimeClusterResult(raw[i], raw[i + 1], raw[i + 2]))
                i += 3
            }
            _ui.update { it.copy(isSearching = false, slimeClusters = list) }
        }
    }

    fun showToast(msg: String) {
        _ui.update { it.copy(toastMessage = msg) }
        viewModelScope.launch {
            delay(2000)
            _ui.update { if (it.toastMessage == msg) it.copy(toastMessage = null) else it }
        }
    }

    fun saveScreenshot(context: Context, view: View) {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) {
            showToast("Gagal mengambil tangkapan layar")
            return
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val activity = context as? Activity
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val loc = IntArray(2)
            view.getLocationInWindow(loc)
            val rect = android.graphics.Rect(loc[0], loc[1], loc[0] + w, loc[1] + h)
            PixelCopy.request(
                activity.window,
                rect,
                bitmap,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        writeScreenshotToGallery(context, bitmap)
                    } else if (_ui.value.is3DMode || _ui.value.isFlyMode) {
                        bitmap.recycle()
                        showToast("Gagal menangkap layar 3D (PixelCopy error $result)")
                    } else {
                        val c = Canvas(bitmap)
                        view.draw(c)
                        writeScreenshotToGallery(context, bitmap)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } else {
            val c = Canvas(bitmap)
            view.draw(c)
            writeScreenshotToGallery(context, bitmap)
        }
    }

    private fun writeScreenshotToGallery(context: Context, bitmap: Bitmap) {
        val s = _ui.value
        val addWatermark = preferences.value.watermarkOnScreenshot
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (addWatermark) {
                    val c = Canvas(bitmap)
                    val yText = if (s.isFlyMode) "Fly Y ${s.flyCameraY.roundToInt()}" else "Y ${s.yLevel}"
                    val text = "Astra Tool • Seed ${s.seedRaw} • ${s.dimension.label} • X ${s.centerX.roundToInt()} $yText Z ${s.centerZ.roundToInt()}"
                    val bgPaint = Paint().apply {
                        color = Color.argb(170, 0, 0, 0)
                        style = Paint.Style.FILL
                    }
                    val txtPaint = Paint().apply {
                        color = Color.WHITE
                        isAntiAlias = true
                        textSize = (bitmap.width * 0.028f).coerceIn(20f, 34f)
                        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    }
                    val pad = 20f
                    val tw = txtPaint.measureText(text)
                    val barH = txtPaint.textSize + pad * 1.4f
                    c.drawRoundRect(
                        16f, bitmap.height - barH - 16f,
                        (16f + tw + pad * 2f).coerceAtMost(bitmap.width - 16f), bitmap.height - 16f,
                        18f, 18f, bgPaint
                    )
                    c.drawText(text, 16f + pad, bitmap.height - 16f - pad * 0.7f, txtPaint)
                }

                val name = "AstraTool_${s.seedLong}_${System.currentTimeMillis()}.png"
                val cv = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AstraTool")
                    }
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    withContext(Dispatchers.Main) {
                        showToast("Screenshot disimpan di Pictures/AstraTool")
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        showToast("Gagal menyimpan screenshot")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Gagal menyimpan screenshot: ${e.message ?: "error"}")
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun chooseTileBppTier(bpp: Float): Int = when {
        bpp <= 2.2f -> 2
        bpp <= 5.0f -> 4
        bpp <= 10.5f -> 8
        bpp <= 22.0f -> 16
        else -> 32
    }

    private fun requestVisibleTiles() {
        val s = _ui.value
        if (s.is3DMode || s.isFlyMode) return
        val prefs = preferences.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)

        val bppTier = chooseTileBppTier(s.blocksPerPixel * 1.15f)
        val tileWorldBlocks = tilePx * bppTier
        val halfW = (s.viewportWidthPx / 2f) * s.blocksPerPixel
        val halfH = (s.viewportHeightPx / 2f) * s.blocksPerPixel

        val txMin = floor((s.centerX - halfW) / tileWorldBlocks).toInt()
        val txMax = floor((s.centerX + halfW) / tileWorldBlocks).toInt()
        val tzMin = floor((s.centerZ - halfH) / tileWorldBlocks).toInt()
        val tzMax = floor((s.centerZ + halfH) / tileWorldBlocks).toInt()

        val flags = (if (prefs.showBiomeBorders) 1 else 0) or
            (if (prefs.showSlimeChunks) 2 else 0) or
            (if (prefs.showChunkGrid) 4 else 0) or
            (if (prefs.dimUnhighlightedBiomes) 8 else 0)
        // On Overworld surface (Y >= 52) avoid busting tile cache when dragging Y near surface;
        // matches cubiomes_jni.c underground slice threshold (yLevel < 52) and lava level (Y <= -54).
        val yBucket = if (s.dimension == McDimension.OVERWORLD && s.yLevel >= 52) 999 else Math.floorDiv(s.yLevel, 8)
        val epoch = cacheEpoch.get()
        val hlArr = if (s.highlightedBiomes.isEmpty()) null else s.highlightedBiomes.toIntArray()

        val ready = mutableListOf<RenderedTile>()
        val missing = mutableListOf<TileKey>()

        for (tz in tzMin..tzMax) {
            for (tx in txMin..txMax) {
                val key = TileKey(tx, tz, bppTier, s.dimension.cubiomesDim, yBucket, flags, epoch)
                val cached = tileCache[key]
                if (cached != null) {
                    ready.add(RenderedTile(key, cached))
                } else {
                    missing.add(key)
                }
            }
        }

        // Immediately publish cached tiles so pan/zoom never flashes black
        _ui.update { it.copy(visibleTiles = ready, tileVersion = it.tileVersion + 1) }

        // Dispatch missing tiles in parallel (non-blocking, deduplicated via inFlightTiles)
        for (key in missing) {
            if (!inFlightTiles.add(key)) continue
            viewModelScope.launch(Dispatchers.Default) {
                try {
                    val startX = key.tx * tilePx * key.bpp
                    val startZ = key.tz * tilePx * key.bpp
                    val pixels = CubiomesNative.renderBiomeTile(
                        seed = s.seedLong,
                        mcVersion = ver.cubiomesMc,
                        dim = key.dim,
                        largeBiomes = s.largeBiomes,
                        isBedrock = s.isBedrock,
                        startBlockX = startX,
                        startBlockZ = startZ,
                        yLevel = s.yLevel,
                        blocksPerPixel = key.bpp,
                        widthPx = tilePx,
                        heightPx = tilePx,
                        showBorders = prefs.showBiomeBorders,
                        showSlimeChunks = prefs.showSlimeChunks,
                        showChunkGrid = prefs.showChunkGrid,
                        highlightBiomes = hlArr,
                        dimUnhighlighted = prefs.dimUnhighlightedBiomes
                    )
                    if (pixels != null && pixels.size == tilePx * tilePx && key.epoch == cacheEpoch.get()) {
                        val img = Bitmap.createBitmap(pixels, tilePx, tilePx, Bitmap.Config.ARGB_8888).asImageBitmap()
                        if (key.epoch == cacheEpoch.get()) {
                            tileCache[key] = img
                            val cur = _ui.value
                            val curTier = chooseTileBppTier(cur.blocksPerPixel * 1.15f)
                            if (cur.seedLong == s.seedLong && cur.dimension.cubiomesDim == key.dim && curTier == key.bpp) {
                                _ui.update { st ->
                                    val list = (st.visibleTiles.filterNot { it.key == key } + RenderedTile(key, img))
                                    st.copy(visibleTiles = list, tileVersion = st.tileVersion + 1)
                                }
                            }
                        }
                    }
                } finally {
                    inFlightTiles.remove(key)
                }
            }
        }
    }

    private fun scheduleOverlaysAndLabels(includeStructures: Boolean = true) {
        val s = _ui.value
        val prefs = preferences.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)

        val rawHalfW = (s.viewportWidthPx / 2f) * s.blocksPerPixel
        val rawHalfH = (s.viewportHeightPx / 2f) * s.blocksPerPixel
        val halfW = if (s.is3DMode || s.isFlyMode) maxOf(rawHalfW, 192f) else rawHalfW
        val halfH = if (s.is3DMode || s.isFlyMode) maxOf(rawHalfH, 192f) else rawHalfH
        val minX = (s.centerX - halfW).roundToInt()
        val maxX = (s.centerX + halfW).roundToInt()
        val minZ = (s.centerZ - halfH).roundToInt()
        val maxZ = (s.centerZ + halfH).roundToInt()

        // Biome labels sampling
        labelJob?.cancel()
        labelJob = viewModelScope.launch(Dispatchers.Default) {
            if (!prefs.showBiomeLabels) {
                _ui.update { it.copy(biomeLabels = emptyList()) }
                return@launch
            }
            delay(60)
            val cols = 8
            val rows = 10
            val seen = mutableSetOf<Int>()
            val labels = mutableListOf<BiomeLabel>()
            for (r in 1 until rows) {
                val wz = minZ + ((maxZ - minZ) * r) / rows
                for (c in 1 until cols) {
                    val wx = minX + ((maxX - minX) * c) / cols
                    val bId = CubiomesNative.getBiomeAt(s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes, wx, s.yLevel, wz)
                    if (bId >= 0 && seen.add(bId)) {
                        val name = SeedUtils.formatBiomeName(CubiomesNative.getBiomeName(ver.cubiomesMc, bId))
                        labels.add(BiomeLabel(name, wx, wz))
                    }
                }
            }
            _ui.update { it.copy(biomeLabels = labels) }
        }

        if (!includeStructures) return

        // Structure markers
        structJob?.cancel()
        structJob = viewModelScope.launch(Dispatchers.Default) {
            delay(60)
            if (!s.showStructuresGlobal || s.enabledStructures.isEmpty()) {
                _ui.update { st ->
                    st.copy(
                        structureMarkers = emptyList(),
                        lootMarkers = emptyList(),
                        lootContainers = st.lootContainers.map { c -> c.copy(estimatedCount = 0) }
                    )
                }
                return@launch
            }
            val includeSh = -100 in s.enabledStructures
            val typesArr = s.enabledStructures.filter { it >= 0 }.toIntArray()
            val raw = CubiomesNative.findStructuresInArea(
                s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                minX, minZ, maxX, maxZ, typesArr, includeSh
            )
            val out = mutableListOf<MapStructureMarker>()
            var i = 0
            while (i + 3 < raw.size) {
                val t = raw[i]
                val info = McCatalog.structures.firstOrNull { it.cubiomesType == t }
                if (info != null) {
                    out.add(MapStructureMarker(t, info.name, info.key, raw[i + 1], raw[i + 2], raw[i + 3]))
                }
                i += 4
            }
            _ui.update { it.copy(structureMarkers = out) }
            // Compute deterministic seeded loot containers only when Loot overlay is enabled
            if (!s.showLootOverlay || out.isEmpty()) {
                _ui.update { st ->
                    st.copy(
                        lootMarkers = emptyList(),
                        lootContainers = st.lootContainers.map { c -> c.copy(estimatedCount = 0) }
                    )
                }
            } else {
                val stTypes = out.map { it.type }.toIntArray()
                val stXs = out.map { it.x }.toIntArray()
                val stZs = out.map { it.z }.toIntArray()
                val lootRaw = CubiomesNative.computeLootContainers(s.seedLong, stTypes, stXs, stZs)
                val lootKeys = arrayOf("chest", "cartchest", "barrel", "arch", "pot", "dispenser")
                val markersOut = mutableListOf<LootMarker>()
                val totals = mutableMapOf<String, Int>()
                var li = 0
                while (li + 4 < lootRaw.size) {
                    val code = lootRaw[li]
                    if (code in lootKeys.indices) {
                        val k = lootKeys[code]
                        val cnt = lootRaw[li + 4]
                        markersOut.add(LootMarker(k, lootRaw[li + 1], lootRaw[li + 2], lootRaw[li + 3], cnt))
                        totals[k] = (totals[k] ?: 0) + cnt
                    }
                    li += 5
                }
                _ui.update { st ->
                    st.copy(
                        lootMarkers = markersOut,
                        lootContainers = st.lootContainers.map { c -> c.copy(estimatedCount = totals[c.key] ?: 0) }
                    )
                }
            }
        }
    }

    private fun refreshCaveVolumeIfNeeded() {
        val s = _ui.value
        if (s.dimension != McDimension.OVERWORLD) {
            if (s.caveVolume != null) _ui.update { it.copy(caveVolume = null) }
            return
        }
        if (!(s.is3DMode || s.isFlyMode)) return
        val wantCaves = s.yLevel < (s.surfaceApproxY - 4) || (s.isFlyMode && s.flyCameraY < s.surfaceApproxY - 2)
        if (!wantCaves) {
            if (s.caveVolume != null) _ui.update { it.copy(caveVolume = null) }
            return
        }
        caveJob?.cancel()
        caveJob = viewModelScope.launch(Dispatchers.Default) {
            val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
            val cx = s.centerX.roundToInt()
            val cz = s.centerZ.roundToInt()
            val gridXZ = 28
            val stepXZ = 3
            val yMin = -60
            val yMax = (s.surfaceApproxY - 6).coerceIn(-40, 64)
            val stepY = 4
            val prev = s.caveVolume
            if (prev != null &&
                prev.seed == s.seedLong &&
                prev.mcVersion == ver.cubiomesMc &&
                prev.largeBiomes == s.largeBiomes &&
                abs(cx - prev.centerX) <= 18 &&
                abs(cz - prev.centerZ) <= 18 &&
                prev.yMax == yMax
            ) return@launch
            val raw = CubiomesNative.getCaveVolume(s.seedLong, ver.cubiomesMc, s.largeBiomes, cx, cz, gridXZ, stepXZ, yMin, yMax, stepY)
            if (raw != null && raw.isNotEmpty()) {
                _ui.update {
                    it.copy(caveVolume = CaveVolumeData(s.seedLong, ver.cubiomesMc, s.largeBiomes, cx, cz, gridXZ, stepXZ, yMin, yMax, stepY, raw))
                }
            }
        }
    }

    private fun refreshTerrain3D() {
        terrainJob?.cancel()
        terrainJob = viewModelScope.launch(Dispatchers.Default) {
            val s = _ui.value
            val prefs = preferences.value
            val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
            // Accurate 16 blocks per chunk (6/8/10 ch -> 96/128/160 blocks) + 384x384 far horizon LOD
            val innerGrid = (prefs.flyRenderChunks * 16).coerceIn(96, 160)
            val innerStep = 1
            val cx = s.centerX.roundToInt()
            val cz = s.centerZ.roundToInt()
            val rawInner = CubiomesNative.getTerrainGrid(
                s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                cx, cz, innerGrid, innerStep
            )

            // Regenerate outer 384x384 LOD ring when center moves >32 blocks, seed, version, or dimension changes
            val prevFar = s.farTerrain3D
            val needFar = prevFar == null ||
                prevFar.seed != s.seedLong ||
                prevFar.mcVersion != ver.cubiomesMc ||
                prevFar.dim != s.dimension.cubiomesDim ||
                prevFar.largeBiomes != s.largeBiomes ||
                abs(cx - prevFar.centerX) > 32 ||
                abs(cz - prevFar.centerZ) > 32
            val farGrid = 96
            val farStep = 4
            val rawFar = if (needFar) {
                CubiomesNative.getTerrainGrid(
                    s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                    cx, cz, farGrid, farStep
                )
            } else null

            val newInner = if (rawInner != null && rawInner.size == innerGrid * innerGrid * 2) {
                Terrain3DData(innerGrid, innerStep, cx, cz, s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes, rawInner)
            } else null
            val newFar = if (rawFar != null && rawFar.size == farGrid * farGrid * 2) {
                Terrain3DData(farGrid, farStep, cx, cz, s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes, rawFar)
            } else prevFar

            if (newInner != null) {
                val half = innerGrid / 2
                val surfH = newInner.packedHeightAndColor[(half * innerGrid + half) * 2]
                val clampedSurf = surfH.coerceIn(-64, 320)
                _ui.update {
                    it.copy(
                        surfaceApproxY = if (s.dimension == McDimension.OVERWORLD) clampedSurf else it.surfaceApproxY,
                        terrain3D = newInner,
                        farTerrain3D = newFar
                    )
                }
                refreshCaveVolumeIfNeeded()
                if (s.showStructuresGlobal && s.enabledStructures.isNotEmpty()) {
                    scheduleOverlaysAndLabels(includeStructures = true)
                }
            }
        }
    }
}
