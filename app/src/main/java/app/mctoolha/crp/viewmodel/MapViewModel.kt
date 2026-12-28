package app.mctoolha.crp.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mctoolha.crp.data.AppDatabase
import app.mctoolha.crp.data.PinEntity
import app.mctoolha.crp.data.SettingsRepository
import app.mctoolha.crp.data.UserPreferences
import app.mctoolha.crp.engine.CubiomesNative
import app.mctoolha.crp.gl.BlockTextureAtlas
import app.mctoolha.crp.model.LootContainerItem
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
    val packedHeightAndColor: IntArray
)

data class TileKey(
    val tx: Int,
    val tz: Int,
    val bpp: Int,
    val dim: Int,
    val yBucket: Int,
    val flags: Int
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
    val seedLong: Long = -8293544266878610950L,
    val isBedrock: Boolean = false,
    val versionLabel: String = "26.4.1",
    val largeBiomes: Boolean = false,
    val dimension: McDimension = McDimension.OVERWORLD,
    val centerX: Float = 0f,
    val centerZ: Float = 0f,
    val yLevel: Int = 74,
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
    val showLootOverlay: Boolean = false,
    val selectedPoint: SelectedPoint? = null,
    val findResults: List<SelectedPoint> = emptyList(),
    val findResultIndex: Int = 0,
    val isSearching: Boolean = false,
    val slimeClusters: List<SlimeClusterResult> = emptyList(),
    val terrain3D: Terrain3DData? = null,
    val customPackLoaded: Boolean = false,
    val toastMessage: String? = null
) {
    /** Approximate horizontal span of the viewport in Minecraft blocks. */
    val viewportBlocksWide: Int get() = (viewportWidthPx * blocksPerPixel * 0.42f).roundToInt().coerceAtLeast(1)

    /** Remaining blocks before auto-entering 3D mode (threshold = 450 blocks). */
    val blocksUntil3D: Int get() = (viewportBlocksWide - 450).coerceAtLeast(0)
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

    private var labelJob: Job? = null
    private var structJob: Job? = null
    private var searchJob: Job? = null
    private var terrainJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.collect { prefs ->
                val cur = _ui.value
                val parsed = SeedUtils.parseSeed(prefs.lastSeed)
                val changedWorld = cur.seedRaw != prefs.lastSeed ||
                    cur.isBedrock != prefs.isBedrock ||
                    cur.versionLabel != prefs.versionLabel ||
                    cur.largeBiomes != prefs.largeBiomes
                if (changedWorld) {
                    clearTileCache()
                    _ui.update {
                        it.copy(
                            seedRaw = prefs.lastSeed,
                            seedLong = parsed,
                            isBedrock = prefs.isBedrock,
                            versionLabel = prefs.versionLabel,
                            largeBiomes = prefs.largeBiomes
                        )
                    }
                    refreshWorldSpawn()
                }
                requestVisibleTiles()
                scheduleOverlaysAndLabels()
            }
        }
        refreshWorldSpawn()
    }

    private fun clearTileCache() {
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
        watermarkOnScreenshot: Boolean? = null
    ) {
        viewModelScope.launch {
            settingsRepo.updateDisplay(
                showBiomeBorders, showBiomeLabels, showChunkGrid,
                showSlimeChunks, dimUnhighlightedBiomes, show3dWhenZoomed,
                showFpsCounter, flyRenderChunks, watermarkOnScreenshot
            )
            if (showBiomeBorders != null || showChunkGrid != null || showSlimeChunks != null || dimUnhighlightedBiomes != null) {
                clearTileCache()
            }
            requestVisibleTiles()
            scheduleOverlaysAndLabels()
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

    fun randomizeSeed(): String {
        val r = Random.nextLong()
        return r.toString()
    }

    fun loadWorld(seedRaw: String, isBedrock: Boolean, versionLabel: String, largeBiomes: Boolean) {
        val parsed = SeedUtils.parseSeed(seedRaw)
        clearTileCache()
        _ui.update {
            it.copy(
                seedRaw = seedRaw.ifBlank { "0" },
                seedLong = parsed,
                isBedrock = isBedrock,
                versionLabel = versionLabel,
                largeBiomes = largeBiomes,
                selectedPoint = null,
                findResults = emptyList(),
                slimeClusters = emptyList(),
                activeSheet = ActiveSheet.NONE
            )
        }
        viewModelScope.launch {
            settingsRepo.saveWorldConfig(seedRaw.ifBlank { "0" }, isBedrock, versionLabel, largeBiomes)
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
                findResults = emptyList()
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
        _ui.update {
            it.copy(
                yLevel = clamped,
                selectedPoint = it.selectedPoint?.copy(y = clamped)
            )
        }
        requestVisibleTiles()
        scheduleOverlaysAndLabels()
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

    fun zoomBy(factor: Float) {
        val prefs = preferences.value
        val cur = _ui.value
        if (cur.is3DMode || cur.isFlyMode) {
            val nextDist = (cur.cameraDistance3D / factor).coerceIn(10f, 110f)
            if (nextDist >= 106f && !cur.isFlyMode) {
                // Smooth auto-return from 3D back to 2D when zooming far out
                _ui.update { it.copy(is3DMode = false, blocksPerPixel = 2.6f, cameraDistance3D = 42f) }
                requestVisibleTiles()
                scheduleOverlaysAndLabels()
            } else {
                _ui.update { it.copy(cameraDistance3D = nextDist) }
            }
            return
        }

        val nextBpp = (cur.blocksPerPixel / factor).coerceIn(0.45f, 32f)
        val span = (cur.viewportWidthPx * nextBpp * 0.42f).roundToInt()
        if (prefs.show3dWhenZoomed && span < 450 && factor > 1f) {
            // Auto-enter 3D mode when zooming in closer than ~450 blocks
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
                cameraYawDeg = 35f,
                cameraPitchDeg = 34f,
                cameraDistance3D = 40f,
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

    fun setFlyMode(enabled: Boolean) {
        _ui.update {
            it.copy(
                isFlyMode = enabled,
                is3DMode = if (enabled) true else it.is3DMode,
                cameraPitchDeg = if (enabled) 12f else 34f,
                activeSheet = if (enabled) ActiveSheet.NONE else it.activeSheet
            )
        }
        if (enabled) refreshTerrain3D()
    }

    fun exit3DTo2D() {
        _ui.update {
            it.copy(
                is3DMode = false,
                isFlyMode = false,
                blocksPerPixel = 2.6f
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
        _ui.update { it.copy(centerX = it.centerX + dx, centerZ = it.centerZ + dz) }
        val td = s.terrain3D
        if (td == null || abs(s.centerX - td.centerX) > 28f || abs(s.centerZ - td.centerZ) > 28f) {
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
                pinDao.deletePinAt(s.seedLong, s.dimension.cubiomesDim, sel.x, sel.z)
                _ui.update { it.copy(selectedPoint = sel.copy(isPinned = false, pinId = null)) }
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
                _ui.update { it.copy(selectedPoint = sel.copy(isPinned = true, pinId = id)) }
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

        val bppTier = chooseTileBppTier(s.blocksPerPixel * 2.2f)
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
        val yBucket = s.yLevel / 16
        val hlArr = if (s.highlightedBiomes.isEmpty()) null else s.highlightedBiomes.toIntArray()

        val ready = mutableListOf<RenderedTile>()
        val missing = mutableListOf<TileKey>()

        for (tz in tzMin..tzMax) {
            for (tx in txMin..txMax) {
                val key = TileKey(tx, tz, bppTier, s.dimension.cubiomesDim, yBucket, flags)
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
                    if (pixels != null && pixels.size == tilePx * tilePx) {
                        val img = Bitmap.createBitmap(pixels, tilePx, tilePx, Bitmap.Config.ARGB_8888).asImageBitmap()
                        tileCache[key] = img
                        val cur = _ui.value
                        if (cur.seedLong == s.seedLong && cur.dimension.cubiomesDim == key.dim) {
                            _ui.update { st ->
                                val list = (st.visibleTiles.filterNot { it.key == key } + RenderedTile(key, img))
                                st.copy(visibleTiles = list, tileVersion = st.tileVersion + 1)
                            }
                        }
                    }
                } finally {
                    inFlightTiles.remove(key)
                }
            }
        }
    }

    private fun scheduleOverlaysAndLabels() {
        val s = _ui.value
        val prefs = preferences.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)

        val halfW = (s.viewportWidthPx / 2f) * s.blocksPerPixel
        val halfH = (s.viewportHeightPx / 2f) * s.blocksPerPixel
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
            val cols = 5
            val rows = 6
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

        // Structure markers
        structJob?.cancel()
        structJob = viewModelScope.launch(Dispatchers.Default) {
            delay(60)
            if (!s.showStructuresGlobal || s.enabledStructures.isEmpty()) {
                _ui.update { it.copy(structureMarkers = emptyList()) }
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
        }
    }

    private fun refreshTerrain3D() {
        terrainJob?.cancel()
        terrainJob = viewModelScope.launch(Dispatchers.Default) {
            val s = _ui.value
            val prefs = preferences.value
            val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
            val grid = (prefs.flyRenderChunks * 7).coerceIn(44, 68)
            val step = 1
            val cx = s.centerX.roundToInt()
            val cz = s.centerZ.roundToInt()
            val raw = CubiomesNative.getTerrainGrid(
                s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                cx, cz, grid, step
            )
            if (raw != null) {
                _ui.update {
                    it.copy(terrain3D = Terrain3DData(grid, step, cx, cz, raw))
                }
            }
        }
    }
}
