package com.pulsecapsule.oppo

import android.content.Context
import android.graphics.Color
import android.os.Build

data class InAppThemeSpec(
    val id: Int,
    val name: String,
    val bgColor: Int,
    val barColor: Int,
    val cardColor: Int,
    val surfaceElevated: Int,
    val strokeColor: Int,
    val accentColor: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val isLight: Boolean = false
)

data class MenuLayoutSpec(
    val id: Int,
    val name: String,
    val subtitle: String
)

data class IslandThemeSpec(
    val id: Int,
    val name: String,
    val category: String,
    val topColor: Int,
    val botColor: Int,
    val borderColors: IntArray,
    val textPrimary: Int,
    val textSecondary: Int,
    val isLight: Boolean = false,
    val isAdaptiveAlbum: Boolean = false,
    val isNeon: Boolean = false
)

object ThemeRegistry {

    val menuLayouts = listOf(
        MenuLayoutSpec(0, "Klasik Liste & Kartlar", "Tam genişlikte standart kart düzeni"),
        MenuLayoutSpec(1, "Bento Grid", "Yuvarlak köşeli, 2 sütunlu modern kutucuk düzeni"),
        MenuLayoutSpec(2, "Kompakt Pro Dashboard", "Daraltılmış boşluklarla tek ekranda yoğun veri"),
        MenuLayoutSpec(3, "Yüzen Cam Hap Menü", "Alt gezinme çubuğunu havada süzülen cam hap yapar"),
        MenuLayoutSpec(4, "Sade / Odak Modu", "Gelişmiş teknik kartları gizleyen yalın görünüm")
    )

