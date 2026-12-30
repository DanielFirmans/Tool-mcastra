package app.mctoolha.crp.gl

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.MotionEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.mctoolha.crp.data.ShaderQuality
import app.mctoolha.crp.data.TimeOfDay
import app.mctoolha.crp.data.WeatherMode
import app.mctoolha.crp.model.LootMarker
import app.mctoolha.crp.model.MapStructureMarker
import app.mctoolha.crp.model.McDimension
import app.mctoolha.crp.viewmodel.CaveVolumeData
import app.mctoolha.crp.viewmodel.Terrain3DData
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

// x, y, z, u, v, r, g, b, a, flag (0=opaque/ao, 1=swaying flora, 2=water shimmer, 3=emissive/beacon/cloud)
private const val FLOATS_PER_VERTEX = 10

private data class VoxelBlockInfo(val x: Int, val y: Int, val z: Int, val name: String)

private data class BuiltTerrainMesh(
    val opaqueBuffer: FloatBuffer,
    val opaqueCount: Int,
    val waterBuffer: FloatBuffer,
    val waterCount: Int,
    val cloudBuffer: FloatBuffer,
    val cloudCount: Int,
    val terrain: Terrain3DData,
    val farTerrain: Terrain3DData?
)

private data class BuiltCaveMesh(
    val solidBuffer: FloatBuffer,
    val solidCount: Int,
    val fluidBuffer: FloatBuffer,
    val fluidCount: Int,
    val key: String
)

private data class BuiltBeaconMesh(
    val buffer: FloatBuffer,
    val count: Int,
    val key: String
)

private class VoxelMeshBuilder(initialQuads: Int = 16384, private val maxQuads: Int = 220000) {
    private var data = FloatArray(initialQuads * 6 * FLOATS_PER_VERTEX)
    var vertexCount = 0
        private set

    private fun ensureCapacity(extraVertices: Int) {
        val needed = (vertexCount + extraVertices) * FLOATS_PER_VERTEX
        if (needed <= data.size) return
        val maxFloats = maxQuads * 6 * FLOATS_PER_VERTEX
        if (data.size >= maxFloats) return
        val nextSize = (data.size * 2).coerceAtLeast(needed).coerceAtMost(maxFloats)
        data = data.copyOf(nextSize)
    }

    fun addQuad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        tileIndex: Int,
        r: Float, g: Float, b: Float, a: Float = 1f,
        flag: Float = 0f,
        ao0: Float = 1f, ao1: Float = 1f, ao2: Float = 1f, ao3: Float = 1f
    ) {
        ensureCapacity(6)
        if ((vertexCount + 6) * FLOATS_PER_VERTEX > data.size) return
        val col = tileIndex % BlockTextureAtlas.GRID
        val row = tileIndex / BlockTextureAtlas.GRID
        val step = 1f / BlockTextureAtlas.GRID
        val pad = 0.002f
        val u0 = col * step + pad
        val v0 = row * step + pad
        val u1 = (col + 1) * step - pad
        val v1 = (row + 1) * step - pad

        push(x0, y0, z0, u0, v1, r * ao0, g * ao0, b * ao0, a, flag)
        push(x1, y1, z1, u1, v1, r * ao1, g * ao1, b * ao1, a, flag)
        push(x2, y2, z2, u1, v0, r * ao2, g * ao2, b * ao2, a, flag)

        push(x0, y0, z0, u0, v1, r * ao0, g * ao0, b * ao0, a, flag)
        push(x2, y2, z2, u1, v0, r * ao2, g * ao2, b * ao2, a, flag)
        push(x3, y3, z3, u0, v0, r * ao3, g * ao3, b * ao3, a, flag)
    }

    fun addCrossQuad(
        x: Float, y: Float, z: Float,
        height: Float,
        tileIndex: Int,
        r: Float, g: Float, b: Float,
        swayFlag: Float = 1f
    ) {
        val p = 0.12f
        val x0 = x + p; val x1 = x + 1f - p
        val z0 = z + p; val z1 = z + 1f - p
        val y1 = y + height
        addQuad(x0, y, z0, x1, y, z1, x1, y1, z1, x0, y1, z0, tileIndex, r, g, b, 1f, swayFlag)
        addQuad(x0, y, z1, x1, y, z0, x1, y1, z0, x0, y1, z1, tileIndex, r * 0.94f, g * 0.94f, b * 0.94f, 1f, swayFlag)
    }

    fun addBoxFaces(
        x: Float, y: Float, z: Float,
        sizeXZ: Float,
        topTile: Int, sideTile: Int, botTile: Int,
        tr: Float, tg: Float, tb: Float,
        sr: Float, sg: Float, sb: Float,
        drawTop: Boolean, drawBot: Boolean,
        drawNorth: Boolean, drawSouth: Boolean,
        drawWest: Boolean, drawEast: Boolean,
        flag: Float = 0f,
        ao0: Float = 1f, ao1: Float = 1f, ao2: Float = 1f, ao3: Float = 1f,
        heightY: Float = 1f
    ) {
        val x1 = x + sizeXZ
        val y1 = y + heightY
        val z1 = z + sizeXZ
        if (drawTop) addQuad(x, y1, z1, x1, y1, z1, x1, y1, z, x, y1, z, topTile, tr, tg, tb, 1f, flag, ao0, ao1, ao2, ao3)
        if (drawBot) addQuad(x, y, z, x1, y, z, x1, y, z1, x, y, z1, botTile, sr * 0.50f, sg * 0.50f, sb * 0.50f, 1f, flag)
        if (drawSouth) addQuad(x, y, z1, x1, y, z1, x1, y1, z1, x, y1, z1, sideTile, sr * 0.80f, sg * 0.80f, sb * 0.80f, 1f, flag)
        if (drawNorth) addQuad(x1, y, z, x, y, z, x, y1, z, x1, y1, z, sideTile, sr * 0.72f, sg * 0.72f, sb * 0.72f, 1f, flag)
        if (drawEast) addQuad(x1, y, z1, x1, y, z, x1, y1, z, x1, y1, z1, sideTile, sr * 0.86f, sg * 0.86f, sb * 0.86f, 1f, flag)
        if (drawWest) addQuad(x, y, z, x, y, z1, x, y1, z1, x, y1, z, sideTile, sr * 0.66f, sg * 0.66f, sb * 0.66f, 1f, flag)
    }

    private fun push(x: Float, y: Float, z: Float, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float, flag: Float) {
        val i = vertexCount * FLOATS_PER_VERTEX
        data[i] = x
        data[i + 1] = y
        data[i + 2] = z
        data[i + 3] = u
        data[i + 4] = v
        data[i + 5] = r
        data[i + 6] = g
        data[i + 7] = b
        data[i + 8] = a
        data[i + 9] = flag
        vertexCount++
    }

    fun toFloatBuffer(): FloatBuffer {
        val floatCount = vertexCount * FLOATS_PER_VERTEX
        val buf = ByteBuffer.allocateDirect((floatCount * 4).coerceAtLeast(4))
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        if (floatCount > 0) buf.put(data, 0, floatCount)
        buf.position(0)
        return buf
    }
}

private fun isOceanBiome(b: Int): Boolean =
    b == 0 || b == 24 || b == 44 || b == 45 || b == 46 || b == 47 || b == 48 || b == 49 || b == 50

private fun isWaterBiome(b: Int): Boolean = isOceanBiome(b) || b == 7 || b == 10 || b == 11

private fun isDesertBiome(b: Int): Boolean = b == 2 || b == 37 || b == 38 || b == 39 || b == 165 || b == 166 || b == 167

private fun isSnowBiome(b: Int): Boolean =
    b == 12 || b == 13 || b == 26 || b == 30 || b == 140 || b == 178 || b == 179 || b == 180 || b == 181

private fun grassTint(b: Int): FloatArray = when (b) {
    5, 30, 32, 160, 161 -> floatArrayOf(0.76f, 0.90f, 0.82f)      // Taiga / cold pine
    29 -> floatArrayOf(0.64f, 0.78f, 0.56f)                       // Dark Forest
    35, 36, 163, 164 -> floatArrayOf(1.16f, 1.06f, 0.64f)         // Savanna
    21, 22, 23, 149, 168, 169 -> floatArrayOf(0.84f, 1.14f, 0.58f) // Jungle
    6, 134, 184 -> floatArrayOf(0.78f, 0.80f, 0.56f)              // Swamp / Mangrove
    27, 28, 155, 156 -> floatArrayOf(0.95f, 1.05f, 0.80f)         // Birch
    177 -> floatArrayOf(0.88f, 1.08f, 0.74f)                      // Meadow
    185 -> floatArrayOf(1.06f, 1.08f, 0.78f)                      // Cherry Grove grass
    186 -> floatArrayOf(0.76f, 0.79f, 0.74f)                      // Pale Garden
    14, 15 -> floatArrayOf(0.84f, 0.62f, 0.88f)                   // Mushroom Fields
    else -> floatArrayOf(1.0f, 1.0f, 1.0f)
}

private fun beaconColor(key: String): FloatArray = when (key) {
    "village" -> floatArrayOf(0.98f, 0.82f, 0.34f)
    "stronghold" -> floatArrayOf(0.22f, 0.90f, 0.68f)
    "ancient" -> floatArrayOf(0.18f, 0.84f, 0.92f)
    "trial" -> floatArrayOf(0.92f, 0.54f, 0.28f)
    "monument", "ocean_ruin" -> floatArrayOf(0.32f, 0.92f, 0.84f)
    "outpost", "mansion" -> floatArrayOf(0.96f, 0.42f, 0.42f)
    "portal" -> floatArrayOf(0.76f, 0.42f, 0.98f)
    "fortress" -> floatArrayOf(1.0f, 0.45f, 0.18f)
    "bastion" -> floatArrayOf(0.96f, 0.76f, 0.22f)
    "end_city", "end_gateway" -> floatArrayOf(0.84f, 0.52f, 0.96f)
    "chest", "cartchest", "barrel", "arch", "pot", "dispenser" -> floatArrayOf(1.0f, 0.86f, 0.28f)
    else -> floatArrayOf(0.88f, 0.94f, 1.0f)
}

