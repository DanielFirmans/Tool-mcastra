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
 * 8x8 tile atlas (128x128 px, each tile 16x16 px, 64 slots) used by the OpenGL ES 3.0 voxel renderer.
 * Supports rich procedural pixel-art defaults AND importing a user's own local Minecraft-format
 * Resource Pack .zip (e.g. Pixel Perfection Legacy / Mojang pack) 100% offline.
 * Tracks customTileFlags so imported pre-tinted PNGs are never double-tinted by vertex colors.
 */
object BlockTextureAtlas {
    const val TILE_PX = 16
    const val GRID = 8
    const val ATLAS_PX = TILE_PX * GRID

    // Row 0 — Core terrain
    const val T_GRASS_TOP = 0
    const val T_GRASS_SIDE = 1
    const val T_DIRT = 2
    const val T_COARSE_DIRT = 3
    const val T_PODZOL_TOP = 4
    const val T_PODZOL_SIDE = 5
    const val T_GRAVEL = 6
    const val T_STONE = 7

    // Row 1 — Deep / coastal / desert / badlands
    const val T_DEEPSLATE = 8
    const val T_BEDROCK = 9
    const val T_SAND = 10
    const val T_RED_SAND = 11
    const val T_SANDSTONE = 12
    const val T_TERRACOTTA = 13
    const val T_TERRACOTTA_ORANGE = 14
    const val T_TERRACOTTA_WHITE = 15

    // Row 2 — Snow / ice / swamp / fluids
    const val T_CLAY = 16
    const val T_SNOW = 17
    const val T_ICE = 18
    const val T_PACKED_ICE = 19
    const val T_MYCELIUM_TOP = 20
    const val T_MUD = 21
    const val T_WATER = 22
    const val T_LAVA = 23

    // Row 3 — Woods & leaves
    const val T_OAK_LOG = 24
    const val T_OAK_LEAVES = 25
    const val T_SPRUCE_LOG = 26
    const val T_SPRUCE_LEAVES = 27
    const val T_BIRCH_LOG = 28
    const val T_BIRCH_LEAVES = 29
    const val T_DARK_OAK_LOG = 30
    const val T_DARK_OAK_LEAVES = 31

    // Row 4 — Exotic woods & cactus
    const val T_ACACIA_LOG = 32
    const val T_ACACIA_LEAVES = 33
    const val T_JUNGLE_LOG = 34
    const val T_JUNGLE_LEAVES = 35
    const val T_CHERRY_LOG = 36
    const val T_CHERRY_LEAVES = 37
    const val T_MANGROVE_LOG = 38
    const val T_MANGROVE_LEAVES = 39

    // Row 5 — Pale oak + flora cross-quads
    const val T_PALE_OAK_LOG = 40
    const val T_PALE_OAK_LEAVES = 41
    const val T_CACTUS = 42
    const val T_SHORT_GRASS = 43
    const val T_FERN = 44
    const val T_POPPY = 45
    const val T_DANDELION = 46
    const val T_PUMPKIN = 47

    // Row 6 — Underwater flora + Nether
    const val T_KELP = 48
    const val T_SEAGRASS = 49
    const val T_SUGAR_CANE = 50
    const val T_NETHERRACK = 51
    const val T_CRIMSON = 52
    const val T_WARPED = 53
    const val T_SOUL_SAND = 54
    const val T_BASALT = 55

    // Row 7 — Nether/End/Cave/Beacon
    const val T_MAGMA = 56
    const val T_OBSIDIAN = 57
    const val T_GLOWSTONE = 58
    const val T_END_STONE = 59
    const val T_MOSS = 60
    const val T_DRIPSTONE = 61
    const val T_SCULK = 62
    const val T_WHITE = 63