    val islandThemes = listOf(
        IslandThemeSpec(
            id = 0, name = "Pure Pitch (Zifiri AMOLED)", category = "Tek Renk",
            topColor = Color.rgb(0, 0, 0), botColor = Color.rgb(0, 0, 0),
            borderColors = intArrayOf(0xFF27272A.toInt(), 0xFF3F3F46.toInt()),
            textPrimary = 0xFFF8FAFC.toInt(), textSecondary = 0xFF94A3B8.toInt()
        ),
        IslandThemeSpec(
            id = 1, name = "Matte Snow (Buz Beyazı)", category = "Tek Renk",
            topColor = Color.rgb(248, 250, 252), botColor = Color.rgb(241, 245, 249),
            borderColors = intArrayOf(0xFFCBD5E1.toInt(), 0xFF94A3B8.toInt()),
            textPrimary = 0xFF0F172A.toInt(), textSecondary = 0xFF475569.toInt(),
            isLight = true
        ),
        IslandThemeSpec(
            id = 2, name = "Nordic Slate (Mat Arduvaz)", category = "Tek Renk",
            topColor = Color.rgb(24, 34, 52), botColor = Color.rgb(15, 23, 42),
            borderColors = intArrayOf(0xFF38BDF8.toInt(), 0xFF64748B.toInt()),
            textPrimary = 0xFFF8FAFC.toInt(), textSecondary = 0xFFCBD5E1.toInt()
        ),
        IslandThemeSpec(
            id = 3, name = "Obsidian Gold (Siyah & Altın)", category = "Metalik",
            topColor = Color.rgb(12, 12, 16), botColor = Color.rgb(6, 6, 9),
            borderColors = intArrayOf(0xFFD4AF37.toInt(), 0xFFFDE68A.toInt(), 0xFFB45309.toInt()),
            textPrimary = 0xFFFEF3C7.toInt(), textSecondary = 0xFFD6D3D1.toInt()
        ),
        IslandThemeSpec(
            id = 4, name = "Titanium Crimson (Karbon & Yakut)", category = "Metalik",
            topColor = Color.rgb(20, 18, 24), botColor = Color.rgb(11, 10, 14),
            borderColors = intArrayOf(0xFFDC2626.toInt(), 0xFF991B1B.toInt()),
            textPrimary = 0xFFF8FAFC.toInt(), textSecondary = 0xFFFCA5A5.toInt()
        ),
        IslandThemeSpec(
            id = 5, name = "Emerald Carbon (Zümrüt Karbon)", category = "Metalik",
            topColor = Color.rgb(6, 20, 16), botColor = Color.rgb(4, 12, 10),
            borderColors = intArrayOf(0xFF10B981.toInt(), 0xFF047857.toInt()),
            textPrimary = 0xFFECFDF5.toInt(), textSecondary = 0xFFA7F3D0.toInt()
        ),
        IslandThemeSpec(
            id = 6, name = "Royal Indigo (Gece Çiviti)", category = "Metalik",
            topColor = Color.rgb(15, 23, 42), botColor = Color.rgb(30, 27, 75),
            borderColors = intArrayOf(0xFF818CF8.toInt(), 0xFF4F46E5.toInt()),
            textPrimary = 0xFFEEF2FF.toInt(), textSecondary = 0xFFC7D2FE.toInt()
        ),
        IslandThemeSpec(
            id = 7, name = "Cyber Cyan (Elektrik Turkuaz)", category = "Neon",
            topColor = Color.rgb(5, 10, 18), botColor = Color.rgb(4, 7, 13),
            borderColors = intArrayOf(0xFF00F5D4.toInt(), 0xFF0EA5E9.toInt()),
            textPrimary = 0xFFF0FDFA.toInt(), textSecondary = 0xFF67E8F9.toInt(),
            isNeon = true
        ),
        IslandThemeSpec(
            id = 8, name = "Synthwave Magenta (Neon Fuşya)", category = "Neon",
            topColor = Color.rgb(15, 6, 22), botColor = Color.rgb(9, 4, 15),
            borderColors = intArrayOf(0xFFEC4899.toInt(), 0xFF8B5CF6.toInt()),
            textPrimary = 0xFFFDF2F8.toInt(), textSecondary = 0xFFF9A8D4.toInt(),
            isNeon = true
        ),
        IslandThemeSpec(
            id = 9, name = "Acid Lime (Neon Yeşil)", category = "Neon",
            topColor = Color.rgb(7, 12, 7), botColor = Color.rgb(4, 8, 4),
            borderColors = intArrayOf(0xFF84CC16.toInt(), 0xFF22C55E.toInt()),
            textPrimary = 0xFFF7FEE7.toInt(), textSecondary = 0xFFBEF264.toInt(),
            isNeon = true
        ),
        IslandThemeSpec(
            id = 10, name = "Solar Ember (Neon Amber)", category = "Neon",
            topColor = Color.rgb(20, 11, 7), botColor = Color.rgb(12, 7, 4),
            borderColors = intArrayOf(0xFFF97316.toInt(), 0xFFF59E0B.toInt()),
            textPrimary = 0xFFFFF7ED.toInt(), textSecondary = 0xFFFDBA74.toInt(),
            isNeon = true
        ),
        IslandThemeSpec(
            id = 11, name = "Frosted Ice (Buzlu Açık Cam)", category = "Özel Cam",
            topColor = Color.rgb(226, 232, 240), botColor = Color.rgb(203, 213, 225),
            borderColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFF94A3B8.toInt()),
            textPrimary = 0xFF0F172A.toInt(), textSecondary = 0xFF334155.toInt(),
            isLight = true
        ),
        IslandThemeSpec(
            id = 12, name = "Prism Aurora (Kuzey Işıkları)", category = "Özel Cam",
            topColor = Color.rgb(10, 16, 26), botColor = Color.rgb(15, 12, 28),
            borderColors = intArrayOf(0xFF34D399.toInt(), 0xFF38BDF8.toInt(), 0xFFA78BFA.toInt()),
            textPrimary = 0xFFF8FAFC.toInt(), textSecondary = 0xFFCBD5E1.toInt(),
            isNeon = true
        ),
        IslandThemeSpec(
            id = 13, name = "Adaptive Album Glow (Albüm Rengi)", category = "Dinamik",
            topColor = Color.rgb(13, 18, 26), botColor = Color.rgb(8, 11, 17),
            borderColors = intArrayOf(0xFF60A5FA.toInt(), 0xFF94A3B8.toInt()),
            textPrimary = 0xFFF8FAFC.toInt(), textSecondary = 0xFFCBD5E1.toInt(),
            isAdaptiveAlbum = true,
            isNeon = true
        )
    )

    fun getIslandTheme(id: Int): IslandThemeSpec {
        return islandThemes.getOrElse(id) { islandThemes[2] }
    }

    fun getMenuLayout(id: Int): MenuLayoutSpec {
        return menuLayouts.getOrElse(id) { menuLayouts[0] }
    }

    fun getInAppThemes(ctx: Context): List<InAppThemeSpec> {
        val monetAccent = resolveMonetAccent(ctx)
        val monetBg = resolveMonetBg(ctx)
        val monetBar = resolveMonetSurface(ctx, 0xFF161B26.toInt())
        val monetCard = resolveMonetCard(ctx, 0xFF1D2433.toInt())
        return listOf(
            InAppThemeSpec(0, "Obsidian Steel (Varsayılan)", 0xFF0B0D11.toInt(), 0xFF12151C.toInt(), 0xFF171B24.toInt(), 0xFF212735.toInt(), 0xFF2C3446.toInt(), 0xFF60A5FA.toInt(), 0xFFF8FAFC.toInt(), 0xFF94A3B8.toInt()),
            InAppThemeSpec(1, "Pure AMOLED Black", 0xFF000000.toInt(), 0xFF050608.toInt(), 0xFF0B0D11.toInt(), 0xFF141820.toInt(), 0xFF272D38.toInt(), 0xFF38BDF8.toInt(), 0xFFFFFFFF.toInt(), 0xFF94A3B8.toInt()),
            InAppThemeSpec(2, "Titanium Light (Açık Mod)", 0xFFEFF3F8.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFE2E8F0.toInt(), 0xFFCBD5E1.toInt(), 0xFF2563EB.toInt(), 0xFF0F172A.toInt(), 0xFF475569.toInt(), isLight = true),
            InAppThemeSpec(3, "Nordic Frost (Buzul Lacivert)", 0xFF091628.toInt(), 0xFF0E213B.toInt(), 0xFF132C4D.toInt(), 0xFF1B3B66.toInt(), 0xFF2B558C.toInt(), 0xFF38BDF8.toInt(), 0xFFF0F9FF.toInt(), 0xFF93C5FD.toInt()),
            InAppThemeSpec(4, "Obsidian Gold (Siyah & Altın)", 0xFF100E09.toInt(), 0xFF1A160D.toInt(), 0xFF231D11.toInt(), 0xFF332917.toInt(), 0xFF6B5320.toInt(), 0xFFFBBF24.toInt(), 0xFFFEF3C7.toInt(), 0xFFD6C28F.toInt()),
            InAppThemeSpec(5, "Crimson Carbon (Karbon Kırmızı)", 0xFF18080D.toInt(), 0xFF260C14.toInt(), 0xFF32101A.toInt(), 0xFF471624.toInt(), 0xFF7D223B.toInt(), 0xFFF43F5E.toInt(), 0xFFFFF1F2.toInt(), 0xFFFDA4AF.toInt()),
            InAppThemeSpec(6, "Emerald Studio (Koyu Zümrüt)", 0xFF061912.toInt(), 0xFF0A271C.toInt(), 0xFF0F3627.toInt(), 0xFF164D38.toInt(), 0xFF237556.toInt(), 0xFF10B981.toInt(), 0xFFECFDF5.toInt(), 0xFF6EE7B7.toInt()),
            InAppThemeSpec(7, "Cyber Violet (Gece Moru)", 0xFF130924.toInt(), 0xFF1E0F38.toInt(), 0xFF29154C.toInt(), 0xFF3B1E6E.toInt(), 0xFF6434B5.toInt(), 0xFFE879F9.toInt(), 0xFFFAF5FF.toInt(), 0xFFD8B4FE.toInt()),
            InAppThemeSpec(8, "Monet / Sistem Rengi", monetBg, monetBar, monetCard, monetBar, monetAccent, monetAccent, 0xFFF8FAFC.toInt(), 0xFFCBD5E1.toInt())
        )
    }

    private fun resolveMonetSurface(ctx: Context, fallback: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try { return ctx.getColor(android.R.color.system_neutral1_800) } catch (_: Exception) {}
        }
        return fallback
    }

    private fun resolveMonetCard(ctx: Context, fallback: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try { return ctx.getColor(android.R.color.system_neutral2_800) } catch (_: Exception) {}
        }
        return fallback
    }

    fun getInAppTheme(ctx: Context, id: Int): InAppThemeSpec {
        val list = getInAppThemes(ctx)
        return list.getOrElse(id) { list[0] }
    }

    private fun resolveMonetAccent(ctx: Context): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return ctx.getColor(android.R.color.system_accent1_300)
            } catch (_: Exception) {}
        }
        return 0xFF60A5FA.toInt()
    }

    private fun resolveMonetBg(ctx: Context): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return ctx.getColor(android.R.color.system_neutral1_900)
            } catch (_: Exception) {}
        }
        return 0xFF0B0D11.toInt()
    }
}