private fun blockHash(x: Int, z: Int, seed: Int): Int {
    var n = x * 374761393 + z * 668265263 + seed * 1442695041
    n = (n xor (n shr 13)) * 1274126177
    return abs(n xor (n shr 16))
}

class VoxelGLRenderer(
    private val context: Context,
    private val onBlockTapped: (Int, Int, Int, String) -> Unit,
    private val onLoadingChanged: (Boolean) -> Unit
) : GLSurfaceView.Renderer {

    private val meshExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var isShutDown = false

    private fun postLoading(loading: Boolean) {
        mainHandler.post { if (!isShutDown) onLoadingChanged(loading) }
    }

    private fun runMeshTask(block: () -> Unit) {
        if (isShutDown || meshExecutor.isShutdown) return
        try {
            meshExecutor.execute {
                if (!isShutDown) block()
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }
    private val highlightLines = FloatArray(24 * 3)
    private val highlightBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(highlightLines.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val skyQuad: FloatBuffer = ByteBuffer
        .allocateDirect(12 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f))
            position(0)
        }
    private val rainLines = FloatArray(160 * 6)
    private val rainBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(rainLines.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var program = 0
    private var skyProgram = 0
    private var lineProgram = 0
    private var textureId = 0
    private var loadedAtlasVersion = -1
    private var startTimeMs = System.currentTimeMillis()

    private var uMvpLoc = 0
    private var uFogColorLoc = 0
    private var uFogStartLoc = 0
    private var uFogEndLoc = 0
    private var uCutYLoc = 0
    private var uTexLoc = 0
    private var uTimeLoc = 0
    private var uLightMultLoc = 0
    private var uSunTintLoc = 0
    private var uSkyTopLoc = 0
    private var uSkyBotLoc = 0
    private var uLineMvpLoc = 0
    private var uLineColorLoc = 0

    @Volatile private var activeTerrainMesh: BuiltTerrainMesh? = null
    @Volatile private var activeCaveMesh: BuiltCaveMesh? = null
    @Volatile private var activeBeaconMesh: BuiltBeaconMesh? = null
    @Volatile private var lastTerrainKey: String = ""
    @Volatile private var lastCaveKey: String = ""
    @Volatile private var lastBeaconKey: String = ""

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    @Volatile private var camWorldX = 0f
    @Volatile private var camWorldZ = 0f
    @Volatile private var camYawDeg = 35f
    @Volatile private var camPitchDeg = 34f
    @Volatile private var camDistance = 42f
    @Volatile private var cutYLevel = 320f
    @Volatile private var surfaceApproxY = 68f
    @Volatile private var flyMode = false
    @Volatile private var flyEyeY = 92f
    @Volatile private var dimension = McDimension.OVERWORLD
    @Volatile private var shaderQuality = ShaderQuality.HIGH
    @Volatile private var timeOfDay = TimeOfDay.NOON
    @Volatile private var weather = WeatherMode.CLEAR
    @Volatile private var showClouds = true
    @Volatile private var selectedBlock: VoxelBlockInfo? = null

    private var surfaceW = 1
    private var surfaceH = 1

    fun shutdown() {
        isShutDown = true
        meshExecutor.shutdownNow()
    }

    fun updateState(
        terrain: Terrain3DData?,
        farTerrain: Terrain3DData?,
        caveVolume: CaveVolumeData?,
        markers: List<MapStructureMarker>,
        lootMarkers: List<LootMarker>,
        showLoot: Boolean,
        dim: McDimension,
        worldX: Float,
        worldZ: Float,
        yCut: Int,
        surfaceY: Int,
        flyCameraY: Float,
        yawDeg: Float,
        pitchDeg: Float,
        distance: Float,
        isFly: Boolean,
        quality: ShaderQuality,
        tod: TimeOfDay,
        weatherMode: WeatherMode,
        clouds: Boolean,
        selectedX: Int?,
        selectedY: Int?,
        selectedZ: Int?,
        selectedTitle: String?
    ) {
        dimension = dim
        camWorldX = worldX
        camWorldZ = worldZ
        cutYLevel = yCut.toFloat()
        surfaceApproxY = surfaceY.toFloat()
        camYawDeg = yawDeg
        camPitchDeg = pitchDeg
        camDistance = distance.coerceIn(10f, 140f)
        flyMode = isFly
        flyEyeY = flyCameraY
        shaderQuality = quality
        timeOfDay = tod
        weather = weatherMode
        showClouds = clouds

        selectedBlock = if (selectedX != null && selectedY != null && selectedZ != null && selectedTitle != null) {
            VoxelBlockInfo(selectedX, selectedY, selectedZ, selectedTitle)
        } else null

        if (terrain == null) {
            if (activeTerrainMesh != null || lastTerrainKey.isNotEmpty()) {
                activeTerrainMesh = null
                lastTerrainKey = ""
            }
            postLoading(true)
            return
        }

        // 1. Terrain mesh key excludes markers/loot & yCut so panning/UI filters never stall terrain
        val farKey = farTerrain?.let { "${it.centerX}_${it.centerZ}_${it.gridSize}_${it.dim}" } ?: "none"
        val qKey = if (quality == ShaderQuality.LOW) "L" else "H"
        val tKey = "${terrain.seed}_${terrain.mcVersion}_${terrain.largeBiomes}_${terrain.centerX}_${terrain.centerZ}_${terrain.gridSize}_${farKey}_${dim.cubiomesDim}_${BlockTextureAtlas.atlasVersion}_$qKey"
        if (tKey != lastTerrainKey) {
            lastTerrainKey = tKey
            if (activeTerrainMesh == null) postLoading(true)
            runMeshTask {
                val built = buildTerrainMeshOffThread(terrain, farTerrain, dim, quality)
                if (tKey == lastTerrainKey) {
                    activeTerrainMesh = built
                    postLoading(false)
                }
            }
        } else {
            postLoading(activeTerrainMesh == null)
        }

        // 2. Separate 3D cave volume mesh (only built when underground view is requested)
        if (caveVolume == null || dim != McDimension.OVERWORLD) {
            activeCaveMesh = null
            lastCaveKey = ""
        } else {
            val cKey = "${caveVolume.seed}_${caveVolume.mcVersion}_${caveVolume.largeBiomes}_${caveVolume.centerX}_${caveVolume.centerZ}_${caveVolume.gridXZ}_${caveVolume.yMin}_${caveVolume.yMax}"
            if (cKey != lastCaveKey) {
                lastCaveKey = cKey
                runMeshTask {
                    val built = buildCaveMeshOffThread(caveVolume, cKey)
                    if (cKey == lastCaveKey) activeCaveMesh = built
                }
            }
        }

        // 3. Separate lightweight beacon buffer (structures + optional real loot markers)
        val bKey = "${terrain.centerX}_${terrain.centerZ}_${markers.hashCode()}_${if (showLoot) lootMarkers.hashCode() else 0}"
        if (bKey != lastBeaconKey) {
            lastBeaconKey = bKey
            val mSnap = markers.toList()
            val lSnap = if (showLoot) lootMarkers.toList() else emptyList()
            runMeshTask {
                val built = buildBeaconMesh(terrain, farTerrain, mSnap, lSnap, bKey)
                if (bKey == lastBeaconKey) activeBeaconMesh = built
            }
        }
    }

    private fun sampleHeightAt(terrain: Terrain3DData, farTerrain: Terrain3DData?, wx: Int, wz: Int): Int {
        val n = terrain.gridSize
        val half = n / 2
        val gx = wx - terrain.centerX + half
        val gz = wz - terrain.centerZ + half
        if (gx in 0 until n && gz in 0 until n) {
            return terrain.packedHeightAndColor[(gz * n + gx) * 2]
        }
        if (farTerrain != null) {
            val fn = farTerrain.gridSize
            val fHalf = fn / 2
            val fx = (wx - farTerrain.centerX) / farTerrain.blockStep + fHalf
            val fz = (wz - farTerrain.centerZ) / farTerrain.blockStep + fHalf
            if (fx in 0 until fn && fz in 0 until fn) {
                return farTerrain.packedHeightAndColor[(fz * fn + fx) * 2]
            }
        }
        return 64
    }

    private fun pickSurfaceMaterial(
        dim: McDimension,
        wx: Int, wz: Int, h: Int, b: Int,
        seaLevel: Int, nearWater: Boolean, isSteep: Boolean
    ): IntArray {
        val rng = blockHash(wx, wz, 137) % 100
        return when (dim) {
            McDimension.NETHER -> when (b) {
                171 -> intArrayOf(BlockTextureAtlas.T_CRIMSON, BlockTextureAtlas.T_NETHERRACK)
                172 -> intArrayOf(BlockTextureAtlas.T_WARPED, BlockTextureAtlas.T_NETHERRACK)
                170 -> intArrayOf(BlockTextureAtlas.T_SOUL_SAND, BlockTextureAtlas.T_SOUL_SAND)
                173 -> intArrayOf(if (rng < 25) BlockTextureAtlas.T_MAGMA else BlockTextureAtlas.T_BASALT, BlockTextureAtlas.T_BASALT)
                else -> intArrayOf(if (h <= 33 && rng < 30) BlockTextureAtlas.T_MAGMA else BlockTextureAtlas.T_NETHERRACK, BlockTextureAtlas.T_NETHERRACK)
            }
            McDimension.THE_END -> intArrayOf(BlockTextureAtlas.T_END_STONE, BlockTextureAtlas.T_END_STONE)
            McDimension.OVERWORLD -> {
                val isWater = isWaterBiome(b)
                val isSnow = isSnowBiome(b)
                val isDesert = isDesertBiome(b)
                val isShoreline = !isSnow && h in (seaLevel - 1)..(seaLevel + 2) && nearWater
                when {
                    isSnow || (h >= 118 && rng < 85) -> intArrayOf(
                        if (isSteep && rng < 45) BlockTextureAtlas.T_STONE else BlockTextureAtlas.T_SNOW,
                        BlockTextureAtlas.T_DIRT
                    )
                    b == 37 || b == 38 || b == 39 || b == 165 || b == 166 || b == 167 -> {
                        val band = (h + (blockHash(wx / 6, wz / 6, 9) % 2)) % 6
                        val t = when (band) {
                            0 -> BlockTextureAtlas.T_TERRACOTTA_WHITE
                            1, 2 -> BlockTextureAtlas.T_TERRACOTTA_ORANGE
                            else -> if (h <= 66) BlockTextureAtlas.T_RED_SAND else BlockTextureAtlas.T_TERRACOTTA
                        }
                        intArrayOf(t, t)
                    }
                    b == 2 -> intArrayOf(
                        if (isSteep) BlockTextureAtlas.T_SANDSTONE else BlockTextureAtlas.T_SAND,
                        BlockTextureAtlas.T_SANDSTONE
                    )
                    b == 14 || b == 15 -> intArrayOf(BlockTextureAtlas.T_MYCELIUM_TOP, BlockTextureAtlas.T_DIRT)
                    b == 184 -> intArrayOf(if (rng < 62) BlockTextureAtlas.T_MUD else BlockTextureAtlas.T_GRASS_TOP, BlockTextureAtlas.T_MUD)
                    isWater && h < seaLevel -> {
                        val t = when {
                            h < 47 && rng < 40 -> BlockTextureAtlas.T_GRAVEL
                            rng < 22 -> BlockTextureAtlas.T_CLAY
                            rng < 55 -> BlockTextureAtlas.T_GRAVEL
                            else -> BlockTextureAtlas.T_SAND
                        }
                        intArrayOf(t, BlockTextureAtlas.T_GRAVEL)
                    }
                    isShoreline -> intArrayOf(if (rng < 16) BlockTextureAtlas.T_GRAVEL else BlockTextureAtlas.T_SAND, BlockTextureAtlas.T_SAND)
                    b == 5 || b == 32 || b == 160 || b == 161 -> {
                        // Taiga mix matching wkd.gg: podzol, coarse dirt, gravel, grass patches
                        val t = when {
                            isSteep && rng < 50 -> BlockTextureAtlas.T_STONE
                            rng < 34 -> BlockTextureAtlas.T_PODZOL_TOP
                            rng < 50 -> BlockTextureAtlas.T_COARSE_DIRT
                            rng < 59 -> BlockTextureAtlas.T_GRAVEL
                            else -> BlockTextureAtlas.T_GRASS_TOP
                        }
                        val side = when (t) {
                            BlockTextureAtlas.T_PODZOL_TOP -> BlockTextureAtlas.T_PODZOL_SIDE
                            BlockTextureAtlas.T_GRASS_TOP -> BlockTextureAtlas.T_GRASS_SIDE
                            else -> t
                        }
                        intArrayOf(t, side)
                    }
                    isSteep || h >= 106 -> intArrayOf(
                        if (rng < 28) BlockTextureAtlas.T_GRAVEL else BlockTextureAtlas.T_STONE,
                        BlockTextureAtlas.T_STONE
                    )
                    else -> intArrayOf(BlockTextureAtlas.T_GRASS_TOP, BlockTextureAtlas.T_GRASS_SIDE)
                }
            }
        }
    }

    private fun vertexAO(h: Int, side1: Int, side2: Int, corner: Int): Float {
        val o1 = if (side1 > h) 1 else 0
        val o2 = if (side2 > h) 1 else 0
        val oc = if (corner > h) 1 else 0
        val occ = if (o1 == 1 && o2 == 1) 3 else (o1 + o2 + oc)
        return when (occ) {
            0 -> 1.0f
            1 -> 0.85f
            2 -> 0.72f
            else -> 0.60f
        }
    }

    private fun addTree(opaque: VoxelMeshBuilder, wx: Int, h: Int, wz: Int, b: Int) {
        val th = blockHash(wx, wz, 713)
        val isCherry = b == 185
        val isSpruce = (b == 5 || b == 30 || b == 32 || b == 160 || b == 161)
        val isGiantSpruce = (b == 32 || b == 160 || b == 161) && (th % 3 == 0)
        val isBirch = (b == 27 || b == 28 || b == 155 || b == 156)
        val isDarkOak = b == 29
        val isAcacia = b == 35 || b == 36 || b == 163 || b == 164
        val isJungle = b == 21 || b == 22 || b == 23 || b == 168 || b == 169
        val isMangrove = b == 184
        val isPale = b == 186

        val logT = when {
            isCherry -> BlockTextureAtlas.T_CHERRY_LOG
            isSpruce -> BlockTextureAtlas.T_SPRUCE_LOG
            isBirch -> BlockTextureAtlas.T_BIRCH_LOG
            isDarkOak -> BlockTextureAtlas.T_DARK_OAK_LOG
            isAcacia -> BlockTextureAtlas.T_ACACIA_LOG
            isJungle -> BlockTextureAtlas.T_JUNGLE_LOG
            isMangrove -> BlockTextureAtlas.T_MANGROVE_LOG
            isPale -> BlockTextureAtlas.T_PALE_OAK_LOG
            else -> BlockTextureAtlas.T_OAK_LOG
        }
        val leafT = when {
            isCherry -> BlockTextureAtlas.T_CHERRY_LEAVES
            isSpruce -> BlockTextureAtlas.T_SPRUCE_LEAVES
            isBirch -> BlockTextureAtlas.T_BIRCH_LEAVES
            isDarkOak -> BlockTextureAtlas.T_DARK_OAK_LEAVES
            isAcacia -> BlockTextureAtlas.T_ACACIA_LEAVES
            isJungle -> BlockTextureAtlas.T_JUNGLE_LEAVES
            isMangrove -> BlockTextureAtlas.T_MANGROVE_LEAVES
            isPale -> BlockTextureAtlas.T_PALE_OAK_LEAVES
            else -> BlockTextureAtlas.T_OAK_LEAVES
        }

        fun leaf(x: Int, y: Int, z: Int) {
            opaque.addBoxFaces(x.toFloat(), y.toFloat(), z.toFloat(), 1f, leafT, leafT, leafT, 1f, 1f, 1f, 1f, 1f, 1f, true, true, true, true, true, true)
        }
        fun log(x: Int, y: Int, z: Int) {
            opaque.addBoxFaces(x.toFloat(), y.toFloat(), z.toFloat(), 1f, logT, logT, logT, 1f, 1f, 1f, 1f, 1f, 1f, false, false, true, true, true, true)
        }

        when {
            isGiantSpruce -> {
                val trunkH = 9 + (th % 3)
                for (ty in 1..trunkH) {
                    log(wx, h + ty, wz); log(wx + 1, h + ty, wz); log(wx, h + ty, wz + 1); log(wx + 1, h + ty, wz + 1)
                }
                for (ly in (trunkH - 4)..(trunkH + 2)) {
                    val r = when { ly <= trunkH - 2 -> 2; ly <= trunkH -> 1; else -> 0 }
                    for (dz in -r..r + 1) for (dx in -r..r + 1) {
                        if (r >= 2 && (abs(dx) == 2 || dx == 3) && (abs(dz) == 2 || dz == 3)) continue
                        leaf(wx + dx, h + ly, wz + dz)
                    }
                }
            }
            isSpruce -> {
                val trunkH = 6 + (th % 3)
                for (ty in 1..trunkH) log(wx, h + ty, wz)
                // Tiered conifer pyramid like wkd.gg Taiga
                for (dz in -2..2) for (dx in -2..2) {
                    if (abs(dx) == 2 && abs(dz) == 2) continue
                    leaf(wx + dx, h + trunkH - 3, wz + dz)
                }
                for (dz in -1..1) for (dx in -1..1) leaf(wx + dx, h + trunkH - 2, wz + dz)
                for (dz in -2..2) for (dx in -2..2) {
                    if (abs(dx) + abs(dz) > 2) continue
                    leaf(wx + dx, h + trunkH - 1, wz + dz)
                }
                for (dz in -1..1) for (dx in -1..1) {
                    if (abs(dx) == 1 && abs(dz) == 1) continue
                    leaf(wx + dx, h + trunkH, wz + dz)
                }
                leaf(wx, h + trunkH + 1, wz)
                leaf(wx, h + trunkH + 2, wz)
            }
            isDarkOak || isPale -> {
                val trunkH = 5 + (th % 2)
                for (ty in 1..trunkH) { log(wx, h + ty, wz); log(wx + 1, h + ty, wz); log(wx, h + ty, wz + 1); log(wx + 1, h + ty, wz + 1) }
                for (ly in trunkH..trunkH + 1) {
                    val r = if (ly == trunkH) 2 else 1
                    for (dz in -r..r + 1) for (dx in -r..r + 1) leaf(wx + dx, h + ly, wz + dz)
                }
            }
            isAcacia -> {
                val trunkH = 4 + (th % 2)
                for (ty in 1..trunkH) log(wx + (if (ty > 2) 1 else 0), h + ty, wz)
                val ox = wx + 1
                for (dz in -2..2) for (dx in -2..2) {
                    if (abs(dx) + abs(dz) <= 3) leaf(ox + dx, h + trunkH, wz + dz)
                }
                for (dz in -1..1) for (dx in -1..1) leaf(ox + dx, h + trunkH + 1, wz + dz)
            }
            isJungle -> {
                val trunkH = 7 + (th % 3)
                for (ty in 1..trunkH) log(wx, h + ty, wz)
                for (dz in -2..2) for (dx in -2..2) {
                    if (abs(dx) == 2 && abs(dz) == 2) continue
                    leaf(wx + dx, h + trunkH, wz + dz)
                }
                for (dz in -1..1) for (dx in -1..1) leaf(wx + dx, h + trunkH + 1, wz + dz)
            }
            isCherry -> {
                val trunkH = 4 + (th % 2)
                for (ty in 1..trunkH) log(wx, h + ty, wz)
                for (dz in -2..2) for (dx in -2..2) {
                    if (abs(dx) == 2 && abs(dz) == 2) continue
                    leaf(wx + dx, h + trunkH, wz + dz)
                    if (abs(dx) <= 1 && abs(dz) <= 1) leaf(wx + dx, h + trunkH + 1, wz + dz)
                }
                leaf(wx + 2, h + trunkH - 1, wz)
                leaf(wx - 2, h + trunkH - 1, wz)
            }
            else -> {
                val trunkH = if (isBirch) (5 + (th % 2)) else (4 + (th % 2))
                for (ty in 1..trunkH) log(wx, h + ty, wz)
                for (dz in -2..2) for (dx in -2..2) {
                    if (abs(dx) == 2 && abs(dz) == 2) continue
                    leaf(wx + dx, h + trunkH - 1, wz + dz)
                }
                for (dz in -1..1) for (dx in -1..1) {
                    if (abs(dx) == 1 && abs(dz) == 1 && th % 2 == 0) continue
                    leaf(wx + dx, h + trunkH, wz + dz)
                }
                for (dz in -1..1) for (dx in -1..1) {
                    if (abs(dx) + abs(dz) <= 1) leaf(wx + dx, h + trunkH + 1, wz + dz)
                }
            }
        }
    }

    private fun emitTerrainRing(
        data: Terrain3DData,
        dim: McDimension,
        opaque: VoxelMeshBuilder,
        water: VoxelMeshBuilder,
        skipMinX: Int? = null,
        skipMaxX: Int? = null,
        skipMinZ: Int? = null,
        skipMaxZ: Int? = null,
        withDetail: Boolean,
        useAO: Boolean
    ) {
        val n = data.gridSize
        val half = n / 2
        val step = data.blockStep
        val stepF = step.toFloat()
        val packed = data.packedHeightAndColor
        val seaLevel = 62
        val lavaLevel = 31

        val heights = IntArray(n * n)
        val biomes = IntArray(n * n)
        for (i in 0 until n * n) {
            heights[i] = packed[i * 2]
            biomes[i] = packed[i * 2 + 1]
        }

        for (gz in 0 until n) {
            val wz = data.centerZ + (gz - half) * step
            for (gx in 0 until n) {
                val wx = data.centerX + (gx - half) * step
                if (skipMinX != null && skipMaxX != null && skipMinZ != null && skipMaxZ != null) {
                    val cx = wx + step * 0.5f
                    val cz = wz + step * 0.5f
                    if (cx > skipMinX && cx < skipMaxX && cz > skipMinZ && cz < skipMaxZ) continue
                }

                val idx = gz * n + gx
                val h = heights[idx]
                val b = biomes[idx]
                if (dim == McDimension.THE_END && h <= -63) continue

                val hN = if (gz > 0) heights[(gz - 1) * n + gx] else h
                val hS = if (gz < n - 1) heights[(gz + 1) * n + gx] else h
                val hW = if (gx > 0) heights[gz * n + (gx - 1)] else h
                val hE = if (gx < n - 1) heights[gz * n + (gx + 1)] else h
                val hNW = if (gz > 0 && gx > 0) heights[(gz - 1) * n + (gx - 1)] else h
                val hNE = if (gz > 0 && gx < n - 1) heights[(gz - 1) * n + (gx + 1)] else h
                val hSW = if (gz < n - 1 && gx > 0) heights[(gz + 1) * n + (gx - 1)] else h
                val hSE = if (gz < n - 1 && gx < n - 1) heights[(gz + 1) * n + (gx + 1)] else h

                val isWater = dim == McDimension.OVERWORLD && isWaterBiome(b)
                val isEdge = gz == 0 || gz == n - 1 || gx == 0 || gx == n - 1
                val nearWater = dim == McDimension.OVERWORLD &&
                    (hN < seaLevel || hS < seaLevel || hW < seaLevel || hE < seaLevel)
                val maxDiff = maxOf(abs(h - hN), abs(h - hS), abs(h - hW), abs(h - hE))
                val isSteep = maxDiff >= 3

                val mat = pickSurfaceMaterial(dim, wx, wz, h, b, seaLevel, nearWater, isSteep)
                val topTile = mat[0]
                val sideTile = mat[1]
                val botTile = if (dim == McDimension.NETHER) BlockTextureAtlas.T_NETHERRACK else BlockTextureAtlas.T_STONE

                var tr = 1f; var tg = 1f; var tb = 1f
                if (dim == McDimension.OVERWORLD && topTile == BlockTextureAtlas.T_GRASS_TOP && !BlockTextureAtlas.isCustomTile(topTile)) {
                    val gt = grassTint(b)
                    tr = gt[0]; tg = gt[1]; tb = gt[2]
                }
                val elevShade = if (dim == McDimension.OVERWORLD) ((h - 62) * 0.0022f).coerceIn(-0.10f, 0.12f) else 0f
                val ao0 = if (useAO) vertexAO(h, hW, hS, hSW) else 1f
                val ao1 = if (useAO) vertexAO(h, hE, hS, hSE) else 1f
                val ao2 = if (useAO) vertexAO(h, hE, hN, hNE) else 1f
                val ao3 = if (useAO) vertexAO(h, hW, hN, hNW) else 1f

                opaque.addBoxFaces(
                    wx.toFloat(), h.toFloat(), wz.toFloat(), stepF,
                    topTile, sideTile, botTile,
                    (tr + elevShade).coerceIn(0.45f, 1.25f),
                    (tg + elevShade).coerceIn(0.45f, 1.25f),
                    (tb + elevShade).coerceIn(0.45f, 1.25f),
                    1f, 1f, 1f,
                    drawTop = true, drawBot = false,
                    drawNorth = h > hN || (isEdge && gz == 0),
                    drawSouth = h > hS || (isEdge && gz == n - 1),
                    drawWest = h > hW || (isEdge && gx == 0),
                    drawEast = h > hE || (isEdge && gx == n - 1),
                    ao0 = ao0, ao1 = ao1, ao2 = ao2, ao3 = ao3
                )

                // Cliff skirts (dirt then stone then deepslate below Y=0)
                val minNeighbor = minOf(hN, hS, hW, hE)
                val maxSkirt = if (step == 1) 28 else 22
                val skirtDepth = (h - minNeighbor).coerceAtMost(maxSkirt)
                for (d in 1 until skirtDepth) {
                    val yy = h - d
                    val cliffTile = when {
                        dim == McDimension.NETHER -> BlockTextureAtlas.T_NETHERRACK
                        dim == McDimension.THE_END -> BlockTextureAtlas.T_END_STONE
                        yy <= 0 -> BlockTextureAtlas.T_DEEPSLATE
                        d <= 2 -> BlockTextureAtlas.T_DIRT
                        else -> BlockTextureAtlas.T_STONE
                    }
                    opaque.addBoxFaces(
                        wx.toFloat(), yy.toFloat(), wz.toFloat(), stepF,
                        cliffTile, cliffTile, cliffTile,
                        1f, 1f, 1f, 1f, 1f, 1f,
                        drawTop = false, drawBot = false,
                        drawNorth = yy > hN, drawSouth = yy > hS, drawWest = yy > hW, drawEast = yy > hE
                    )
                }

                // Translucent depth-tinted water (or glowing Nether lava sea!)
                if (dim == McDimension.OVERWORLD && h < seaLevel) {
                    val depth = (seaLevel - h).coerceIn(1, 24)
                    val dt = (depth / 18f).coerceIn(0f, 1f)
                    val customW = BlockTextureAtlas.isCustomTile(BlockTextureAtlas.T_WATER)
                    val wr = if (customW) 0.92f else 0.22f + (0.07f - 0.22f) * dt
                    val wg = if (customW) 0.95f else 0.70f + (0.28f - 0.70f) * dt
                    val wb = if (customW) 1.0f else 0.88f + (0.62f - 0.88f) * dt
                    val wa = 0.56f + (0.82f - 0.56f) * dt
                    val waterY = if (withDetail) seaLevel + 0.85f else seaLevel + 0.81f
                    water.addQuad(
                        wx.toFloat(), waterY, wz + stepF,
                        wx + stepF, waterY, wz + stepF,
                        wx + stepF, waterY, wz.toFloat(),
                        wx.toFloat(), waterY, wz.toFloat(),
                        BlockTextureAtlas.T_WATER, wr, wg, wb, wa, flag = 2f
                    )
                } else if (dim == McDimension.NETHER && h < lavaLevel) {
                    water.addQuad(
                        wx.toFloat(), lavaLevel + 0.8f, wz + stepF,
                        wx + stepF, lavaLevel + 0.8f, wz + stepF,
                        wx + stepF, lavaLevel + 0.8f, wz.toFloat(),
                        wx.toFloat(), lavaLevel + 0.8f, wz.toFloat(),
                        BlockTextureAtlas.T_LAVA, 1f, 0.95f, 0.90f, 1f, flag = 3f
                    )
                }

                // Detail pass: multi-species trees + ferns/grass/flowers/kelp/seagrass/cactus/pumpkins!
                if (withDetail && dim == McDimension.OVERWORLD && gx in 2 until (n - 2) && gz in 2 until (n - 2)) {
                    val fh = blockHash(wx, wz, 313)
                    if (h < seaLevel - 1) {
                        // Underwater kelp & seagrass like wkd.gg Image 5
                        val depth = seaLevel - h
                        if (depth >= 4 && fh % 13 == 0) {
                            val kelpH = (depth - 2).coerceIn(2, 9)
                            for (ky in 1..kelpH) {
                                opaque.addCrossQuad(wx.toFloat(), (h + ky).toFloat(), wz.toFloat(), 1f, BlockTextureAtlas.T_KELP, 0.86f, 1.0f, 0.78f, 1f)
                            }
                        } else if (fh % 5 == 0) {
                            opaque.addCrossQuad(wx.toFloat(), (h + 1).toFloat(), wz.toFloat(), 0.85f, BlockTextureAtlas.T_SEAGRASS, 0.78f, 0.98f, 0.78f, 1f)
                        }
                    } else if (!isWater && !isSnowBiome(b) && h >= seaLevel) {
                        val isDesert = b == 2
                        val isDenseForest = b == 4 || b == 5 || b == 27 || b == 29 || b == 30 || b == 32 ||
                            b == 132 || b == 21 || b == 168 || b == 155 || b == 185 || b == 186 || b == 184
                        val isSavanna = b == 35 || b == 36 || b == 163 || b == 164
                        val treeMod = when {
                            isDenseForest -> 34
                            isSavanna -> 95
                            isDesert -> 140
                            else -> 130
                        }
                        if (fh % treeMod == 0) {
                            if (isDesert) {
                                val ch = 2 + (fh % 2)
                                for (cy in 1..ch) {
                                    opaque.addBoxFaces(wx.toFloat(), (h + cy).toFloat(), wz.toFloat(), 1f, BlockTextureAtlas.T_CACTUS, BlockTextureAtlas.T_CACTUS, BlockTextureAtlas.T_CACTUS, 1f, 1f, 1f, 1f, 1f, 1f, cy == ch, false, true, true, true, true)
                                }
                            } else if (!nearWater) {
                                addTree(opaque, wx, h, wz, b)
                            }
                        } else if (nearWater && fh % 14 == 0 && !isDesert) {
                            opaque.addCrossQuad(wx.toFloat(), (h + 1).toFloat(), wz.toFloat(), 1.9f, BlockTextureAtlas.T_SUGAR_CANE, 1f, 1f, 1f, 1f)
                        } else if (b == 5 && fh % 61 == 0) {
                            opaque.addBoxFaces(wx.toFloat(), (h + 1).toFloat(), wz.toFloat(), 1f, BlockTextureAtlas.T_PUMPKIN, BlockTextureAtlas.T_PUMPKIN, BlockTextureAtlas.T_PUMPKIN, 1f, 1f, 1f, 1f, 1f, 1f, true, false, true, true, true, true)
                        } else if (!isDesert && b !in 37..39) {
                            val floraRoll = blockHash(wx, wz, 557) % 100
                            val gt = if (!BlockTextureAtlas.isCustomTile(BlockTextureAtlas.T_SHORT_GRASS)) grassTint(b) else floatArrayOf(1f, 1f, 1f)
                            when {
                                (b == 5 || b == 32 || b == 160 || b == 161) && floraRoll < 22 ->
                                    opaque.addCrossQuad(wx.toFloat(), (h + 1).toFloat(), wz.toFloat(), 0.85f, BlockTextureAtlas.T_FERN, gt[0], gt[1], gt[2], 1f)
                                floraRoll < 16 ->
                                    opaque.addCrossQuad(wx.toFloat(), (h + 1).toFloat(), wz.toFloat(), 0.72f, BlockTextureAtlas.T_SHORT_GRASS, gt[0], gt[1], gt[2], 1f)
                                (b == 132 || b == 1 || b == 177 || b == 4) && floraRoll == 18 ->
                                    opaque.addCrossQuad(wx.toFloat(), (h + 1).toFloat(), wz.toFloat(), 0.7f, BlockTextureAtlas.T_POPPY, 1f, 1f, 1f, 1f)
                                (b == 132 || b == 1 || b == 177 || b == 129) && floraRoll == 19 ->
                                    opaque.addCrossQuad(wx.toFloat(), (h + 1).toFloat(), wz.toFloat(), 0.7f, BlockTextureAtlas.T_DANDELION, 1f, 1f, 1f, 1f)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun buildTerrainMeshOffThread(
        terrain: Terrain3DData,
        farTerrain: Terrain3DData?,
        dim: McDimension,
        quality: ShaderQuality
    ): BuiltTerrainMesh {
        val opaque = VoxelMeshBuilder(initialQuads = 24576)
        val water = VoxelMeshBuilder(initialQuads = 12288)
        val clouds = VoxelMeshBuilder(initialQuads = 512, maxQuads = 4096)

        val innerHalf = (terrain.gridSize / 2) * terrain.blockStep
        val innerMinX = terrain.centerX - innerHalf
        val innerMaxX = terrain.centerX + innerHalf
        val innerMinZ = terrain.centerZ - innerHalf
        val innerMaxZ = terrain.centerZ + innerHalf
        val useAO = quality != ShaderQuality.LOW

        emitTerrainRing(terrain, dim, opaque, water, withDetail = true, useAO = useAO)

        if (farTerrain != null) {
            emitTerrainRing(
                farTerrain, dim, opaque, water,
                skipMinX = innerMinX, skipMaxX = innerMaxX,
                skipMinZ = innerMinZ, skipMaxZ = innerMaxZ,
                withDetail = false, useAO = false
            )
            if (dim == McDimension.OVERWORLD) {
                val fHalf = (farTerrain.gridSize / 2) * farTerrain.blockStep
                val fMinX = (farTerrain.centerX - fHalf).toFloat()
                val fMaxX = (farTerrain.centerX + fHalf).toFloat()
                val fMinZ = (farTerrain.centerZ - fHalf).toFloat()
                val fMaxZ = (farTerrain.centerZ + fHalf).toFloat()
                val out = 180f
                val wy = 62.78f
                water.addQuad(fMinX - out, wy, fMinZ, fMaxX + out, wy, fMinZ, fMaxX + out, wy, fMinZ - out, fMinX - out, wy, fMinZ - out, BlockTextureAtlas.T_WATER, 0.14f, 0.36f, 0.64f, 0.85f, flag = 2f)
                water.addQuad(fMinX - out, wy, fMaxZ + out, fMaxX + out, wy, fMaxZ + out, fMaxX + out, wy, fMaxZ, fMinX - out, wy, fMaxZ, BlockTextureAtlas.T_WATER, 0.14f, 0.36f, 0.64f, 0.85f, flag = 2f)
                water.addQuad(fMinX - out, wy, fMaxZ, fMinX, wy, fMaxZ, fMinX, wy, fMinZ, fMinX - out, wy, fMinZ, BlockTextureAtlas.T_WATER, 0.14f, 0.36f, 0.64f, 0.85f, flag = 2f)
                water.addQuad(fMaxX, wy, fMaxZ, fMaxX + out, wy, fMaxZ, fMaxX + out, wy, fMinZ, fMaxX, wy, fMinZ, BlockTextureAtlas.T_WATER, 0.14f, 0.36f, 0.64f, 0.85f, flag = 2f)
            }
        }

        // Layered soft Minecraft clouds floating at Y=188
        if (dim == McDimension.OVERWORLD && quality != ShaderQuality.LOW) {
            val cy = 188f
            val cStep = 24
            for (gz in -9..9) for (gx in -9..9) {
                val cx = (terrain.centerX / cStep) * cStep + gx * cStep
                val cz = (terrain.centerZ / cStep) * cStep + gz * cStep
                if (blockHash(cx, cz, 887) % 100 < 34) {
                    clouds.addQuad(
                        cx.toFloat(), cy, (cz + cStep).toFloat(),
                        (cx + cStep).toFloat(), cy, (cz + cStep).toFloat(),
                        (cx + cStep).toFloat(), cy, cz.toFloat(),
                        cx.toFloat(), cy, cz.toFloat(),
                        BlockTextureAtlas.T_WHITE, 1f, 1f, 1f, 0.56f, flag = 3f
                    )
                }
            }
        }

        return BuiltTerrainMesh(
            opaque.toFloatBuffer(), opaque.vertexCount,
            water.toFloatBuffer(), water.vertexCount,
            clouds.toFloatBuffer(), clouds.vertexCount,
            terrain, farTerrain
        )
    }

    private fun buildCaveMeshOffThread(cave: CaveVolumeData, key: String): BuiltCaveMesh {
        val solid = VoxelMeshBuilder(initialQuads = 12288, maxQuads = 85000)
        val fluid = VoxelMeshBuilder(initialQuads = 4096, maxQuads = 30000)
        val nx = cave.gridXZ
        val stepXZ = cave.stepXZ
        val stepY = cave.stepY
        val ny = (cave.yMax - cave.yMin) / stepY + 1
        val half = (nx / 2) * stepXZ
        val data = cave.cells

        fun cell(gx: Int, gy: Int, gz: Int): Int {
            if (gx !in 0 until nx || gz !in 0 until nx || gy !in 0 until ny) return 1
            return data[(gy * nx + gz) * nx + gx].toInt() and 0xFF
        }

        for (gy in 0 until ny) {
            val wy = cave.yMin + gy * stepY
            for (gz in 0 until nx) {
                val wz = cave.centerZ - half + gz * stepXZ
                for (gx in 0 until nx) {
                    val wx = cave.centerX - half + gx * stepXZ
                    val c = cell(gx, gy, gz)
                    if (c == 0) continue
                    if (c == 2 || c == 3) {
                        val isLava = (c == 3)
                        val t = if (isLava) BlockTextureAtlas.T_LAVA else BlockTextureAtlas.T_WATER
                        val a = if (isLava) 1f else 0.72f
                        val r = if (isLava) 1f else 0.16f
                        val g = if (isLava) 0.92f else 0.48f
                        val b = if (isLava) 0.85f else 0.82f
                        if (cell(gx, gy + 1, gz) == 0) {
                            fluid.addQuad(
                                wx.toFloat(), (wy + stepY).toFloat(), (wz + stepXZ).toFloat(),
                                (wx + stepXZ).toFloat(), (wy + stepY).toFloat(), (wz + stepXZ).toFloat(),
                                (wx + stepXZ).toFloat(), (wy + stepY).toFloat(), wz.toFloat(),
                                wx.toFloat(), (wy + stepY).toFloat(), wz.toFloat(),
                                t, r, g, b, a, flag = if (isLava) 3f else 2f
                            )
                        }
                        continue
                    }
                    // Solid cave wall adjacent to carved air/fluid
                    val adjUp = cell(gx, gy + 1, gz).let { it == 0 || it == 2 || it == 3 }
                    val adjDown = cell(gx, gy - 1, gz).let { it == 0 || it == 2 || it == 3 }
                    val adjN = cell(gx, gy, gz - 1).let { it == 0 || it == 2 || it == 3 }
                    val adjS = cell(gx, gy, gz + 1).let { it == 0 || it == 2 || it == 3 }
                    val adjW = cell(gx - 1, gy, gz).let { it == 0 || it == 2 || it == 3 }
                    val adjE = cell(gx + 1, gy, gz).let { it == 0 || it == 2 || it == 3 }
                    if (!(adjUp || adjDown || adjN || adjS || adjW || adjE)) continue

                    val tile = when {
                        wy <= -58 -> BlockTextureAtlas.T_BEDROCK
                        c == 5 -> BlockTextureAtlas.T_SCULK
                        c == 4 -> BlockTextureAtlas.T_MOSS
                        c == 6 -> BlockTextureAtlas.T_DRIPSTONE
                        wy <= 0 -> BlockTextureAtlas.T_DEEPSLATE
                        else -> BlockTextureAtlas.T_STONE
                    }
                    solid.addBoxFaces(
                        wx.toFloat(), wy.toFloat(), wz.toFloat(), stepXZ.toFloat(),
                        tile, tile, tile,
                        0.76f, 0.78f, 0.84f, 0.72f, 0.74f, 0.80f,
                        drawTop = adjUp, drawBot = adjDown,
                        drawNorth = adjN, drawSouth = adjS, drawWest = adjW, drawEast = adjE,
                        heightY = stepY.toFloat()
                    )
                }
            }
        }
        return BuiltCaveMesh(solid.toFloatBuffer(), solid.vertexCount, fluid.toFloatBuffer(), fluid.vertexCount, key)
    }

    private fun buildBeaconMesh(
        terrain: Terrain3DData,
        farTerrain: Terrain3DData?,
        markers: List<MapStructureMarker>,
        loot: List<LootMarker>,
        key: String
    ): BuiltBeaconMesh {
        val builder = VoxelMeshBuilder(initialQuads = 512, maxQuads = 8192)
        val maxDist = 192
        fun addPillar(x: Int, z: Int, baseY: Float, topY: Float, width: Float, col: FloatArray, alpha: Float) {
            val bx = x + (1f - width) * 0.5f
            val bz = z + (1f - width) * 0.5f
            builder.addQuad(bx, baseY, bz + width, bx + width, baseY, bz + width, bx + width, topY, bz + width, bx, topY, bz + width, BlockTextureAtlas.T_WHITE, col[0], col[1], col[2], alpha, flag = 3f)
            builder.addQuad(bx + width, baseY, bz, bx, baseY, bz, bx, topY, bz, bx + width, topY, bz, BlockTextureAtlas.T_WHITE, col[0], col[1], col[2], alpha * 0.9f, flag = 3f)
            builder.addQuad(bx + width, baseY, bz + width, bx + width, baseY, bz, bx + width, topY, bz, bx + width, topY, bz + width, BlockTextureAtlas.T_WHITE, col[0], col[1], col[2], alpha, flag = 3f)
            builder.addQuad(bx, baseY, bz, bx, baseY, bz + width, bx, topY, bz + width, bx, topY, bz, BlockTextureAtlas.T_WHITE, col[0], col[1], col[2], alpha * 0.85f, flag = 3f)
        }
        for (m in markers) {
            if (abs(m.x - terrain.centerX) > maxDist || abs(m.z - terrain.centerZ) > maxDist) continue
            val surfY = sampleHeightAt(terrain, farTerrain, m.x, m.z).coerceAtLeast(62).toFloat()
            addPillar(m.x, m.z, surfY, surfY + 34f, 0.7f, beaconColor(m.key), 0.62f)
        }
        for (lm in loot) {
            if (abs(lm.x - terrain.centerX) > maxDist || abs(lm.z - terrain.centerZ) > maxDist) continue
            val baseY = sampleHeightAt(terrain, farTerrain, lm.x, lm.z).coerceAtLeast(lm.y).toFloat()
            addPillar(lm.x, lm.z, baseY, baseY + 14f, 0.42f, beaconColor(lm.key), 0.72f)
        }
        return BuiltBeaconMesh(builder.toFloatBuffer(), builder.vertexCount, key)
    }

    fun handleTap(screenX: Float, screenY: Float) {
        val mesh = activeTerrainMesh ?: return
        val terrain = mesh.terrain
        val n = terrain.gridSize
        val half = n / 2
        val inv = FloatArray(16)
        if (!Matrix.invertM(inv, 0, mvpMatrix, 0)) return

        val nx = (screenX / surfaceW) * 2f - 1f
        val ny = 1f - (screenY / surfaceH) * 2f
        val near = floatArrayOf(nx, ny, -1f, 1f)
        val far = floatArrayOf(nx, ny, 1f, 1f)
        val nearW = FloatArray(4)
        val farW = FloatArray(4)
        Matrix.multiplyMV(nearW, 0, inv, 0, near, 0)
        Matrix.multiplyMV(farW, 0, inv, 0, far, 0)
        for (i in 0..2) { nearW[i] /= nearW[3]; farW[i] /= farW[3] }
        val dx = farW[0] - nearW[0]; val dy = farW[1] - nearW[1]; val dz = farW[2] - nearW[2]
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.0001f)
        val rx = dx / len; val ry = dy / len; val rz = dz / len

        var t = 1f
        while (t < 240f) {
            val wx = nearW[0] + rx * t
            val wy = nearW[1] + ry * t
            val wz = nearW[2] + rz * t
            val gx = floor(wx).toInt() - terrain.centerX + half
            val gz = floor(wz).toInt() - terrain.centerZ + half
            if (gx in 0 until n && gz in 0 until n) {
                val rawH = terrain.packedHeightAndColor[(gz * n + gx) * 2]
                val b = terrain.packedHeightAndColor[(gz * n + gx) * 2 + 1]
                val h = rawH.coerceAtMost(cutYLevel.toInt())
                if (wy <= h + 1f && wy >= h - 18f) {
                    val bx = floor(wx).toInt()
                    val bz = floor(wz).toInt()
                    val name = when {
                        dimension == McDimension.NETHER -> if (h < 31) "Lava" else "Netherrack"
                        dimension == McDimension.THE_END -> "End Stone"
                        rawH > cutYLevel && cutYLevel <= 0f -> "Deepslate"
                        rawH > cutYLevel && cutYLevel < 62f -> "Stone"
                        h < 62 -> "Water"
                        isSnowBiome(b) || h >= 118 -> "Snow Block"
                        b in 37..39 -> "Terracotta"
                        b == 2 || b == 16 -> "Sand"
                        b == 14 || b == 15 -> "Mycelium"
                        b == 5 || b == 32 -> "Podzol / Taiga"
                        h >= 106 -> "Stone"
                        else -> "Grass Block"
                    }
                    onBlockTapped(bx, h, bz, name)
                    return
                }
            }
            t += 0.65f
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        val skyVs = """
            #version 300 es
            layout(location = 0) in vec2 aPos;
            out float vGrad;
            void main() {
                gl_Position = vec4(aPos, 0.9999, 1.0);
                vGrad = clamp(aPos.y * 0.5 + 0.5, 0.0, 1.0);
            }
        """.trimIndent()
        val skyFs = """
            #version 300 es
            precision mediump float;
            in float vGrad;
            uniform vec3 uSkyTop;
            uniform vec3 uSkyBot;
            out vec4 fragColor;
            void main() {
                float t = pow(vGrad, 0.72);
                fragColor = vec4(mix(uSkyBot, uSkyTop, t), 1.0);
            }
        """.trimIndent()
        skyProgram = compileProgram(skyVs, skyFs)
        uSkyTopLoc = GLES30.glGetUniformLocation(skyProgram, "uSkyTop")
        uSkyBotLoc = GLES30.glGetUniformLocation(skyProgram, "uSkyBot")

        val vShader = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec2 aUv;
            layout(location = 2) in vec4 aColor;
            layout(location = 3) in float aFlag;
            uniform mat4 uMvp;
            uniform float uTime;
            out vec2 vUv;
            out vec4 vColor;
            out float vDist;
            out float vWorldY;
            out float vFlag;
            void main() {
                vec3 p = aPos;
                if (aFlag > 0.5 && aFlag < 1.5) {
                    p.x += sin(uTime * 1.9 + aPos.x * 0.7 + aPos.z * 0.5) * 0.075;
                    p.z += cos(uTime * 1.5 + aPos.z * 0.6 + aPos.x * 0.4) * 0.055;
                }
                vec4 pos = uMvp * vec4(p, 1.0);
                gl_Position = pos;
                vUv = aUv;
                vColor = aColor;
                vDist = pos.w;
                vWorldY = p.y;
                vFlag = aFlag;
            }
        """.trimIndent()

        val fShader = """
            #version 300 es
            precision mediump float;
            in vec2 vUv;
            in vec4 vColor;
            in float vDist;
            in float vWorldY;
            in float vFlag;
            uniform sampler2D uTex;
            uniform vec3 uFogColor;
            uniform vec3 uSunTint;
            uniform float uFogStart;
            uniform float uFogEnd;
            uniform float uCutY;
            uniform float uTime;
            uniform float uLightMult;
            out vec4 fragColor;
            void main() {
                if (vFlag < 2.5 && vWorldY > uCutY + 1.0) discard;
                vec4 tex = texture(uTex, vUv);
                float alpha = tex.a * vColor.a;
                if (alpha < 0.08) discard;
                vec3 rgb = tex.rgb * vColor.rgb;
                if (vFlag > 1.5 && vFlag < 2.5) {
                    float shimmer = 0.94 + 0.06 * sin(vDist * 0.14 - uTime * 2.4 + vUv.x * 20.0);
                    rgb *= shimmer * uSunTint * uLightMult;
                } else if (vFlag >= 2.5) {
                    rgb *= (vWorldY > 180.0 ? (uLightMult * uSunTint) : vec3(1.0));
                } else {
                    vec3 lit = gl_FrontFacing ? rgb : (rgb * 0.42);
                    rgb = lit * uSunTint * uLightMult;
                }
                float fog = clamp((vDist - uFogStart) / max(1.0, uFogEnd - uFogStart), 0.0, 1.0);
                fog = fog * fog * 0.94;
                fragColor = vec4(mix(rgb, uFogColor, fog), alpha);
            }
        """.trimIndent()

        program = compileProgram(vShader, fShader)
        uMvpLoc = GLES30.glGetUniformLocation(program, "uMvp")
        uFogColorLoc = GLES30.glGetUniformLocation(program, "uFogColor")
        uFogStartLoc = GLES30.glGetUniformLocation(program, "uFogStart")
        uFogEndLoc = GLES30.glGetUniformLocation(program, "uFogEnd")
        uCutYLoc = GLES30.glGetUniformLocation(program, "uCutY")
        uTexLoc = GLES30.glGetUniformLocation(program, "uTex")
        uTimeLoc = GLES30.glGetUniformLocation(program, "uTime")
        uLightMultLoc = GLES30.glGetUniformLocation(program, "uLightMult")
        uSunTintLoc = GLES30.glGetUniformLocation(program, "uSunTint")

        val lv = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            uniform mat4 uMvp;
            void main() { gl_Position = uMvp * vec4(aPos, 1.0); }
        """.trimIndent()
        val lf = """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() { fragColor = uColor; }
        """.trimIndent()
        lineProgram = compileProgram(lv, lf)
        uLineMvpLoc = GLES30.glGetUniformLocation(lineProgram, "uMvp")
        uLineColorLoc = GLES30.glGetUniformLocation(lineProgram, "uColor")

        uploadAtlas()
    }

    private fun uploadAtlas() {
        if (textureId == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            textureId = ids[0]
        }
        val bmp = BlockTextureAtlas.getAtlasBitmap(context)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        loadedAtlasVersion = BlockTextureAtlas.atlasVersion
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = width.coerceAtLeast(1)
        surfaceH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        Matrix.perspectiveM(projMatrix, 0, 58f, surfaceW.toFloat() / surfaceH.toFloat(), 0.5f, 480f)
    }

    private fun drawBuffer(buf: FloatBuffer, count: Int) {
        if (count <= 0) return
        val stride = FLOATS_PER_VERTEX * 4
        buf.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, buf)
        buf.position(3)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, buf)
        buf.position(5)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, buf)
        buf.position(9)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, buf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (loadedAtlasVersion != BlockTextureAtlas.atlasVersion) {
            uploadAtlas()
        }
        val tSec = (System.currentTimeMillis() - startTimeMs) / 1000f

        val yawRad = Math.toRadians(camYawDeg.toDouble())
        val pitchRad = Math.toRadians(camPitchDeg.toDouble())
        val eyeX: Float
        val eyeY: Float
        val eyeZ: Float
        if (flyMode) {
            eyeX = camWorldX; eyeY = flyEyeY; eyeZ = camWorldZ
            val lookX = camWorldX + (sin(yawRad) * cos(pitchRad)).toFloat() * 12f
            val lookY = flyEyeY - sin(pitchRad).toFloat() * 12f
            val lookZ = camWorldZ - (cos(yawRad) * cos(pitchRad)).toFloat() * 12f
            Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        } else {
            val targetY = if (dimension == McDimension.OVERWORLD) {
                minOf(surfaceApproxY, cutYLevel).coerceIn(-60f, 320f)
            } else {
                cutYLevel.coerceIn(-60f, 320f)
            }
            eyeX = camWorldX - (sin(yawRad) * cos(pitchRad)).toFloat() * camDistance
            eyeY = targetY + sin(pitchRad).toFloat() * camDistance
            eyeZ = camWorldZ + (cos(yawRad) * cos(pitchRad)).toFloat() * camDistance
            Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, camWorldX, targetY, camWorldZ, 0f, 1f, 0f)
        }

        val underwater = dimension == McDimension.OVERWORLD && flyMode && eyeY < 62.75f
        val stormDark = when (weather) {
            WeatherMode.STORM -> 0.58f
            WeatherMode.RAIN -> 0.76f
            WeatherMode.MISTY -> 0.90f
            WeatherMode.CLEAR -> 1.0f
        }
        val skyParams = when {
            underwater -> floatArrayOf(0.05f, 0.28f, 0.42f, 0.10f, 0.48f, 0.58f, 0.72f, 0.55f, 0.92f, 1.0f)
            dimension == McDimension.NETHER -> floatArrayOf(0.24f, 0.06f, 0.05f, 0.42f, 0.14f, 0.08f, 0.85f, 1.0f, 0.82f, 0.72f)
            dimension == McDimension.THE_END -> floatArrayOf(0.05f, 0.04f, 0.10f, 0.13f, 0.09f, 0.22f, 0.80f, 0.88f, 0.82f, 1.0f)
            timeOfDay == TimeOfDay.SUNRISE -> floatArrayOf(0.32f, 0.46f, 0.76f, 0.96f, 0.66f, 0.46f, 0.88f * stormDark, 1.0f, 0.84f, 0.68f)
            timeOfDay == TimeOfDay.SUNSET -> floatArrayOf(0.22f, 0.28f, 0.56f, 0.94f, 0.48f, 0.34f, 0.82f * stormDark, 1.0f, 0.72f, 0.56f)
            timeOfDay == TimeOfDay.NIGHT -> floatArrayOf(0.03f, 0.05f, 0.14f, 0.09f, 0.13f, 0.26f, 0.38f * stormDark, 0.62f, 0.74f, 1.0f)
            else -> floatArrayOf(0.42f * stormDark, 0.62f * stormDark, 0.88f * stormDark, 0.72f * stormDark, 0.84f * stormDark, 0.95f * stormDark, 1.02f * stormDark, 1.0f, 0.99f, 0.95f)
        }
        val skyTopR = skyParams[0]; val skyTopG = skyParams[1]; val skyTopB = skyParams[2]
        val skyBotR = skyParams[3]; val skyBotG = skyParams[4]; val skyBotB = skyParams[5]
        val lightMult = skyParams[6]
        val sunR = skyParams[7]; val sunG = skyParams[8]; val sunB = skyParams[9]

        val fogStart = when {
            underwater -> 6f
            weather == WeatherMode.MISTY -> 28f
            weather == WeatherMode.STORM -> 36f
            weather == WeatherMode.RAIN -> 48f
            shaderQuality == ShaderQuality.LOW -> 72f
            else -> 98f
        }
        val fogEnd = when {
            underwater -> 46f
            weather == WeatherMode.MISTY -> 115f
            weather == WeatherMode.STORM -> 130f
            weather == WeatherMode.RAIN -> 165f
            shaderQuality == ShaderQuality.LOW -> 165f
            else -> 235f
        }

        GLES30.glClearColor(skyBotR, skyBotG, skyBotB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // Pass 0: Vertical gradient sky dome
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProgram)
        GLES30.glUniform3f(uSkyTopLoc, skyTopR, skyTopG, skyTopB)
        GLES30.glUniform3f(uSkyBotLoc, skyBotR, skyBotG, skyBotB)
        skyQuad.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, skyQuad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDepthMask(true)

        val mesh = activeTerrainMesh ?: return
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniform3f(uFogColorLoc, skyBotR, skyBotG, skyBotB)
        GLES30.glUniform1f(uFogStartLoc, fogStart)
        GLES30.glUniform1f(uFogEndLoc, fogEnd)
        GLES30.glUniform1f(uCutYLoc, cutYLevel)
        GLES30.glUniform1f(uTimeLoc, tSec)
        GLES30.glUniform1f(uLightMultLoc, lightMult)
        GLES30.glUniform3f(uSunTintLoc, sunR, sunG, sunB)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glUniform1i(uTexLoc, 0)

        // Pass 1: Opaque terrain, trees, flora, & optional 3D cave walls
        GLES30.glDepthMask(true)
        drawBuffer(mesh.opaqueBuffer, mesh.opaqueCount)
        activeCaveMesh?.let { cm ->
            drawBuffer(cm.solidBuffer, cm.solidCount)
        }

        // Pass 2: Translucent water, kelp, lava, clouds, cave fluids, & structure/loot beacons
        GLES30.glDepthMask(false)
        drawBuffer(mesh.waterBuffer, mesh.waterCount)
        activeCaveMesh?.let { cm ->
            drawBuffer(cm.fluidBuffer, cm.fluidCount)
        }
        val hideSkyProps = dimension == McDimension.OVERWORLD && cutYLevel < surfaceApproxY - 6f
        if (showClouds && !hideSkyProps) {
            drawBuffer(mesh.cloudBuffer, mesh.cloudCount)
        }
        if (!hideSkyProps) {
            activeBeaconMesh?.let { bm ->
                drawBuffer(bm.buffer, bm.count)
            }
        }
        GLES30.glDepthMask(true)

        if (dimension == McDimension.OVERWORLD && !underwater && (weather == WeatherMode.RAIN || weather == WeatherMode.STORM)) {
            drawRain(eyeX, eyeY, eyeZ, tSec, weather == WeatherMode.STORM)
        }

        selectedBlock?.let { sel ->
            drawHighlightBox(sel.x.toFloat(), sel.y.toFloat(), sel.z.toFloat())
        }
    }

    private fun drawRain(ex: Float, ey: Float, ez: Float, tSec: Float, storm: Boolean) {
        val count = if (storm) 160 else 95
        var idx = 0
        for (i in 0 until count) {
            val h1 = blockHash(i, 17, 421) % 36 - 18
            val h2 = blockHash(i, 31, 619) % 36 - 18
            val fall = ((tSec * 22f + i * 1.37f) % 24f)
            val rx = ex + h1
            val rz = ez + h2
            val ry = ey + 12f - fall
            rainLines[idx++] = rx; rainLines[idx++] = ry; rainLines[idx++] = rz
            rainLines[idx++] = rx; rainLines[idx++] = ry - 1.4f; rainLines[idx++] = rz
        }
        rainBuffer.clear()
        rainBuffer.put(rainLines, 0, count * 6).position(0)
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(uLineColorLoc, 0.72f, 0.84f, 0.98f, if (storm) 0.55f else 0.40f)
        GLES30.glLineWidth(2f)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, rainBuffer)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, count * 2)
        GLES30.glDisableVertexAttribArray(0)
    }

    private fun drawHighlightBox(x: Float, y: Float, z: Float) {
        val e = 0.04f
        val x0 = x - e; val y0 = y - e; val z0 = z - e
        val x1 = x + 1f + e; val y1 = y + 1f + e; val z1 = z + 1f + e
        val l = highlightLines
        var i = 0
        fun seg(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
            l[i++] = ax; l[i++] = ay; l[i++] = az
            l[i++] = bx; l[i++] = by; l[i++] = bz
        }
        seg(x0,y0,z0, x1,y0,z0); seg(x1,y0,z0, x1,y0,z1); seg(x1,y0,z1, x0,y0,z1); seg(x0,y0,z1, x0,y0,z0)
        seg(x0,y1,z0, x1,y1,z0); seg(x1,y1,z0, x1,y1,z1); seg(x1,y1,z1, x0,y1,z1); seg(x0,y1,z1, x0,y1,z0)
        seg(x0,y0,z0, x0,y1,z0); seg(x1,y0,z0, x1,y1,z0); seg(x1,y0,z1, x1,y1,z1); seg(x0,y0,z1, x0,y1,z1)
        highlightBuffer.clear()
        highlightBuffer.put(l, 0, l.size).position(0)
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(uLineColorLoc, 0.45f, 0.90f, 1.0f, 1.0f)
        GLES30.glLineWidth(5f)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, highlightBuffer)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, 24)
        GLES30.glDisableVertexAttribArray(0)
    }

    private fun compileProgram(vsSrc: String, fsSrc: String): Int {
        fun compileShader(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val status = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                android.util.Log.e("VoxelGLView", "Shader compile failed: ${GLES30.glGetShaderInfoLog(s)}")
            }
            return s
        }
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            android.util.Log.e("VoxelGLView", "Program link failed: ${GLES30.glGetProgramInfoLog(prog)}")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }
}

