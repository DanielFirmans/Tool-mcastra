package app.mctoolha.crp.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream
import kotlin.math.abs

/**
 * 4x4 tile atlas (64x64 px, each tile 16x16 px) used by the OpenGL ES 3.0 voxel renderer.
 * Supports built-in crisp procedural pixel-art textures AND importing a user's own local
 * Minecraft-format Resource Pack .zip (assets/minecraft/textures/block PNG files) 100% offline.
 */
object BlockTextureAtlas {
    const val TILE_PX = 16
    const val GRID = 4
    const val ATLAS_PX = TILE_PX * GRID

    // Atlas tile indices (row * 4 + col)
    const val T_GRASS_TOP = 0
    const val T_GRASS_SIDE = 1
    const val T_DIRT = 2
    const val T_STONE = 3
    const val T_SAND = 4
    const val T_SNOW = 5
    const val T_WATER = 6
    const val T_OAK_LOG = 7
    const val T_OAK_LEAVES = 8
    const val T_SPRUCE_LEAVES = 9
    const val T_BIRCH_LOG = 10
    const val T_BIRCH_LEAVES = 11
    const val T_NETHERRACK = 12
    const val T_CRIMSON = 13
    const val T_WARPED = 14
    const val T_END_STONE = 15

    private val tileToZipNames = mapOf(
        T_GRASS_TOP to listOf("grass_block_top.png", "grass_top.png"),
        T_GRASS_SIDE to listOf("grass_block_side.png", "grass_side.png"),
        T_DIRT to listOf("dirt.png"),
        T_STONE to listOf("stone.png"),
        T_SAND to listOf("sand.png"),
        T_SNOW to listOf("snow.png"),
        T_WATER to listOf("water_still.png"),
        T_OAK_LOG to listOf("oak_log.png", "log_oak.png"),
        T_OAK_LEAVES to listOf("oak_leaves.png", "leaves_oak.png"),
        T_SPRUCE_LEAVES to listOf("spruce_leaves.png", "leaves_spruce.png"),
        T_BIRCH_LOG to listOf("birch_log.png", "log_birch.png"),
        T_BIRCH_LEAVES to listOf("birch_leaves.png", "leaves_birch.png"),
        T_NETHERRACK to listOf("netherrack.png"),
        T_CRIMSON to listOf("crimson_nylium.png"),
        T_WARPED to listOf("warped_nylium.png"),
        T_END_STONE to listOf("end_stone.png")
    )

    private const val CUSTOM_PACK_FILE = "custom_resource_pack.zip"

    @Volatile
    private var cachedAtlas: Bitmap? = null

    @Volatile
    var atlasVersion: Int = 1
        private set

    fun hasCustomPack(context: Context): Boolean = File(context.filesDir, CUSTOM_PACK_FILE).exists()

    fun clearCustomPack(context: Context) {
        val f = File(context.filesDir, CUSTOM_PACK_FILE)
        if (f.exists()) f.delete()
        cachedAtlas = null
        atlasVersion++
    }

    fun importResourcePackZip(context: Context, uri: Uri): Int {
        val dest = File(context.filesDir, CUSTOM_PACK_FILE)
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: return 0

        val built = buildAtlas(context)
        if (built.second == 0) {
            if (dest.exists()) dest.delete()
            return 0
        }
        cachedAtlas = built.first
        atlasVersion++
        return built.second
    }

    fun getAtlasBitmap(context: Context): Bitmap {
        cachedAtlas?.let { return it }
        val built = buildAtlas(context).first
        cachedAtlas = built
        return built
    }

