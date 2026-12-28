package app.mctoolha.crp.gl

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.mctoolha.crp.model.McDimension
import app.mctoolha.crp.viewmodel.Terrain3DData
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

private const val FLOATS_PER_VERTEX = 6 // x, y, z, u, v, lightShade

private data class VoxelBlockInfo(
    val x: Int,
    val y: Int,
    val z: Int,
    val name: String
)

private class VoxelMeshBuilder(private val maxQuads: Int = 22000) {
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
    private val onBlockTapped: (Int, Int, Int, String) -> Unit
) : GLSurfaceView.Renderer {

    private var program = 0
    private var lineProgram = 0
    private var textureId = 0
    private var loadedAtlasVersion = -1

    private var uMvpLoc = 0
    private var uFogColorLoc = 0
    private var uFogStartLoc = 0
    private var uFogEndLoc = 0
    private var uTexLoc = 0
    private var uLineMvpLoc = 0
    private var uLineColorLoc = 0

    private var meshBuffer: FloatBuffer? = null
    private var meshVertexCount = 0
    private var pendingMesh = false

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    @Volatile private var camCenterX = 0f
    @Volatile private var camCenterZ = 0f
    @Volatile private var camYawDeg = 35f
    @Volatile private var camPitchDeg = 34f
    @Volatile private var camDistance = 36f
    @Volatile private var camYLevel = 74
    @Volatile private var flyMode = false
    @Volatile private var flyEyeY = 92f
    @Volatile private var dimension = McDimension.OVERWORLD

    @Volatile private var selectedBlock: VoxelBlockInfo? = null
    @Volatile private var terrainData: Terrain3DData? = null
    @Volatile private var lastMeshKey: String = ""

    private var surfaceW = 1
    private var surfaceH = 1

    fun updateState(
        terrain: Terrain3DData?,
        dim: McDimension,
        yLevel: Int,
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
        camYLevel = yLevel
        camYawDeg = yawDeg
        camPitchDeg = pitchDeg
        camDistance = distance.coerceIn(10f, 110f)
        flyMode = isFly
        flyEyeY = (yLevel + 8).toFloat().coerceIn(-56f, 330f)

        selectedBlock = if (selectedX != null && selectedY != null && selectedZ != null && selectedTitle != null) {
            VoxelBlockInfo(selectedX, selectedY, selectedZ, selectedTitle)
        } else null

        if (terrain != null) {
            val key = "${terrain.centerX}_${terrain.centerZ}_${terrain.gridSize}_${dim.cubiomesDim}_$yLevel"
            if (key != lastMeshKey) {
                lastMeshKey = key
                terrainData = terrain
                camCenterX = terrain.gridSize / 2f
                camCenterZ = terrain.gridSize / 2f
                buildMeshAsync(terrain, dim, yLevel)
            }
        }
    }

    private fun buildMeshAsync(terrain: Terrain3DData, dim: McDimension, yCut: Int) {
        val n = terrain.gridSize
        val packed = terrain.packedHeightAndColor
        val builder = VoxelMeshBuilder(maxQuads = 24000)

        val heights = IntArray(n * n)
        val biomes = IntArray(n * n)
        for (i in 0 until n * n) {
            heights[i] = packed[i * 2].coerceAtMost(yCut)
            biomes[i] = packed[i * 2 + 1]
        }

        val seaLevel = 62
        for (gz in 0 until n) {
            for (gx in 0 until n) {
                val idx = gz * n + gx
                val rawH = packed[idx * 2]
                val h = heights[idx]
                val b = biomes[idx]

                if (dim == McDimension.THE_END && h <= -63) continue

                val isCut = rawH > yCut && dim == McDimension.OVERWORLD && yCut < 68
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
                        isCut -> { topTile = BlockTextureAtlas.T_STONE; sideTile = BlockTextureAtlas.T_STONE; botTile = BlockTextureAtlas.T_STONE }
                        isSnow -> { topTile = BlockTextureAtlas.T_SNOW; sideTile = BlockTextureAtlas.T_DIRT; botTile = BlockTextureAtlas.T_STONE }
                        isDesert -> { topTile = BlockTextureAtlas.T_SAND; sideTile = BlockTextureAtlas.T_SAND; botTile = BlockTextureAtlas.T_STONE }
                        isOcean && h < seaLevel -> { topTile = BlockTextureAtlas.T_SAND; sideTile = BlockTextureAtlas.T_SAND; botTile = BlockTextureAtlas.T_STONE }
                        else -> { topTile = BlockTextureAtlas.T_GRASS_TOP; sideTile = BlockTextureAtlas.T_GRASS_SIDE; botTile = BlockTextureAtlas.T_STONE }
                    }
                }

                val hN = if (gz > 0) heights[(gz - 1) * n + gx] else h - 4
                val hS = if (gz < n - 1) heights[(gz + 1) * n + gx] else h - 4
                val hW = if (gx > 0) heights[gz * n + (gx - 1)] else h - 4
                val hE = if (gx < n - 1) heights[gz * n + (gx + 1)] else h - 4

                // Top block
                builder.addCubeFaces(
                    gx.toFloat(), h.toFloat(), gz.toFloat(),
                    topTile = topTile, sideTile = sideTile, botTile = botTile,
                    drawTop = true, drawBot = false,
                    drawNorth = h > hN, drawSouth = h > hS, drawWest = h > hW, drawEast = h > hE
                )

                // Fill cliff skirt down to lowest neighbor (stone below dirt layer!)
                val minNeighbor = minOf(hN, hS, hW, hE)
                val skirtDepth = (h - minNeighbor).coerceAtMost(14)
                for (d in 1 until skirtDepth) {
                    val yy = h - d
                    val cliffTile = if (d <= 2 && !isCut) BlockTextureAtlas.T_DIRT else BlockTextureAtlas.T_STONE
                    builder.addCubeFaces(
                        gx.toFloat(), yy.toFloat(), gz.toFloat(),
                        topTile = cliffTile, sideTile = cliffTile, botTile = cliffTile,
                        drawTop = false, drawBot = false,
                        drawNorth = yy > hN, drawSouth = yy > hS, drawWest = yy > hW, drawEast = yy > hE
                    )
                }

                // Water plane at sea level in Overworld
                if (dim == McDimension.OVERWORLD && h < seaLevel && yCut >= seaLevel) {
                    builder.addQuad(
                        gx.toFloat(), seaLevel + 0.85f, (gz + 1).toFloat(),
                        (gx + 1).toFloat(), seaLevel + 0.85f, (gz + 1).toFloat(),
                        (gx + 1).toFloat(), seaLevel + 0.85f, gz.toFloat(),
                        gx.toFloat(), seaLevel + 0.85f, gz.toFloat(),
                        BlockTextureAtlas.T_WATER, 0.95f
                    )
                }

                // Deterministic procedural biome trees (skip water, deserts, cuts, edges)
                val treeAllowed = dim == McDimension.OVERWORLD && !isCut && !isOcean && !isDesert &&
                    h >= seaLevel && h + 5 <= yCut && gx in 2 until (n - 2) && gz in 2 until (n - 2)
                if (treeAllowed) {
                    val wx = terrain.centerX + (gx - n / 2) * terrain.blockStep
                    val wz = terrain.centerZ + (gz - n / 2) * terrain.blockStep
                    val th = abs((wx * 73856093) xor (wz * 19349663)) % 23
                    val isForest = b == 4 || b == 5 || b == 27 || b == 29 || b == 30 || b == 132 || b == 21
                    if ((isForest && th == 0) || (!isForest && th == 0 && abs(wx + wz) % 3 == 0)) {
                        val isSpruce = (b == 5 || b == 30 || b == 32)
                        val isBirch = (b == 27 || b == 155)
                        val logT = if (isBirch) BlockTextureAtlas.T_BIRCH_LOG else BlockTextureAtlas.T_OAK_LOG
                        val leafT = when {
                            isSpruce -> BlockTextureAtlas.T_SPRUCE_LEAVES
                            isBirch -> BlockTextureAtlas.T_BIRCH_LEAVES
                            else -> BlockTextureAtlas.T_OAK_LEAVES
                        }
                        // Trunk
                        for (ty in 1..3) {
                            builder.addCubeFaces(
                                gx.toFloat(), (h + ty).toFloat(), gz.toFloat(),
                                logT, logT, logT,
                                false, false, true, true, true, true
                            )
                        }
                        // Canopy
                        val base = h + 3
                        if (isSpruce) {
                            builder.addCubeFaces(gx.toFloat(), (base + 2).toFloat(), gz.toFloat(), leafT, leafT, leafT, true, false, true, true, true, true)
                            for (dz in -1..1) for (dx in -1..1) {
                                builder.addCubeFaces((gx + dx).toFloat(), base.toFloat(), (gz + dz).toFloat(), leafT, leafT, leafT, true, true, dz == -1, dz == 1, dx == -1, dx == 1)
                            }
                            builder.addCubeFaces(gx.toFloat(), (base + 1).toFloat(), (gz - 1).toFloat(), leafT, leafT, leafT, true, false, true, false, true, true)
                            builder.addCubeFaces(gx.toFloat(), (base + 1).toFloat(), (gz + 1).toFloat(), leafT, leafT, leafT, true, false, false, true, true, true)
                            builder.addCubeFaces((gx - 1).toFloat(), (base + 1).toFloat(), gz.toFloat(), leafT, leafT, leafT, true, false, true, true, true, false)
                            builder.addCubeFaces((gx + 1).toFloat(), (base + 1).toFloat(), gz.toFloat(), leafT, leafT, leafT, true, false, true, true, false, true)
                        } else {
                            for (dz in -1..1) for (dx in -1..1) {
                                builder.addCubeFaces((gx + dx).toFloat(), base.toFloat(), (gz + dz).toFloat(), leafT, leafT, leafT, true, true, dz == -1, dz == 1, dx == -1, dx == 1)
                            }
                            builder.addCubeFaces(gx.toFloat(), (base + 1).toFloat(), gz.toFloat(), leafT, leafT, leafT, true, false, true, true, true, true)
                        }
                    }
                }
            }
        }

        meshBuffer = builder.toFloatBuffer()
        meshVertexCount = builder.vertexCount
        pendingMesh = true
    }

    fun handleTap(screenX: Float, screenY: Float) {
        val terrain = terrainData ?: return
        val n = terrain.gridSize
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

        // Raymarch through terrain grid
        var t = 1f
        while (t < 160f) {
            val px = nearW[0] + rx * t
            val py = nearW[1] + ry * t
            val pz = nearW[2] + rz * t
            val gx = floor(px).toInt()
            val gz = floor(pz).toInt()
            if (gx in 0 until n && gz in 0 until n) {
                val h = terrain.packedHeightAndColor[(gz * n + gx) * 2].coerceAtMost(camYLevel)
                if (py <= h + 1f && py >= h - 14f) {
                    val wx = terrain.centerX + (gx - n / 2) * terrain.blockStep
                    val wz = terrain.centerZ + (gz - n / 2) * terrain.blockStep
                    val rawH = terrain.packedHeightAndColor[(gz * n + gx) * 2]
                    val name = when {
                        dimension == McDimension.NETHER -> "Netherrack"
                        dimension == McDimension.THE_END -> "End Stone"
                        rawH > camYLevel && camYLevel < 68 -> "Stone"
                        h < 62 -> "Water"
                        else -> "Grass Block"
                    }
                    onBlockTapped(wx, h, wz, name)
                    return
                }
            }
            t += 0.65f
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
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
            void main() {
                vec4 pos = uMvp * vec4(aPos, 1.0);
                gl_Position = pos;
                vUv = aUv;
                vShade = aShade;
                vDist = pos.w;
            }
        """.trimIndent()

        val fShader = """
            #version 300 es
            precision mediump float;
            in vec2 vUv;
            in float vShade;
            in float vDist;
            uniform sampler2D uTex;
            uniform vec3 uFogColor;
            uniform float uFogStart;
            uniform float uFogEnd;
            out vec4 fragColor;
            void main() {
                vec4 tex = texture(uTex, vUv);
                if (tex.a < 0.1) discard;
                vec3 lit = tex.rgb * vShade;
                float fog = clamp((vDist - uFogStart) / max(1.0, uFogEnd - uFogStart), 0.0, 0.85);
                vec3 finalRgb = mix(lit, uFogColor, fog);
                fragColor = vec4(finalRgb, tex.a);
            }
        """.trimIndent()

        program = compileProgram(vShader, fShader)
        uMvpLoc = GLES30.glGetUniformLocation(program, "uMvp")
        uFogColorLoc = GLES30.glGetUniformLocation(program, "uFogColor")
        uFogStartLoc = GLES30.glGetUniformLocation(program, "uFogStart")
        uFogEndLoc = GLES30.glGetUniformLocation(program, "uFogEnd")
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
        Matrix.perspectiveM(projMatrix, 0, 58f, surfaceW.toFloat() / surfaceH.toFloat(), 0.5f, 240f)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (loadedAtlasVersion != BlockTextureAtlas.atlasVersion) {
            uploadAtlas()
        }

        val fogR: Float
        val fogG: Float
        val fogB: Float
        when (dimension) {
            McDimension.NETHER -> { fogR = 0.32f; fogG = 0.11f; fogB = 0.10f }
            McDimension.THE_END -> { fogR = 0.09f; fogG = 0.07f; fogB = 0.14f }
            McDimension.OVERWORLD -> { fogR = 0.68f; fogG = 0.78f; fogB = 0.87f }
        }
        GLES30.glClearColor(fogR, fogG, fogB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val buf = meshBuffer ?: return
        val count = meshVertexCount
        if (count == 0) return

        val yawRad = Math.toRadians(camYawDeg.toDouble())
        val pitchRad = Math.toRadians(camPitchDeg.toDouble())

        if (flyMode) {
            val eyeX = camCenterX
            val eyeZ = camCenterZ
            val lookX = eyeX + (sin(yawRad) * cos(pitchRad)).toFloat() * 10f
            val lookY = flyEyeY - sin(pitchRad).toFloat() * 10f
            val lookZ = eyeZ - (cos(yawRad) * cos(pitchRad)).toFloat() * 10f
            Matrix.setLookAtM(viewMatrix, 0, eyeX, flyEyeY, eyeZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        } else {
            val targetY = camYLevel.toFloat().coerceIn(54f, 92f)
            val dist = camDistance
            val eyeX = camCenterX + (sin(yawRad) * cos(pitchRad)).toFloat() * dist
            val eyeY = targetY + sin(pitchRad).toFloat() * dist
            val eyeZ = camCenterZ + (cos(yawRad) * cos(pitchRad)).toFloat() * dist
            Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, camCenterX, targetY, camCenterZ, 0f, 1f, 0f)
        }

        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniform3f(uFogColorLoc, fogR, fogG, fogB)
        GLES30.glUniform1f(uFogStartLoc, 28f)
        GLES30.glUniform1f(uFogEndLoc, 92f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glUniform1i(uTexLoc, 0)

        val stride = FLOATS_PER_VERTEX * 4
        buf.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, buf)
        buf.position(3)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, buf)
        buf.position(5)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, buf)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)

        // Draw cyan highlight wireframe around selected 3D block
        val sel = selectedBlock
        val td = terrainData
        if (sel != null && td != null) {
            val gx = ((sel.x - td.centerX) / td.blockStep) + td.gridSize / 2
            val gz = ((sel.z - td.centerZ) / td.blockStep) + td.gridSize / 2
            if (gx in 0 until td.gridSize && gz in 0 until td.gridSize) {
                drawHighlightBox(gx.toFloat(), sel.y.toFloat(), gz.toFloat())
            }
        }
        pendingMesh = false
    }

    private fun drawHighlightBox(x: Float, y: Float, z: Float) {
        val e = 0.04f
        val x0 = x - e; val y0 = y - e; val z0 = z - e
        val x1 = x + 1f + e; val y1 = y + 1f + e; val z1 = z + 1f + e
        val lines = floatArrayOf(
            x0,y0,z0, x1,y0,z0,  x1,y0,z0, x1,y0,z1,  x1,y0,z1, x0,y0,z1,  x0,y0,z1, x0,y0,z0,
            x0,y1,z0, x1,y1,z0,  x1,y1,z0, x1,y1,z1,  x1,y1,z1, x0,y1,z1,  x0,y1,z1, x0,y1,z0,
            x0,y0,z0, x0,y1,z0,  x1,y0,z0, x1,y1,z0,  x1,y0,z1, x1,y1,z1,  x0,y0,z1, x0,y1,z1
        )
        val lb = ByteBuffer.allocateDirect(lines.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        lb.put(lines).position(0)
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(uLineColorLoc, 0.45f, 0.90f, 1.0f, 1.0f)
        GLES30.glLineWidth(5f)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, lb)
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
    yLevel: Int,
    yawDeg: Float,
    pitchDeg: Float,
    distance: Float,
    isFlyMode: Boolean,
    selectedX: Int?,
    selectedY: Int?,
    selectedZ: Int?,
    selectedTitle: String?,
    onDragRotate: (Float, Float) -> Unit,
    onTapBlock: (Int, Int, Int, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val renderer = remember { VoxelGLRenderer(context, onTapBlock) }

    val glView = remember {
        object : GLSurfaceView(context) {
            private var lastX = 0f
            private var lastY = 0f
            private var downX = 0f
            private var downY = 0f
            private var moved = false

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
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - lastX
                        val dy = event.y - lastY
                        lastX = event.x; lastY = event.y
                        if (abs(event.x - downX) > 10f || abs(event.y - downY) > 10f) moved = true
                        onDragRotate(dx * 0.35f, dy * 0.25f)
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            queueEvent { renderer.handleTap(event.x, event.y) }
                        }
                    }
                }
                return true
            }
        }
    }

    DisposableEffect(glView) {
        onDispose { glView.onPause() }
    }

    AndroidView(
        factory = { glView },
        update = {
            renderer.updateState(
                terrain = terrain,
                dim = dimension,
                yLevel = yLevel,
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
        modifier = modifier.fillMaxSize()
    )
}