@Composable
fun Voxel3DGLView(
    terrain: Terrain3DData?,
    farTerrain: Terrain3DData?,
    caveVolume: CaveVolumeData?,
    markers: List<MapStructureMarker>,
    lootMarkers: List<LootMarker>,
    showLootOverlay: Boolean,
    dimension: McDimension,
    worldX: Float,
    worldZ: Float,
    yLevel: Int,
    surfaceApproxY: Int,
    flyCameraY: Float,
    yawDeg: Float,
    pitchDeg: Float,
    distance: Float,
    isFlyMode: Boolean,
    shaderQuality: ShaderQuality,
    timeOfDay: TimeOfDay,
    weather: WeatherMode,
    showClouds: Boolean,
    selectedX: Int?,
    selectedY: Int?,
    selectedZ: Int?,
    selectedTitle: String?,
    onSizeChanged: (Int, Int) -> Unit,
    onPan3D: (Float, Float) -> Unit,
    onRotate3D: (Float, Float) -> Unit,
    onPinchZoom3D: (Float) -> Unit,
    onTapBlock: (Int, Int, Int, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val supportsEs3 = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        (am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000
    }
    if (!supportsEs3) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp
            ) {
                Text(
                    "Perangkat tidak mendukung OpenGL ES 3.0",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
        return
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isMeshLoading by remember { mutableStateOf(terrain == null) }
    val curIsFly by rememberUpdatedState(isFlyMode)
    val curOnPan by rememberUpdatedState(onPan3D)
    val curOnRotate by rememberUpdatedState(onRotate3D)
    val curOnPinch by rememberUpdatedState(onPinchZoom3D)
    val curOnTap by rememberUpdatedState(onTapBlock)
    val renderer = remember {
        VoxelGLRenderer(
            context = context,
            onBlockTapped = { bx, by, bz, name -> curOnTap(bx, by, bz, name) },
            onLoadingChanged = { loading -> isMeshLoading = loading }
        )
    }

    val glView = remember {
        object : GLSurfaceView(context) {
            private var lastX = 0f; private var lastY = 0f
            private var downX = 0f; private var downY = 0f
            private var lastSpan = 0f
            private var lastMidX = 0f; private var lastMidY = 0f
            private var moved = false; private var multiTouch = false

            init {
                setEGLContextClientVersion(3)
                setRenderer(renderer)
                renderMode = RENDERMODE_CONTINUOUSLY
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastX = event.x; lastY = event.y
                        downX = event.x; downY = event.y
                        moved = false; multiTouch = false
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        if (event.pointerCount >= 2) {
                            multiTouch = true
                            lastSpan = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)).coerceAtLeast(1f)
                            lastMidX = (event.getX(0) + event.getX(1)) * 0.5f
                            lastMidY = (event.getY(0) + event.getY(1)) * 0.5f
                        }
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (event.pointerCount >= 2) {
                            val span = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)).coerceAtLeast(1f)
                            val midX = (event.getX(0) + event.getX(1)) * 0.5f
                            val midY = (event.getY(0) + event.getY(1)) * 0.5f
                            if (lastSpan > 0f) {
                                val zoomFactor = (span / lastSpan).coerceIn(0.85f, 1.18f)
                                if (abs(zoomFactor - 1f) > 0.01f) curOnPinch(zoomFactor)
                            }
                            curOnRotate((midX - lastMidX) * 0.35f, (midY - lastMidY) * 0.25f)
                            lastSpan = span; lastMidX = midX; lastMidY = midY
                            moved = true
                        } else if (!multiTouch) {
                            val dx = event.x - lastX; val dy = event.y - lastY
                            lastX = event.x; lastY = event.y
                            if (abs(event.x - downX) > 10f || abs(event.y - downY) > 10f) moved = true
                            if (curIsFly) curOnRotate(dx * 0.35f, dy * 0.25f) else curOnPan(dx, dy)
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved && !multiTouch) queueEvent { renderer.handleTap(event.x, event.y) }
                        multiTouch = false; lastSpan = 0f
                    }
                }
                return true
            }
        }
    }

    DisposableEffect(lifecycleOwner, glView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glView.onResume()
                Lifecycle.Event.ON_PAUSE -> glView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glView.onPause()
            renderer.shutdown()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { onSizeChanged(it.width.coerceAtLeast(1), it.height.coerceAtLeast(1)) }
    ) {
        AndroidView(
            factory = { glView },
            update = {
                renderer.updateState(
                    terrain = terrain,
                    farTerrain = farTerrain,
                    caveVolume = caveVolume,
                    markers = markers,
                    lootMarkers = lootMarkers,
                    showLoot = showLootOverlay,
                    dim = dimension,
                    worldX = worldX,
                    worldZ = worldZ,
                    yCut = yLevel,
                    surfaceY = surfaceApproxY,
                    flyCameraY = flyCameraY,
                    yawDeg = yawDeg,
                    pitchDeg = pitchDeg,
                    distance = distance,
                    isFly = isFlyMode,
                    quality = shaderQuality,
                    tod = timeOfDay,
                    weatherMode = weather,
                    clouds = showClouds,
                    selectedX = selectedX,
                    selectedY = selectedY,
                    selectedZ = selectedZ,
                    selectedTitle = selectedTitle
                )
            },
            modifier = Modifier.fillMaxSize()
        )
        if (isMeshLoading) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Memuat terrain 3D…", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