    private val tileToZipNames = mapOf(
        T_GRASS_TOP to listOf("grass_block_top.png", "grass_top.png"),
        T_GRASS_SIDE to listOf("grass_block_side.png", "grass_side.png"),
        T_DIRT to listOf("dirt.png"),
        T_COARSE_DIRT to listOf("coarse_dirt.png"),
        T_PODZOL_TOP to listOf("podzol_top.png"),
        T_PODZOL_SIDE to listOf("podzol_side.png"),
        T_GRAVEL to listOf("gravel.png"),
        T_STONE to listOf("stone.png"),
        T_DEEPSLATE to listOf("deepslate.png"),
        T_BEDROCK to listOf("bedrock.png"),
        T_SAND to listOf("sand.png"),
        T_RED_SAND to listOf("red_sand.png"),
        T_SANDSTONE to listOf("sandstone.png"),
        T_TERRACOTTA to listOf("terracotta.png"),
        T_TERRACOTTA_ORANGE to listOf("orange_terracotta.png"),
        T_TERRACOTTA_WHITE to listOf("white_terracotta.png"),
        T_CLAY to listOf("clay.png"),
        T_SNOW to listOf("snow.png"),
        T_ICE to listOf("ice.png"),
        T_PACKED_ICE to listOf("packed_ice.png"),
        T_MYCELIUM_TOP to listOf("mycelium_top.png"),
        T_MUD to listOf("mud.png"),
        T_WATER to listOf("water_still.png"),
        T_LAVA to listOf("lava_still.png"),
        T_OAK_LOG to listOf("oak_log.png", "log_oak.png"),
        T_OAK_LEAVES to listOf("oak_leaves.png", "leaves_oak.png"),
        T_SPRUCE_LOG to listOf("spruce_log.png", "log_spruce.png"),
        T_SPRUCE_LEAVES to listOf("spruce_leaves.png", "leaves_spruce.png"),
        T_BIRCH_LOG to listOf("birch_log.png", "log_birch.png"),
        T_BIRCH_LEAVES to listOf("birch_leaves.png", "leaves_birch.png"),
        T_DARK_OAK_LOG to listOf("dark_oak_log.png"),
        T_DARK_OAK_LEAVES to listOf("dark_oak_leaves.png"),
        T_ACACIA_LOG to listOf("acacia_log.png"),
        T_ACACIA_LEAVES to listOf("acacia_leaves.png"),
        T_JUNGLE_LOG to listOf("jungle_log.png"),
        T_JUNGLE_LEAVES to listOf("jungle_leaves.png"),
        T_CHERRY_LOG to listOf("cherry_log.png"),
        T_CHERRY_LEAVES to listOf("cherry_leaves.png"),
        T_MANGROVE_LOG to listOf("mangrove_log.png"),
        T_MANGROVE_LEAVES to listOf("mangrove_leaves.png"),
        T_PALE_OAK_LOG to listOf("pale_oak_log.png"),
        T_PALE_OAK_LEAVES to listOf("pale_oak_leaves.png"),
        T_CACTUS to listOf("cactus_side.png"),
        T_SHORT_GRASS to listOf("short_grass.png", "grass.png"),
        T_FERN to listOf("fern.png"),
        T_POPPY to listOf("poppy.png"),
        T_DANDELION to listOf("dandelion.png"),
        T_PUMPKIN to listOf("pumpkin_side.png"),
        T_KELP to listOf("kelp.png", "kelp_plant.png"),
        T_SEAGRASS to listOf("seagrass.png"),
        T_SUGAR_CANE to listOf("sugar_cane.png"),
        T_NETHERRACK to listOf("netherrack.png"),
        T_CRIMSON to listOf("crimson_nylium.png"),
        T_WARPED to listOf("warped_nylium.png"),
        T_SOUL_SAND to listOf("soul_sand.png"),
        T_BASALT to listOf("basalt_side.png"),
        T_MAGMA to listOf("magma.png"),
        T_OBSIDIAN to listOf("obsidian.png"),
        T_GLOWSTONE to listOf("glowstone.png"),
        T_END_STONE to listOf("end_stone.png"),
        T_MOSS to listOf("moss_block.png"),
        T_DRIPSTONE to listOf("dripstone_block.png"),
        T_SCULK to listOf("sculk.png")
    )

    private const val CUSTOM_PACK_FILE = "custom_resource_pack.zip"

    @Volatile
    private var cachedAtlas: Bitmap? = null

    @Volatile
    var customTileMask: Long = 0L
        private set

    @Volatile
    var atlasVersion: Int = 1
        private set

    fun isCustomTile(tileIdx: Int): Boolean = tileIdx in 0..63 && (customTileMask and (1L shl tileIdx)) != 0L

    fun hasCustomPack(context: Context): Boolean = File(context.filesDir, CUSTOM_PACK_FILE).exists()