    private fun buildAtlas(context: Context): Pair<Bitmap, Int> {
        val atlas = Bitmap.createBitmap(ATLAS_PX, ATLAS_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }

        // 1. Fill all 16 slots with crisp procedural pixel-art defaults
        for (idx in 0 until 16) {
            val col = idx % GRID
            val row = idx / GRID
            val tile = createProceduralTile(idx)
            canvas.drawBitmap(tile, col * TILE_PX.toFloat(), row * TILE_PX.toFloat(), paint)
            tile.recycle()
        }

        // 2. Overlay any matching PNGs from the user's imported .zip resource pack
        var matched = 0
        val packFile = File(context.filesDir, CUSTOM_PACK_FILE)
        if (packFile.exists()) {
            runCatching {
                ZipInputStream(FileInputStream(packFile)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name.substringAfterLast('/')
                        if (!entry.isDirectory && entry.name.contains("textures/block", ignoreCase = true) && name.endsWith(".png", ignoreCase = true)) {
                            val match = tileToZipNames.entries.firstOrNull { (_, names) ->
                                names.any { it.equals(name, ignoreCase = true) }
                            }
                            if (match != null) {
                                if (entry.size > 8L * 1024L * 1024L) {
                                    zis.closeEntry()
                                    entry = zis.nextEntry
                                    continue
                                }
                                val bytes = zis.readBytes()
                                if (bytes.size > 8 * 1024 * 1024) {
                                    zis.closeEntry()
                                    entry = zis.nextEntry
                                    continue
                                }
                                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                if (decoded != null) {
                                    val col = match.key % GRID
                                    val row = match.key / GRID
                                    val srcSize = decoded.width.coerceAtMost(decoded.height)
                                    val srcRect = Rect(0, 0, srcSize, srcSize)
                                    val dstRect = Rect(col * TILE_PX, row * TILE_PX, (col + 1) * TILE_PX, (row + 1) * TILE_PX)
                                    val tintColor = when (match.key) {
                                        T_GRASS_TOP -> 0xFF79C05A.toInt()
                                        T_OAK_LEAVES -> 0xFF5FA842.toInt()
                                        T_SPRUCE_LEAVES -> 0xFF4F8766.toInt()
                                        T_BIRCH_LEAVES -> 0xFF80A755.toInt()
                                        T_WATER -> 0xFF3F76E4.toInt()
                                        else -> 0
                                    }
                                    val tilePaint = if (tintColor != 0 && isMostlyGrayscale(decoded)) {
                                        Paint(paint).apply {
                                            colorFilter = android.graphics.PorterDuffColorFilter(tintColor, android.graphics.PorterDuff.Mode.MULTIPLY)
                                        }
                                    } else paint
                                    canvas.drawBitmap(decoded, srcRect, dstRect, tilePaint)
                                    decoded.recycle()
                                    matched++
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        }
        return atlas to matched
    }

    private fun isMostlyGrayscale(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height.coerceAtMost(w)
        var checked = 0
        var grayCount = 0
        val step = (w / 6).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val c = bmp.getPixel(x, y)
                val a = (c ushr 24) and 0xFF
                if (a > 128) {
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    if (abs(r - g) < 12 && abs(g - b) < 12) grayCount++
                    checked++
                }
                x += step
            }
            y += step
        }
        return checked > 0 && (grayCount.toFloat() / checked) > 0.7f
    }

    private fun hash(x: Int, y: Int, seed: Int): Int {
        var n = x * 374761393 + y * 668265263 + seed * 1442695041
        n = (n xor (n shr 13)) * 1274126177
        return abs(n xor (n shr 16))
    }

    private fun shade(base: Int, delta: Int): Int {
        val a = (base ushr 24) and 0xFF
        val r = (((base ushr 16) and 0xFF) + delta).coerceIn(0, 255)
        val g = (((base ushr 8) and 0xFF) + delta).coerceIn(0, 255)
        val b = ((base and 0xFF) + delta).coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun createProceduralTile(idx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(TILE_PX, TILE_PX, Bitmap.Config.ARGB_8888)
        for (y in 0 until TILE_PX) {
            for (x in 0 until TILE_PX) {
                val h = hash(x, y, idx + 11) % 32 - 16
                val color = when (idx) {
                    T_GRASS_TOP -> shade(0xFF5FA344.toInt(), h)
                    T_GRASS_SIDE -> {
                        val edge = 3 + (hash(x, 0, 77) % 3)
                        if (y < edge) shade(0xFF5FA344.toInt(), h / 2)
                        else shade(0xFF835B3A.toInt(), h)
                    }
                    T_DIRT -> shade(0xFF835B3A.toInt(), h)
                    T_STONE -> {
                        val band = if ((hash(x / 2, y, 5) % 5) == 0) -14 else 0
                        shade(0xFF80848A.toInt(), h / 2 + band)
                    }
                    T_SAND -> shade(0xFFE0D18D.toInt(), h / 2)
                    T_SNOW -> shade(0xFFEDF3F6.toInt(), h / 4)
                    T_WATER -> {
                        val ripple = ((x + y * 2) % 6 == 0)
                        shade(if (ripple) 0xFFECF6FF.toInt() else 0xFFD0E6F8.toInt(), h / 3)
                    }
                    T_OAK_LOG -> {
                        val bark = if (x % 3 == 0) -14 else 6
                        shade(0xFF6B5032.toInt(), bark + h / 3)
                    }
                    T_OAK_LEAVES -> {
                        if (hash(x, y, 91) % 9 == 0) shade(0xFF28591F.toInt(), 0)
                        else shade(0xFF3E7D2B.toInt(), h)
                    }
                    T_SPRUCE_LEAVES -> {
                        if (hash(x, y, 99) % 8 == 0) shade(0xFF1E3E30.toInt(), 0)
                        else shade(0xFF315E48.toInt(), h)
                    }
                    T_BIRCH_LOG -> {
                        val mark = (hash(x / 3, y, 17) % 9 == 0)
                        if (mark) 0xFF3E3B37.toInt() else shade(0xFFDEDCD3.toInt(), h / 4)
                    }
                    T_BIRCH_LEAVES -> shade(0xFF69A14B.toInt(), h)
                    T_NETHERRACK -> shade(0xFF70302C.toInt(), h)
                    T_CRIMSON -> if (y < 4) shade(0xFFA8292B.toInt(), h) else shade(0xFF70302C.toInt(), h)
                    T_WARPED -> if (y < 4) shade(0xFF2E8577.toInt(), h) else shade(0xFF70302C.toInt(), h)
                    T_END_STONE -> shade(0xFFE0DBA4.toInt(), h / 2)
                    else -> shade(0xFF80848A.toInt(), h)
                }
                bmp.setPixel(x, y, color)
            }
        }
        return bmp
    }
}
