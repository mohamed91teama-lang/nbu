package com.unioncnc.laserguide

import android.content.Context

data class LaserSettings(
    var sMin: Int = 170,
    var minArea: Int = 20,
    var aspectMin: Float = 0.45f,
    var filterShape: Boolean = true,
    var roiRadius: Int = 330,
    var centerTol: Int = 5,
    var centerX: Int = 480,
    var centerY: Int = 360,
    var useWhiteCore: Boolean = true,
    var whiteMin: Int = 200,
    var whiteSMax: Int = 60,
    var haloRMin: Int = 6,
    var haloRMax: Int = 40,
    var haloCoverage: Int = 70,
    var enlargeCircle: Boolean = false,
    var lang: String = "ar"
)

object SettingsManager {
    private const val PREFS = "laser_settings1"

    fun load(context: Context): LaserSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return LaserSettings(
            sMin = p.getInt("s_min", 170),
            minArea = p.getInt("min_area", 20),
            aspectMin = p.getFloat("aspect_min", 0.45f),
            filterShape = p.getBoolean("filter_shape", true),
            roiRadius = p.getInt("roi_radius", 330),
            centerTol = p.getInt("center_tol", 5),
            centerX = p.getInt("center_x", 480),
            centerY = p.getInt("center_y", 360),
            useWhiteCore = p.getBoolean("use_white_core", true),
            whiteMin = p.getInt("white_min", 200),
            whiteSMax = p.getInt("white_s_max", 60),
            haloRMin = p.getInt("halo_r_min", 6),
            haloRMax = p.getInt("halo_r_max", 40),
            haloCoverage = p.getInt("halo_coverage", 70),
            enlargeCircle = p.getBoolean("enlarge_circle", false),
            lang = p.getString("lang", "ar") ?: "ar"
        )
    }

    fun save(context: Context, s: LaserSettings): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("s_min", s.sMin)
            .putInt("min_area", s.minArea)
            .putFloat("aspect_min", s.aspectMin)
            .putBoolean("filter_shape", s.filterShape)
            .putInt("roi_radius", s.roiRadius)
            .putInt("center_tol", s.centerTol)
            .putInt("center_x", s.centerX)
            .putInt("center_y", s.centerY)
            .putBoolean("use_white_core", s.useWhiteCore)
            .putInt("white_min", s.whiteMin)
            .putInt("white_s_max", s.whiteSMax)
            .putInt("halo_r_min", s.haloRMin)
            .putInt("halo_r_max", s.haloRMax)
            .putInt("halo_coverage", s.haloCoverage)
            .putBoolean("enlarge_circle", s.enlargeCircle)
            .putString("lang", s.lang)
            .commit()
    }
}