    fun clearCustomPack(context: Context) {
        val f = File(context.filesDir, CUSTOM_PACK_FILE)
        if (f.exists()) f.delete()
        cachedAtlas = null
        customTileMask = 0L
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
        customTileMask = built.third
        atlasVersion++
        return built.second
    }

    fun getAtlasBitmap(context: Context): Bitmap {
        cachedAtlas?.let { return it }
        val built = buildAtlas(context)
        cachedAtlas = built.first
        customTileMask = built.third
        return built.first
    }

    private fun buildAtlas(context: Context): Triple<Bitmap, Int, Long> {
        val atlas = Bitmap.createBitmap(ATLAS_PX, ATLAS_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }

        for (idx in 0 until 64) {
            val col = idx % GRID
            val row = idx / GRID
            val tile = createProceduralTile(idx)
            canvas.drawBitmap(tile, col * TILE_PX.toFloat(), row * TILE_PX.toFloat(), paint)
            tile.recycle()
        }

        var matched = 0
        var mask = 0L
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
                            if (match != null && (entry.size < 0L || entry.size <= 8L * 1024L * 1024L)) {
                                val maxBytes = 8 * 1024 * 1024
                                val baos = java.io.ByteArrayOutputStream()
                                val tmp = ByteArray(8192)
                                var tooBig = false
                                while (true) {
                                    val n = zis.read(tmp)
                                    if (n <= 0) break
                                    if (baos.size() + n > maxBytes) {
                                        tooBig = true
                                        break
                                    }
                                    baos.write(tmp, 0, n)
                                }
                                if (!tooBig) {
                                    val bytes = baos.toByteArray()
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
                                            T_DARK_OAK_LEAVES -> 0xFF497D33.toInt()
                                            T_ACACIA_LEAVES -> 0xFF829E42.toInt()
                                            T_JUNGLE_LEAVES -> 0xFF52A82F.toInt()
                                            T_MANGROVE_LEAVES -> 0xFF6B8C3B.toInt()
                                            T_SHORT_GRASS, T_FERN -> 0xFF63A845.toInt()
                                            T_WATER -> 0xFF3F86E4.toInt()
                                            else -> 0
                                        }
                                        val tilePaint = if (tintColor != 0 && isMostlyGrayscale(decoded)) {
                                            Paint(paint).apply {
                                                colorFilter = android.graphics.PorterDuffColorFilter(tintColor, android.graphics.PorterDuff.Mode.MULTIPLY)
                                            }
                                        } else paint
                                        // Clear slot before drawing so alpha cutouts stay crisp
                                        val clearP = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
                                        canvas.drawRect(dstRect, clearP)
                                        canvas.drawBitmap(decoded, srcRect, dstRect, tilePaint)
                                        decoded.recycle()
                                        val bit = 1L shl match.key
                                        if ((mask and bit) == 0L) matched++
                                        mask = mask or bit
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        }
        return Triple(atlas, matched, mask)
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
                if (((c ushr 24) and 0xFF) > 128) {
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
                val h = hash(x, y, idx + 11) % 30 - 15
                val color = when (idx) {
                    T_GRASS_TOP -> shade(0xFF6BA649.toInt(), h)
                    T_GRASS_SIDE -> {
                        val edge = 3 + (hash(x, 0, 77) % 3)
                        if (y < edge) shade(0xFF6BA649.toInt(), h / 2) else shade(0xFF835B3A.toInt(), h)
                    }
                    T_DIRT -> shade(0xFF835B3A.toInt(), h)
                    T_COARSE_DIRT -> if (hash(x, y, 23) % 5 == 0) shade(0xFF6C6A68.toInt(), h / 2) else shade(0xFF704B2E.toInt(), h)
                    T_PODZOL_TOP -> if (hash(x, y, 31) % 4 == 0) shade(0xFF5A371E.toInt(), h / 2) else shade(0xFF7A4E2A.toInt(), h)
                    T_PODZOL_SIDE -> {
                        val edge = 2 + (hash(x, 0, 41) % 3)
                        if (y < edge) shade(0xFF7A4E2A.toInt(), h / 2) else shade(0xFF835B3A.toInt(), h)
                    }
                    T_GRAVEL -> shade(if (hash(x, y, 19) % 3 == 0) 0xFF767375.toInt() else 0xFF938D8E.toInt(), h)
                    T_STONE -> shade(0xFF82868C.toInt(), h / 2 + if ((hash(x / 2, y, 5) % 5) == 0) -14 else 0)
                    T_DEEPSLATE -> shade(0xFF4C4F57.toInt(), h / 2 + if (y % 4 == 0) -10 else 0)
                    T_BEDROCK -> shade(if (hash(x, y, 7) % 2 == 0) 0xFF28282B.toInt() else 0xFF59595E.toInt(), h / 3)
                    T_SAND -> shade(0xFFE0D18D.toInt(), h / 2)
                    T_RED_SAND -> shade(0xFFBE662C.toInt(), h / 2)
                    T_SANDSTONE -> shade(0xFFD8C68A.toInt(), h / 3 + if (y == 2 || y == 13) -16 else 0)
                    T_TERRACOTTA -> shade(0xFF985E43.toInt(), h / 2)
                    T_TERRACOTTA_ORANGE -> shade(0xFFA25429.toInt(), h / 2)
                    T_TERRACOTTA_WHITE -> shade(0xFFD2B2A0.toInt(), h / 2)
                    T_CLAY -> shade(0xFF9FA7B3.toInt(), h / 2)
                    T_SNOW -> shade(0xFFECF3F7.toInt(), h / 4)
                    T_ICE -> shade(0xCC95C8F5.toInt(), h / 3)
                    T_PACKED_ICE -> shade(0xFF8DB4E8.toInt(), h / 2)
                    T_MYCELIUM_TOP -> shade(0xFF6F636B.toInt(), h)
                    T_MUD -> shade(0xFF3C383B.toInt(), h / 2)
                    T_WATER -> shade(if ((x + y * 2) % 6 == 0) 0xFFECF7FF.toInt() else 0xFFCFE8FA.toInt(), h / 3)
                    T_LAVA -> shade(if ((x * 2 + y) % 5 == 0) 0xFFFFB533.toInt() else 0xFFDE5712.toInt(), h)
                    T_OAK_LOG -> shade(0xFF6B5032.toInt(), (if (x % 3 == 0) -14 else 6) + h / 3)
                    T_OAK_LEAVES -> if (hash(x, y, 91) % 7 == 0) 0x00000000 else shade(0xFF3E7D2B.toInt(), h)
                    T_SPRUCE_LOG -> shade(0xFF3C2816.toInt(), (if (x % 3 == 0) -10 else 5) + h / 3)
                    T_SPRUCE_LEAVES -> if (hash(x, y, 99) % 7 == 0) 0x00000000 else shade(0xFF2D5944.toInt(), h)
                    T_BIRCH_LOG -> if (hash(x / 3, y, 17) % 9 == 0) 0xFF3B3834.toInt() else shade(0xFFDEDCD3.toInt(), h / 4)
                    T_BIRCH_LEAVES -> if (hash(x, y, 61) % 7 == 0) 0x00000000 else shade(0xFF69A14B.toInt(), h)
                    T_DARK_OAK_LOG -> shade(0xFF362414.toInt(), (if (x % 3 == 0) -9 else 5) + h / 3)
                    T_DARK_OAK_LEAVES -> if (hash(x, y, 63) % 7 == 0) 0x00000000 else shade(0xFF2C5A1D.toInt(), h)
                    T_ACACIA_LOG -> shade(0xFF676158.toInt(), (if (x % 3 == 0) -10 else 6) + h / 3)
                    T_ACACIA_LEAVES -> if (hash(x, y, 67) % 7 == 0) 0x00000000 else shade(0xFF6D8C32.toInt(), h)
                    T_JUNGLE_LOG -> shade(0xFF574421.toInt(), (if (y % 4 == 0) -8 else 5) + h / 3)
                    T_JUNGLE_LEAVES -> if (hash(x, y, 71) % 7 == 0) 0x00000000 else shade(0xFF398C22.toInt(), h)
                    T_CHERRY_LOG -> shade(0xFF3B2229.toInt(), (if (y % 5 == 0) -8 else 6) + h / 3)
                    T_CHERRY_LEAVES -> if (hash(x, y, 73) % 7 == 0) 0x00000000 else shade(0xFFF3A7CA.toInt(), h / 2)
                    T_MANGROVE_LOG -> shade(0xFF563B32.toInt(), (if (x % 3 == 0) -12 else 5) + h / 3)
                    T_MANGROVE_LEAVES -> if (hash(x, y, 79) % 7 == 0) 0x00000000 else shade(0xFF557D2C.toInt(), h)
                    T_PALE_OAK_LOG -> shade(0xFF585350.toInt(), (if (x % 3 == 0) -10 else 5) + h / 3)
                    T_PALE_OAK_LEAVES -> if (hash(x, y, 83) % 7 == 0) 0x00000000 else shade(0xFF7D857B.toInt(), h / 2)
                    T_CACTUS -> shade(if (x % 4 == 0) 0xFF396923.toInt() else 0xFF568D37.toInt(), h / 2)
                    T_SHORT_GRASS -> {
                        val blade = (y > 4 && (x % 3 == 1 || (y > 9 && x % 2 == 0)))
                        if (blade && hash(x, y, 13) % 4 != 0) shade(0xFF5A9C3A.toInt(), h) else 0x00000000
                    }
                    T_FERN -> {
                        val dx = abs(x - 8)
                        val frond = y > 2 && ((y % 3 == 0 && dx <= (16 - y) / 2 + 2) || dx <= 1)
                        if (frond) shade(0xFF3F7D43.toInt(), h) else 0x00000000
                    }
                    T_POPPY -> {
                        if (y in 4..8 && x in 6..10 && (x - 8) * (x - 8) + (y - 6) * (y - 6) <= 5) 0xFFE6392E.toInt()
                        else if (y > 8 && x in 7..8) 0xFF3C8C2E.toInt()
                        else 0x00000000
                    }
                    T_DANDELION -> {
                        if (y in 5..8 && x in 6..10) 0xFFF5D431.toInt()
                        else if (y > 8 && x in 7..8) 0xFF479434.toInt()
                        else 0x00000000
                    }
                    T_PUMPKIN -> shade(if (x % 4 == 0) 0xFFB05818.toInt() else 0xFFD97925.toInt(), h / 2)
                    T_KELP -> {
                        val wavy = x in (5 + (y % 4) / 2)..(10 + (y % 4) / 2)
                        val leaf = (y % 3 != 0 || abs(x - 8) <= 1)
                        if (wavy && leaf) shade(0xFF4C8D31.toInt(), h) else 0x00000000
                    }
                    T_SEAGRASS -> {
                        val blade = y > 5 && (x == 4 || x == 7 || x == 10 || x == 12 || (y > 10 && x % 2 == 0))
                        if (blade) shade(0xFF4BA84D.toInt(), h) else 0x00000000
                    }
                    T_SUGAR_CANE -> {
                        val stalk = (x in 3..5 || x in 7..9 || x in 11..13) && (y % 5 != 0 || abs(x - 8) < 5)
                        if (stalk) shade(0xFF7CB852.toInt(), h / 2) else 0x00000000
                    }
                    T_NETHERRACK -> shade(0xFF70302C.toInt(), h)
                    T_CRIMSON -> if (y < 4) shade(0xFFA8292B.toInt(), h) else shade(0xFF70302C.toInt(), h)
                    T_WARPED -> if (y < 4) shade(0xFF2E8577.toInt(), h) else shade(0xFF70302C.toInt(), h)
                    T_SOUL_SAND -> shade(0xFF523C30.toInt(), h)
                    T_BASALT -> shade(if (x % 4 == 0) 0xFF393A40.toInt() else 0xFF52535A.toInt(), h / 2)
                    T_MAGMA -> shade(if (hash(x, y, 57) % 4 == 0) 0xFFFF8C1A.toInt() else 0xFF3A1E1C.toInt(), h / 2)
                    T_OBSIDIAN -> shade(0xFF1A1228.toInt(), h / 2)
                    T_GLOWSTONE -> shade(0xFFE9BA5C.toInt(), h)
                    T_END_STONE -> shade(0xFFE0DBA4.toInt(), h / 2)
                    T_MOSS -> shade(0xFF597D2E.toInt(), h)
                    T_DRIPSTONE -> shade(0xFF8A6E59.toInt(), h)
                    T_SCULK -> shade(if (hash(x, y, 62) % 7 == 0) 0xFF29C7C3.toInt() else 0xFF0C2029.toInt(), h / 3)
                    T_WHITE -> 0xFFFFFFFF.toInt()
                    else -> shade(0xFF80848A.toInt(), h)
                }
                bmp.setPixel(x, y, color)
            }
        }
        return bmp
    }
}
