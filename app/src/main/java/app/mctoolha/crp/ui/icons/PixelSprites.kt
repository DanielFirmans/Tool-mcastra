package app.mctoolha.crp.ui.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * Generates crisp 32x32 pixel-art ImageBitmaps rendered with FilterQuality.None
 * (nearest-neighbor) so structure and loot icons stay razor-sharp on any DPI screen.
 */
object PixelSprites {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

    fun get(key: String): ImageBitmap = cache.getOrPut(key) { buildSprite(key).asImageBitmap() }

    private fun buildSprite(key: String): Bitmap {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        fun r(x: Int, y: Int, w: Int, h: Int, color: Long) {
            p.color = color.toInt()
            c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), p)
        }

        when (key) {
            "village" -> {
                r(3, 12, 26, 17, 0xFF2B1C12)
                r(5, 14, 22, 13, 0xFFD9C08C)
                r(5, 14, 10, 13, 0xFFEBD4A4)
                r(2, 10, 28, 5, 0xFF4A2E1A)
                r(5, 6, 22, 5, 0xFF6B4426)
                r(9, 3, 14, 4, 0xFF875934)
                r(7, 17, 5, 5, 0xFF1F2B33); r(8, 18, 3, 3, 0xFFF7D66D)
                r(20, 17, 5, 5, 0xFF1F2B33); r(21, 18, 3, 3, 0xFFF7D66D)
                r(13, 19, 6, 8, 0xFF5C3A21); r(14, 20, 4, 7, 0xFF7D502E)
            }
            "stronghold" -> {
                r(2, 2, 28, 28, 0xFF1A2421)
                r(4, 4, 24, 24, 0xFF5B7A6D)
                r(6, 6, 20, 20, 0xFF243B34)
                r(9, 9, 14, 14, 0xFF0A1412)
                r(11, 11, 10, 10, 0xFF1CA384)
                r(13, 13, 6, 6, 0xFF5EF2C8)
                r(15, 14, 2, 4, 0xFF09211B)
            }
            "ancient" -> {
                r(2, 4, 28, 24, 0xFF0A1216)
                r(4, 6, 24, 20, 0xFF203A42)
                r(6, 8, 20, 16, 0xFF0E1B22)
                r(7, 9, 18, 14, 0xFF18606B)
                r(9, 11, 14, 10, 0xFF22A8B0)
                r(11, 13, 10, 6, 0xFF5DF2ED)
                r(13, 14, 6, 4, 0xFFC4FFFC)
                r(2, 22, 28, 6, 0xFF0D2226)
                r(4, 23, 24, 4, 0xFF6BB8BA)
            }
            "trial" -> {
                r(10, 2, 12, 11, 0xFF29140A)
                r(12, 4, 8, 7, 0xFFC96F3C)
                r(13, 5, 6, 5, 0xFF4BA8A8)
                r(14, 6, 4, 3, 0xFF8FF0E6)
                r(13, 12, 6, 17, 0xFF29140A)
                r(14, 13, 4, 15, 0xFFC96F3C)
                r(14, 13, 2, 15, 0xFFE89A67)
                r(18, 19, 6, 4, 0xFF29140A); r(18, 20, 5, 2, 0xFFC96F3C)
                r(18, 24, 5, 5, 0xFF29140A); r(18, 25, 4, 3, 0xFFE89A67)
            }
            "mansion" -> {
                r(2, 6, 28, 22, 0xFF1F140E)
                r(4, 4, 24, 5, 0xFF3B2518)
                r(6, 2, 20, 3, 0xFF523624)
                r(4, 9, 24, 17, 0xFF593C28)
                r(6, 13, 6, 5, 0xFF1A1A1A); r(7, 14, 4, 3, 0xFFDDF0FA)
                r(20, 13, 6, 5, 0xFF1A1A1A); r(21, 14, 4, 3, 0xFFDDF0FA)
                r(11, 20, 10, 6, 0xFF7D7D7D); r(14, 22, 4, 3, 0xFFD94141)
            }
            "monument" -> {
                r(2, 18, 28, 10, 0xFF123836); r(4, 19, 24, 8, 0xFF2F8F88)
                r(6, 12, 20, 7, 0xFF184744); r(7, 13, 18, 5, 0xFF4EC2B8)
                r(10, 6, 12, 7, 0xFF1C5450); r(11, 7, 10, 5, 0xFF7FE8DC)
                r(13, 20, 6, 7, 0xFF123836); r(14, 21, 4, 6, 0xFFF2E27D)
            }
            "outpost" -> {
                r(6, 2, 20, 8, 0xFF2B1D14); r(7, 3, 18, 6, 0xFF4D3526)
                r(8, 10, 16, 18, 0xFF3B3126); r(9, 11, 14, 16, 0xFF8C7A60)
                r(11, 14, 3, 4, 0xFF1E1813); r(18, 14, 3, 4, 0xFF1E1813)
                r(13, 21, 6, 6, 0xFF2E231B)
            }
            "mineshaft" -> {
                r(4, 14, 24, 12, 0xFF1E2429); r(5, 15, 22, 10, 0xFF6F7A82)
                r(6, 16, 10, 8, 0xFF9AA6B0)
                r(7, 8, 18, 8, 0xFF3D2614); r(8, 9, 16, 6, 0xFF9C6A3B)
                r(6, 26, 6, 4, 0xFF262D33); r(20, 26, 6, 4, 0xFF262D33)
            }
            "temple", "desert_well" -> {
                r(2, 10, 28, 18, 0xFF473820); r(4, 12, 24, 14, 0xFFDEC88D)
                r(4, 5, 7, 7, 0xFF473820); r(5, 6, 5, 5, 0xFFCBB272)
                r(21, 5, 7, 7, 0xFF473820); r(22, 6, 5, 5, 0xFFCBB272)
                r(11, 14, 10, 6, 0xFFE68A2E); r(13, 20, 6, 6, 0xFF2B4D7E)
            }
            "jungle_temple" -> {
                r(3, 8, 26, 20, 0xFF233022); r(5, 10, 22, 16, 0xFF5D6B59)
                r(7, 12, 6, 6, 0xFF4B8A3E); r(19, 14, 6, 5, 0xFF4B8A3E)
                r(12, 18, 8, 8, 0xFF1F241F)
            }
            "witch_hut" -> {
                r(6, 2, 20, 6, 0xFF221A2B); r(4, 8, 24, 4, 0xFF3E294D)
                r(6, 12, 20, 14, 0xFF4A3628); r(8, 14, 16, 10, 0xFF6B503B)
                r(10, 16, 5, 5, 0xFF7D2E9C); r(17, 16, 5, 5, 0xFF3EBA5A)
                r(6, 26, 4, 4, 0xFF38271B); r(22, 26, 4, 4, 0xFF38271B)
            }
            "geode" -> {
                r(4, 4, 24, 24, 0xFF242429); r(6, 6, 20, 20, 0xFFDBD8CF)
                r(9, 9, 14, 14, 0xFF7A3FB8); r(11, 11, 10, 10, 0xFFB577F2)
                r(13, 13, 6, 6, 0xFFE6C7FF)
            }
            "portal" -> {
                r(5, 2, 22, 28, 0xFF1B1224); r(7, 4, 18, 24, 0xFF34224A)
                r(10, 7, 12, 18, 0xFF8C36E6); r(12, 9, 8, 14, 0xFFC87BFF)
                r(5, 2, 6, 4, 0xFFE8B931)
            }
            "fortress" -> {
                r(2, 6, 28, 22, 0xFF240F12); r(4, 8, 24, 18, 0xFF4D1E24)
                r(4, 4, 6, 6, 0xFF692931); r(13, 4, 6, 6, 0xFF692931); r(22, 4, 6, 6, 0xFF692931)
                r(10, 14, 12, 12, 0xFF1A0A0C); r(13, 17, 6, 6, 0xFFFF8C1A)
            }
            "bastion" -> {
                r(3, 4, 26, 24, 0xFF1A181C); r(5, 6, 22, 20, 0xFF3A353E)
                r(8, 10, 16, 4, 0xFFF2C138); r(11, 16, 10, 10, 0xFF1F1C21)
                r(13, 18, 6, 6, 0xFFD98F2B)
            }
            "end_city", "end_gateway", "end_island" -> {
                r(5, 3, 22, 26, 0xFF361F42); r(7, 5, 18, 22, 0xFF9F6AB8)
                r(9, 7, 14, 10, 0xFFC596DB); r(11, 18, 10, 9, 0xFFE5DE9E)
                r(13, 10, 6, 5, 0xFF261233)
            }
            "chest", "treasure" -> {
                r(2, 4, 28, 24, 0xFF2E1B0C); r(4, 6, 24, 20, 0xFFA66A2B)
                r(4, 6, 24, 4, 0xFFC78A44); r(4, 15, 24, 2, 0xFF3D2410)
                r(13, 13, 6, 7, 0xFF4A4A4A); r(14, 14, 4, 5, 0xFFEBEBEB)
            }
            "cartchest" -> {
                r(7, 3, 18, 14, 0xFF2E1B0C); r(8, 4, 16, 12, 0xFFA66A2B)
                r(8, 9, 16, 2, 0xFF3D2410); r(14, 8, 4, 4, 0xFFEAEAEA)
                r(2, 16, 28, 11, 0xFF1F252A); r(4, 18, 24, 7, 0xFF6E7982)
                r(6, 27, 6, 3, 0xFF2C333A); r(20, 27, 6, 3, 0xFF2C333A)
            }
            "barrel", "shipwreck" -> {
                r(4, 2, 24, 28, 0xFF2E1D0E); r(6, 4, 20, 24, 0xFF8C6239)
                r(6, 4, 8, 24, 0xFFA87A4B)
                r(4, 8, 24, 4, 0xFF3B3B3B); r(4, 20, 24, 4, 0xFF3B3B3B)
            }
            "arch", "trail_ruins" -> {
                r(2, 2, 28, 28, 0xFF6E5F3E); r(4, 4, 24, 24, 0xFFD4C08A)
                r(7, 7, 6, 5, 0xFFEAE0B8); r(18, 9, 7, 6, 0xFFA69262)
                r(10, 17, 8, 6, 0xFFB5A170)
            }
            "pot" -> {
                r(10, 3, 12, 5, 0xFF3D1F15); r(11, 4, 10, 3, 0xFF8C4B34)
                r(5, 8, 22, 21, 0xFF3D1F15); r(7, 10, 18, 17, 0xFFB06244)
                r(11, 13, 10, 10, 0xFF7D412C); r(13, 15, 6, 6, 0xFFD68E6E)
            }
            "dispenser" -> {
                r(2, 2, 28, 28, 0xFF2A2D30); r(4, 4, 24, 24, 0xFF8D9399)
                r(4, 4, 24, 3, 0xFFB4BAC0); r(10, 10, 12, 10, 0xFF1C1E21)
                r(13, 22, 6, 4, 0xFF1C1E21)
            }
            "igloo" -> {
                r(3, 12, 26, 16, 0xFF627E91); r(5, 8, 22, 18, 0xFFEBF5FA)
                r(9, 5, 14, 5, 0xFFFFFFFF); r(12, 18, 8, 8, 0xFF385366)
            }
            "ocean_ruin" -> {
                r(3, 6, 26, 22, 0xFF1D3542); r(5, 8, 22, 18, 0xFF5D7A87)
                r(8, 12, 6, 8, 0xFF28556B); r(18, 12, 6, 8, 0xFF28556B)
                r(10, 20, 12, 6, 0xFF3E8E8C)
            }
            else -> {
                r(4, 4, 24, 24, 0xFF263238); r(6, 6, 20, 20, 0xFF66BB6A)
                r(10, 10, 12, 12, 0xFFA5D6A7)
            }
        }
        return bmp
    }
}
