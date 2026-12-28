package app.mctoolha.crp.viewmodel

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mctoolha.crp.data.AppDatabase
import app.mctoolha.crp.data.PinEntity
import app.mctoolha.crp.data.SettingsRepository
import app.mctoolha.crp.data.UserPreferences
import app.mctoolha.crp.engine.CubiomesNative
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
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
    val blocksPerPixel: Float = 4f,
    val cameraYawDeg: Float = 0f,
    val cameraPitchDeg: Float = 38f,
    val isFlyMode: Boolean = false,
    val flySpeed: Int = 32,
    val isFullscreen: Boolean = false,
    val ySliderExpanded: Boolean = false,
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val mapBitmap: ImageBitmap? = null,
    val mapOriginX: Int = 0,
    val mapOriginZ: Int = 0,
    val mapRenderedBpp: Int = 4,
    val mapBitmapWidth: Int = 1,
    val mapBitmapHeight: Int = 1,
    val isRendering: Boolean = false,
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
    val toastMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepo = SettingsRepository(application)
    private val pinDao = AppDatabase.getInstance(application).pinDao()

    val preferences: StateFlow<UserPreferences> = settingsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    private val _ui = MutableStateFlow(MapUiState())
    val ui: StateFlow<MapUiState> = _ui.asStateFlow()

    val currentPins: StateFlow<List<PinEntity>> = combine(
        _ui
    ) { arr -> arr[0].seedLong to arr[0].dimension.cubiomesDim }
        .flatMapLatest { (seed, dim) -> pinDao.observePins(seed, dim) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var renderJob: Job? = null
    private var searchJob: Job? = null
    private var terrainJob: Job? = null
    private var viewportW = 360
    private var viewportH = 560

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
                scheduleRender()
            }
        }
        refreshWorldSpawn()
    }

    fun updateViewportSize(widthPx: Int, heightPx: Int) {
        if (widthPx > 32 && heightPx > 32 && (widthPx != viewportW || heightPx != viewportH)) {
            viewportW = widthPx
            viewportH = heightPx
            scheduleRender(immediate = true)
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
            scheduleRender(immediate = true)
        }
    }

    fun loadWorld(seedRaw: String, isBedrock: Boolean, versionLabel: String, largeBiomes: Boolean) {
        val parsed = SeedUtils.parseSeed(seedRaw)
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
        scheduleRender(immediate = true)
        if (_ui.value.isFlyMode) refreshTerrain3D()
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
        _ui.update {
            it.copy(
                dimension = dim,
                selectedPoint = null,
                findResults = emptyList()
            )
        }
        scheduleRender(immediate = true)
        if (_ui.value.isFlyMode) refreshTerrain3D()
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
        scheduleRender()
    }

    fun jumpToSurface() {
        setYLevel(_ui.value.surfaceApproxY)
    }

    fun jumpToUnderground() {
        setYLevel(-28)
    }

    fun panByPixels(dxPx: Float, dyPx: Float) {
        _ui.update { s ->
            s.copy(
                centerX = s.centerX - dxPx * s.blocksPerPixel,
                centerZ = s.centerZ - dyPx * s.blocksPerPixel
            )
        }
        scheduleRender()
    }

    fun zoomBy(factor: Float) {
        _ui.update { s ->
            val next = (s.blocksPerPixel / factor).coerceIn(0.5f, 48f)
            s.copy(blocksPerPixel = next)
        }
        scheduleRender()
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
                blocksPerPixel = 4f,
                cameraYawDeg = 0f
            )
        }
        scheduleRender(immediate = true)
        if (_ui.value.isFlyMode) refreshTerrain3D()
    }

    fun toggleFullscreen() {
        _ui.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun setFlyMode(enabled: Boolean) {
        _ui.update {
            it.copy(
                isFlyMode = enabled,
                activeSheet = if (enabled) ActiveSheet.NONE else it.activeSheet
            )
        }
        if (enabled) refreshTerrain3D()
    }

    fun adjustFlySpeed(delta: Int) {
        _ui.update { it.copy(flySpeed = (it.flySpeed + delta).coerceIn(4, 128)) }
    }

    fun moveFly(forward: Float, strafe: Float) {
        val s = _ui.value
        val rad = Math.toRadians(s.cameraYawDeg.toDouble())
        val step = s.flySpeed * 0.16f
        val dx = (sin(rad) * forward + cos(rad) * strafe).toFloat() * step
        val dz = (-cos(rad) * forward + sin(rad) * strafe).toFloat() * step
        _ui.update { it.copy(centerX = it.centerX + dx, centerZ = it.centerZ + dz) }
        refreshTerrain3D()
    }

    fun rotateFlyCamera(deltaYaw: Float, deltaPitch: Float) {
        _ui.update {
            it.copy(
                cameraYawDeg = (it.cameraYawDeg + deltaYaw) % 360f,
                cameraPitchDeg = (it.cameraPitchDeg + deltaPitch).coerceIn(15f, 80f)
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
        scheduleRender(immediate = true)
        if (_ui.value.isFlyMode) refreshTerrain3D()
    }

    fun goToWorldSpawn() {
        val s = _ui.value
        goToCoordinates(s.worldSpawnX, s.worldSpawnZ)
    }

    fun selectWorldPoint(blockX: Int, blockZ: Int, customTitle: String? = null, category: String = "point") {
        val s = _ui.value
        val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
        viewModelScope.launch(Dispatchers.Default) {
            val title = customTitle ?: run {
                if (s.isFlyMode && s.yLevel < 55) "Stone"
                else {
                    val bId = CubiomesNative.getBiomeAt(
                        s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                        blockX, s.yLevel, blockZ
                    )
                    SeedUtils.formatBiomeName(CubiomesNative.getBiomeName(ver.cubiomesMc, bId))
                }
            }
            val existingPin = currentPins.value.firstOrNull {
                kotlin.math.abs(it.x - blockX) <= 8 && kotlin.math.abs(it.z - blockZ) <= 8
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

    fun clearSelection() {
        _ui.update { it.copy(selectedPoint = null) }
    }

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

    fun renamePin(pin: PinEntity, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            pinDao.renamePin(pin.id, newName.trim())
            showToast("Nama pin diperbarui")
        }
    }

    fun toggleStructure(type: Int) {
        _ui.update { s ->
            val next = if (type in s.enabledStructures) s.enabledStructures - type else s.enabledStructures + type
            s.copy(enabledStructures = next)
        }
        scheduleRender(immediate = true)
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
        scheduleRender(immediate = true)
    }

    fun toggleShowStructuresGlobal(enabled: Boolean) {
        _ui.update { it.copy(showStructuresGlobal = enabled) }
        scheduleRender(immediate = true)
    }

    fun toggleBiomeHighlight(biomeId: Int) {
        _ui.update { s ->
            val next = if (biomeId in s.highlightedBiomes) s.highlightedBiomes - biomeId else s.highlightedBiomes + biomeId
            s.copy(highlightedBiomes = next)
        }
        scheduleRender(immediate = true)
    }

    fun clearBiomeHighlights() {
        _ui.update { it.copy(highlightedBiomes = emptySet()) }
        scheduleRender(immediate = true)
    }

    fun toggleLootContainer(key: String) {
        _ui.update { s ->
            s.copy(
                lootContainers = s.lootContainers.map {
                    if (it.key == key) it.copy(enabled = !it.enabled) else it
                }
            )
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
                val x = raw[i]
                val z = raw[i + 1]
                list.add(
                    SelectedPoint(
                        title = item?.name ?: "Structure",
                        x = x,
                        y = s.yLevel,
                        z = z,
                        category = item?.key ?: "structure"
                    )
                )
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
                    scheduleRender(immediate = true)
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
                    scheduleRender(immediate = true)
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
        scheduleRender(immediate = true)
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

    fun cancelSearch() {
        searchJob?.cancel()
        _ui.update { it.copy(isSearching = false) }
    }

    fun showToast(msg: String) {
        _ui.update { it.copy(toastMessage = msg) }
        viewModelScope.launch {
            delay(2000)
            _ui.update { if (it.toastMessage == msg) it.copy(toastMessage = null) else it }
        }
    }

    private fun scheduleRender(immediate: Boolean = false) {
        renderJob?.cancel()
        renderJob = viewModelScope.launch(Dispatchers.Default) {
            if (!immediate) delay(35)
            val s = _ui.value
            val prefs = preferences.value
            val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)

            // Downsample render canvas to ~220px wide for instant smooth interaction on any phone
            val targetW = 220
            val aspect = (viewportH.toFloat() / viewportW.coerceAtLeast(1)).coerceIn(0.6f, 2.4f)
            val targetH = (targetW * aspect).roundToInt().coerceIn(140, 460)
            val bppInt = (s.blocksPerPixel * (viewportW.toFloat() / targetW)).roundToInt().coerceAtLeast(1)

            val originX = (s.centerX - (targetW / 2f) * bppInt).roundToInt()
            val originZ = (s.centerZ - (targetH / 2f) * bppInt).roundToInt()

            val hlArr = if (s.highlightedBiomes.isEmpty()) null else s.highlightedBiomes.toIntArray()
            val pixels = CubiomesNative.renderBiomeTile(
                seed = s.seedLong,
                mcVersion = ver.cubiomesMc,
                dim = s.dimension.cubiomesDim,
                largeBiomes = s.largeBiomes,
                isBedrock = s.isBedrock,
                startBlockX = originX,
                startBlockZ = originZ,
                yLevel = s.yLevel,
                blocksPerPixel = bppInt,
                widthPx = targetW,
                heightPx = targetH,
                showBorders = prefs.showBiomeBorders,
                showSlimeChunks = prefs.showSlimeChunks,
                showChunkGrid = prefs.showChunkGrid,
                highlightBiomes = hlArr,
                dimUnhighlighted = prefs.dimUnhighlightedBiomes
            )

            val img = if (pixels != null && pixels.size == targetW * targetH) {
                Bitmap.createBitmap(pixels, targetW, targetH, Bitmap.Config.ARGB_8888).asImageBitmap()
            } else null

            // Structures inside visible bounds
            val markers = if (s.showStructuresGlobal && s.enabledStructures.isNotEmpty()) {
                val maxX = originX + targetW * bppInt
                val maxZ = originZ + targetH * bppInt
                val includeSh = -100 in s.enabledStructures
                val typesArr = s.enabledStructures.filter { it >= 0 }.toIntArray()
                val raw = CubiomesNative.findStructuresInArea(
                    s.seedLong, ver.cubiomesMc, s.dimension.cubiomesDim, s.largeBiomes,
                    originX, originZ, maxX, maxZ, typesArr, includeSh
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
                out
            } else emptyList()

            _ui.update {
                it.copy(
                    mapBitmap = img ?: it.mapBitmap,
                    mapOriginX = originX,
                    mapOriginZ = originZ,
                    mapRenderedBpp = bppInt,
                    mapBitmapWidth = targetW,
                    mapBitmapHeight = targetH,
                    structureMarkers = markers,
                    isRendering = false
                )
            }
        }
    }

    private fun refreshTerrain3D() {
        terrainJob?.cancel()
        terrainJob = viewModelScope.launch(Dispatchers.Default) {
            val s = _ui.value
            val prefs = preferences.value
            val ver = McCatalog.resolveVersion(s.isBedrock, s.versionLabel)
            val grid = (prefs.flyRenderChunks * 5).coerceIn(28, 56)
            val step = 4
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
