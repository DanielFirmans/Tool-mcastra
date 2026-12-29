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
import app.mctoolha.crp.model.McDimension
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

private const val FLOATS_PER_VERTEX = 6 // x, y, z, u, v, lightShade

private data class VoxelBlockInfo(val x: Int, val y: Int, val z: Int, val name: String)

private data class BuiltMesh(
    val buffer: FloatBuffer,
    val vertexCount: Int,
    val terrain: Terrain3DData
)

private class VoxelMeshBuilder(private val maxQuads: Int = 38000) {
    private val data = FloatArray(maxQuads * 6 * FLOATS_PER_VERTEX)
    var vertexCount = 0
        private set

    fun addQuad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        tileIndex: Int,
        shade: Float
    ) {
        if (vertexCount + 6 > data.size / FLOATS_PER_VERTEX) return
        val col = tileIndex % BlockTextureAtlas.GRID
        val row = tileIndex / BlockTextureAtlas.GRID
        val step = 1f / BlockTextureAtlas.GRID
        val pad = 0.002f
        val u0 = col * step + pad
        val v0 = row * step + pad
        val u1 = (col + 1) * step - pad
        val v1 = (row + 1) * step - pad

        push(x0, y0, z0, u0, v1, shade)
        push(x1, y1, z1, u1, v1, shade)
        push(x2, y2, z2, u1, v0, shade)

        push(x0, y0, z0, u0, v1, shade)
        push(x2, y2, z2, u1, v0, shade)
        push(x3, y3, z3, u0, v0, shade)
    }

    fun addCubeFaces(
        x: Float, y: Float, z: Float,
        topTile: Int, sideTile: Int, botTile: Int,
        drawTop: Boolean, drawBot: Boolean,
        drawNorth: Boolean, drawSouth: Boolean,
        drawWest: Boolean, drawEast: Boolean
    ) {
        val x1 = x + 1f
        val y1 = y + 1f
        val z1 = z + 1f
        if (drawTop) addQuad(x, y1, z1, x1, y1, z1, x1, y1, z, x, y1, z, topTile, 1.0f)
        if (drawBot) addQuad(x, y, z, x1, y, z, x1, y, z1, x, y, z1, botTile, 0.52f)
        if (drawSouth) addQuad(x, y, z1, x1, y, z1, x1, y1, z1, x, y1, z1, sideTile, 0.80f)
        if (drawNorth) addQuad(x1, y, z, x, y, z, x, y1, z, x1, y1, z, sideTile, 0.72f)
        if (drawEast) addQuad(x1, y, z1, x1, y, z, x1, y1, z, x1, y1, z1, sideTile, 0.86f)
        if (drawWest) addQuad(x, y, z, x, y, z1, x, y1, z1, x, y1, z, sideTile, 0.68f)
    }

    private fun push(x: Float, y: Float, z: Float, u: Float, v: Float, s: Float) {
        val i = vertexCount * FLOATS_PER_VERTEX
        data[i] = x
        data[i + 1] = y
        data[i + 2] = z
        data[i + 3] = u
        data[i + 4] = v
        data[i + 5] = s
        vertexCount++
    }

    fun toFloatBuffer(): FloatBuffer {
        val floatCount = vertexCount * FLOATS_PER_VERTEX
        val buf = ByteBuffer.allocateDirect(floatCount * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(data, 0, floatCount)
        buf.position(0)
        return buf
    }
}

