package io.github.roymnelrgb.stereovu

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("vu", Context.MODE_PRIVATE)
    var led: Boolean
        get() = sp.getBoolean("led", false)
        set(v) = sp.edit().putBoolean("led", v).apply()
    var widthDp: Int
        get() = sp.getInt("widthDp", 300)
        set(v) = sp.edit().putInt("widthDp", v).apply()
    var x: Int
        get() = sp.getInt("x", 40)
        set(v) = sp.edit().putInt("x", v).apply()
    var y: Int
        get() = sp.getInt("y", 200)
        set(v) = sp.edit().putInt("y", v).apply()
    /** 0 auto, 1 lite, 2 high, 3 ultra */
    var quality: Int
        get() = sp.getInt("quality", 0)
        set(v) = sp.edit().putInt("quality", v).apply()
    /** dBFS (RMS) that reads 0 VU */
    var reference: Float
        get() = sp.getFloat("ref", -18f)
        set(v) = sp.edit().putFloat("ref", v).apply()
}