class VoxelGLRenderer(
    private val context: Context,
    private val onBlockTapped: (Int, Int, Int, String) -> Unit,
    private val onLoadingChanged: (Boolean) -> Unit
) : GLSurfaceView.Renderer {

    private val meshExecutor = Executors.newSingleThreadExecutor()
    private val highlightLines = FloatArray(24 * 3)
    private val highlightBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(highlightLines.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var program = 0
    private var lineProgram = 0
    private var textureId = 0
    private var loadedAtlasVersion = -1

    private var uMvpLoc = 0
    private var uFogColorLoc = 0
    private var uFogStartLoc = 0
    private var uFogEndLoc = 0
    private var uCutYLoc = 0
    private var uTexLoc = 0
    private var uLineMvpLoc = 0
    private var uLineColorLoc = 0

    @Volatile private var activeMesh: BuiltMesh? = null
    @Volatile private var lastMeshKey: String = ""

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Live camera state in REAL world coordinates — updates every frame at 60 FPS!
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
    @Volatile private var selectedBlock: VoxelBlockInfo? = null

    private var surfaceW = 1
    private var surfaceH = 1

    fun shutdown() {
        meshExecutor.shutdownNow()
    }

    fun updateState(
        terrain: Terrain3DData?,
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
        selectedX: Int?,
        selectedY: Int?,
        selectedZ: Int?,
        selectedTitle: String?
    ) {
        dimension = dim
        camWorldX = worldX
        camWorldZ = worldZ
        cutYLevel = yCut.toFloat() // Instant GPU uniform — zero mesh rebuild!
        surfaceApproxY = surfaceY.toFloat()
        camYawDeg = yawDeg
        camPitchDeg = pitchDeg
        camDistance = distance.coerceIn(10f, 120f)
        flyMode = isFly
        flyEyeY = flyCameraY

        selectedBlock = if (selectedX != null && selectedY != null && selectedZ != null && selectedTitle != null) {
            VoxelBlockInfo(selectedX, selectedY, selectedZ, selectedTitle)
        } else null

        if (terrain == null) {
            if (activeMesh != null || lastMeshKey.isNotEmpty()) {
                activeMesh = null
                lastMeshKey = ""
            }
            onLoadingChanged(true)
            return
        }

        // Mesh key excludes yCut so dragging Y-Slider is 0ms instant via GPU uCutY,
        // while seed/version/largeBiomes/dim/center trigger a rebuild.
        val key = "${terrain.seed}_${terrain.mcVersion}_${terrain.largeBiomes}_${terrain.centerX}_${terrain.centerZ}_${terrain.gridSize}_${dim.cubiomesDim}"
        if (key != lastMeshKey) {
            lastMeshKey = key
            if (activeMesh == null) onLoadingChanged(true)
            meshExecutor.execute {
                val built = buildMeshOffThread(terrain, dim)
                if (key == lastMeshKey) {
                    activeMesh = built
                    onLoadingChanged(false)
                }
            }
        } else {
            onLoadingChanged(activeMesh == null)
        }
    }

    private fun buildMeshOffThread(terrain: Terrain3DData, dim: McDimension): BuiltMesh {
        val n = terrain.gridSize
        val half = n / 2
        val packed = terrain.packedHeightAndColor
        val builder = VoxelMeshBuilder(maxQuads = 48000)

        val heights = IntArray(n * n)
        val biomes = IntArray(n * n)
        for (i in 0 until n * n) {
            heights[i] = packed[i * 2]
            biomes[i] = packed[i * 2 + 1]
        }

        val seaLevel = 62
        for (gz in 0 until n) {
            val wz = terrain.centerZ + (gz - half) * terrain.blockStep
            for (gx in 0 until n) {
                val wx = terrain.centerX + (gx - half) * terrain.blockStep
                val idx = gz * n + gx
                val h = heights[idx]
                val b = biomes[idx]

                if (dim == McDimension.THE_END && h <= -63) continue

                val isOcean = dim == McDimension.OVERWORLD && (b == 0 || b == 24 || b == 44 || b == 45 || b == 46 || b == 47 || b == 48 || b == 49 || b == 50 || b == 10 || b == 7 || b == 11)
                val isDesert = (b == 2 || b == 16 || b == 37 || b == 38 || b == 39)
                val isSnow = (b == 12 || b == 13 || b == 26 || b == 30 || b == 140 || b == 178 || b == 179 || b == 180 || b == 181)

                val topTile: Int
                val sideTile: Int
                val botTile: Int
                when (dim) {
                    McDimension.NETHER -> {
                        topTile = when (b) { 171 -> BlockTextureAtlas.T_CRIMSON; 172 -> BlockTextureAtlas.T_WARPED; else -> BlockTextureAtlas.T_NETHERRACK }
                        sideTile = topTile
                        botTile = BlockTextureAtlas.T_NETHERRACK
                    }
                    McDimension.THE_END -> {
                        topTile = BlockTextureAtlas.T_END_STONE
                        sideTile = BlockTextureAtlas.T_END_STONE
                        botTile = BlockTextureAtlas.T_END_STONE
                    }
                    McDimension.OVERWORLD -> when {
                        isSnow -> { topTile = BlockTextureAtlas.T_SNOW; sideTile = BlockTextureAtlas.T_DIRT; botTile = BlockTextureAtlas.T_STONE }
                        isDesert -> { topTile = BlockTextureAtlas.T_SAND; sideTile = BlockTextureAtlas.T_SAND; botTile = BlockTextureAtlas.T_STONE }
                        isOcean && h < seaLevel -> { topTile = BlockTextureAtlas.T_SAND; sideTile = BlockTextureAtlas.T_SAND; botTile = BlockTextureAtlas.T_STONE }
                        else -> { topTile = BlockTextureAtlas.T_GRASS_TOP; sideTile = BlockTextureAtlas.T_GRASS_SIDE; botTile = BlockTextureAtlas.T_STONE }
                    }
                }

                val hN = if (gz > 0) heights[(gz - 1) * n + gx] else h - 10
                val hS = if (gz < n - 1) heights[(gz + 1) * n + gx] else h - 10
                val hW = if (gx > 0) heights[gz * n + (gx - 1)] else h - 10
                val hE = if (gx < n - 1) heights[gz * n + (gx + 1)] else h - 10

                // Top block in real world coordinates
                builder.addCubeFaces(
                    wx.toFloat(), h.toFloat(), wz.toFloat(),
                    topTile = topTile, sideTile = sideTile, botTile = botTile,
                    drawTop = true, drawBot = false,
                    drawNorth = h > hN, drawSouth = h > hS, drawWest = h > hW, drawEast = h > hE
                )

                // Cliff skirts (dirt then stone)
                val minNeighbor = minOf(hN, hS, hW, hE)
                val skirtDepth = (h - minNeighbor).coerceAtMost(24)
                for (d in 1 until skirtDepth) {
                    val yy = h - d
                    val cliffTile = if (d <= 2) BlockTextureAtlas.T_DIRT else BlockTextureAtlas.T_STONE
                    builder.addCubeFaces(
                        wx.toFloat(), yy.toFloat(), wz.toFloat(),
                        topTile = cliffTile, sideTile = cliffTile, botTile = cliffTile,
                        drawTop = false, drawBot = false,
                        drawNorth = yy > hN, drawSouth = yy > hS, drawWest = yy > hW, drawEast = yy > hE
                    )
                }

                // Water surface
                if (dim == McDimension.OVERWORLD && h < seaLevel) {
                    builder.addQuad(
                        wx.toFloat(), seaLevel + 0.85f, (wz + 1).toFloat(),
                        (wx + 1).toFloat(), seaLevel + 0.85f, (wz + 1).toFloat(),
                        (wx + 1).toFloat(), seaLevel + 0.85f, wz.toFloat(),
                        wx.toFloat(), seaLevel + 0.85f, wz.toFloat(),
                        BlockTextureAtlas.T_WATER, 0.95f
                    )
                }

                // More natural sparse procedural biome trees
                val treeAllowed = dim == McDimension.OVERWORLD && !isOcean && !isDesert &&
                    h >= seaLevel && gx in 2 until (n - 2) && gz in 2 until (n - 2)
                if (treeAllowed) {
                    val th = abs((wx * 73856093) xor (wz * 19349663)) % 59
                    val isForest = b == 4 || b == 5 || b == 27 || b == 29 || b == 30 || b == 132 || b == 21
                    if ((isForest && th == 0) || (!isForest && th == 0 && abs(wx * 3 + wz * 5) % 4 == 0)) {
                        val isSpruce = (b == 5 || b == 30 || b == 32)
                        val isBirch = (b == 27 || b == 155)
                        val logT = if (isBirch) BlockTextureAtlas.T_BIRCH_LOG else BlockTextureAtlas.T_OAK_LOG
                        val leafT = when {
                            isSpruce -> BlockTextureAtlas.T_SPRUCE_LEAVES
                            isBirch -> BlockTextureAtlas.T_BIRCH_LEAVES
                            else -> BlockTextureAtlas.T_OAK_LEAVES
                        }
                        val trunkH = if (isSpruce) 4 else 3
                        for (ty in 1..trunkH) {
                            builder.addCubeFaces(wx.toFloat(), (h + ty).toFloat(), wz.toFloat(), logT, logT, logT, false, false, true, true, true, true)
                        }
                        val base = h + trunkH
                        for (dz in -1..1) for (dx in -1..1) {
                            if (abs(dx) == 1 && abs(dz) == 1 && isSpruce) continue
                            builder.addCubeFaces((wx + dx).toFloat(), base.toFloat(), (wz + dz).toFloat(), leafT, leafT, leafT, true, true, dz == -1, dz == 1, dx == -1, dx == 1)
                        }
                        builder.addCubeFaces(wx.toFloat(), (base + 1).toFloat(), wz.toFloat(), leafT, leafT, leafT, true, false, true, true, true, true)
                        if (isSpruce) {
                            builder.addCubeFaces(wx.toFloat(), (base + 2).toFloat(), wz.toFloat(), leafT, leafT, leafT, true, false, true, true, true, true)
                        }
                    }
                }
            }
        }
        return BuiltMesh(builder.toFloatBuffer(), builder.vertexCount, terrain)
    }

    fun handleTap(screenX: Float, screenY: Float) {
        val mesh = activeMesh ?: return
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
        for (i in 0..2) {
            nearW[i] /= nearW[3]
            farW[i] /= farW[3]
        }
        val dx = farW[0] - nearW[0]
        val dy = farW[1] - nearW[1]
        val dz = farW[2] - nearW[2]
        val len = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.0001f)
        val rx = dx / len
        val ry = dy / len
        val rz = dz / len

        var t = 1f
        while (t < 190f) {
            val wx = nearW[0] + rx * t
            val wy = nearW[1] + ry * t
            val wz = nearW[2] + rz * t
            val gx = floor(wx).toInt() - terrain.centerX + half
            val gz = floor(wz).toInt() - terrain.centerZ + half
            if (gx in 0 until n && gz in 0 until n) {
                val rawH = terrain.packedHeightAndColor[(gz * n + gx) * 2]
                val h = rawH.coerceAtMost(cutYLevel.toInt())
                if (wy <= h + 1f && wy >= h - 14f) {
                    val bx = floor(wx).toInt()
                    val bz = floor(wz).toInt()
                    val name = when {
                        dimension == McDimension.NETHER -> "Netherrack"
                        dimension == McDimension.THE_END -> "End Stone"
                        rawH > cutYLevel && cutYLevel < 68f -> "Stone"
                        h < 62 -> "Water"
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

        val vShader = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec2 aUv;
            layout(location = 2) in float aShade;
            uniform mat4 uMvp;
            out vec2 vUv;
            out float vShade;
            out float vDist;
            out float vWorldY;
            void main() {
                vec4 pos = uMvp * vec4(aPos, 1.0);
                gl_Position = pos;
                vUv = aUv;
                vShade = aShade;
                vDist = pos.w;
                vWorldY = aPos.y;
            }
        """.trimIndent()

        // GPU uCutY slice — dragging Y-Slider takes 0 ms with ZERO mesh rebuild!
        val fShader = """
            #version 300 es
            precision mediump float;
            in vec2 vUv;
            in float vShade;
            in float vDist;
            in float vWorldY;
            uniform sampler2D uTex;
            uniform vec3 uFogColor;
            uniform float uFogStart;
            uniform float uFogEnd;
            uniform float uCutY;
            out vec4 fragColor;
            void main() {
                if (vWorldY > uCutY + 1.0) discard;
                vec4 tex = texture(uTex, vUv);
                if (tex.a < 0.1) discard;
                vec3 lit = gl_FrontFacing ? (tex.rgb * vShade) : (vec3(0.32, 0.34, 0.38) * vShade);
                float fog = clamp((vDist - uFogStart) / max(1.0, uFogEnd - uFogStart), 0.0, 0.78);
                vec3 finalRgb = mix(lit, uFogColor, fog);
                fragColor = vec4(finalRgb, tex.a);
            }
        """.trimIndent()

        program = compileProgram(vShader, fShader)
        uMvpLoc = GLES30.glGetUniformLocation(program, "uMvp")
        uFogColorLoc = GLES30.glGetUniformLocation(program, "uFogColor")
        uFogStartLoc = GLES30.glGetUniformLocation(program, "uFogStart")
        uFogEndLoc = GLES30.glGetUniformLocation(program, "uFogEnd")
        uCutYLoc = GLES30.glGetUniformLocation(program, "uCutY")
        uTexLoc = GLES30.glGetUniformLocation(program, "uTex")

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
        Matrix.perspectiveM(projMatrix, 0, 58f, surfaceW.toFloat() / surfaceH.toFloat(), 0.5f, 280f)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (loadedAtlasVersion != BlockTextureAtlas.atlasVersion) {
            uploadAtlas()
        }

        val fogR: Float
        val fogG: Float
        val fogB: Float
        when (dimension) {
            McDimension.NETHER -> { fogR = 0.28f; fogG = 0.10f; fogB = 0.09f }
            McDimension.THE_END -> { fogR = 0.08f; fogG = 0.06f; fogB = 0.13f }
            McDimension.OVERWORLD -> { fogR = 0.54f; fogG = 0.69f; fogB = 0.85f }
        }
        GLES30.glClearColor(fogR, fogG, fogB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val mesh = activeMesh ?: return
        if (mesh.vertexCount == 0) return

        val yawRad = Math.toRadians(camYawDeg.toDouble())
        val pitchRad = Math.toRadians(camPitchDeg.toDouble())

        if (flyMode) {
            val lookX = camWorldX + (sin(yawRad) * cos(pitchRad)).toFloat() * 12f
            val lookY = flyEyeY - sin(pitchRad).toFloat() * 12f
            val lookZ = camWorldZ - (cos(yawRad) * cos(pitchRad)).toFloat() * 12f
            Matrix.setLookAtM(viewMatrix, 0, camWorldX, flyEyeY, camWorldZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        } else {
            val targetY = if (dimension == McDimension.OVERWORLD) {
                minOf(surfaceApproxY, cutYLevel).coerceIn(-60f, 320f)
            } else {
                cutYLevel.coerceIn(-60f, 320f)
            }
            // Match Fly mode forward vector (+sin(yaw)*cos(pitch), -sin(pitch), -cos(yaw)*cos(pitch))
            val eyeX = camWorldX - (sin(yawRad) * cos(pitchRad)).toFloat() * camDistance
            val eyeY = targetY + sin(pitchRad).toFloat() * camDistance
            val eyeZ = camWorldZ + (cos(yawRad) * cos(pitchRad)).toFloat() * camDistance
            Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, camWorldX, targetY, camWorldZ, 0f, 1f, 0f)
        }

        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniform3f(uFogColorLoc, fogR, fogG, fogB)
        // Pushed-back fog so nearby trees & cliffs remain crisp and clear
        GLES30.glUniform1f(uFogStartLoc, 58f)
        GLES30.glUniform1f(uFogEndLoc, 145f)
        GLES30.glUniform1f(uCutYLoc, cutYLevel)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glUniform1i(uTexLoc, 0)

        val stride = FLOATS_PER_VERTEX * 4
        val buf = mesh.buffer
        buf.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, buf)
        buf.position(3)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, buf)
        buf.position(5)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, buf)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.vertexCount)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)

        selectedBlock?.let { sel ->
            drawHighlightBox(sel.x.toFloat(), sel.y.toFloat(), sel.z.toFloat())
        }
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
        val vs = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER)
        GLES30.glShaderSource(vs, vsSrc)
        GLES30.glCompileShader(vs)
        val fs = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER)
        GLES30.glShaderSource(fs, fsSrc)
        GLES30.glCompileShader(fs)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        return prog
    }
}

@Composable
fun Voxel3DGLView(
    terrain: Terrain3DData?,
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
            private var lastX = 0f
            private var lastY = 0f
            private var downX = 0f
            private var downY = 0f
            private var lastSpan = 0f
            private var lastMidX = 0f
            private var lastMidY = 0f
            private var moved = false
            private var multiTouch = false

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
                        moved = false
                        multiTouch = false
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
                            lastSpan = span
                            lastMidX = midX
                            lastMidY = midY
                            moved = true
                        } else if (!multiTouch) {
                            val dx = event.x - lastX
                            val dy = event.y - lastY
                            lastX = event.x; lastY = event.y
                            if (abs(event.x - downX) > 10f || abs(event.y - downY) > 10f) moved = true
                            if (curIsFly) {
                                // Fly mode: 1-finger drag looks around
                                curOnRotate(dx * 0.35f, dy * 0.25f)
                            } else {
                                // Orbit 3D mode: 1-finger drag PANS the map!
                                curOnPan(dx, dy)
                            }
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved && !multiTouch) {
                            queueEvent { renderer.handleTap(event.x, event.y) }
                        }
                        multiTouch = false
                        lastSpan = 0f
                    }
                }
                return true
            }
        }
    }

    // Proper Android Lifecycle binding (onResume & onPause)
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
