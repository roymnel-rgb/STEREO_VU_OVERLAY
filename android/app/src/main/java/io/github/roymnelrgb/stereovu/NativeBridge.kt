package io.github.roymnelrgb.stereovu

/** Thin JNI wrapper around the shared C core + GL renderer (shared/ in the repo). */
object NativeBridge {
    init { System.loadLibrary("stereovu") }

    // quality: 0 auto, 1 lite, 2 high, 3 ultra
    @JvmStatic external fun coreCreate(sampleRate: Int)
    @JvmStatic external fun coreDestroy()
    @JvmStatic external fun setReference(dbfsAt0Vu: Float)
    @JvmStatic external fun pushS16(samples: ShortArray, frames: Int, channels: Int)
    @JvmStatic external fun canvasAspect(): Float

    // GL thread
    @JvmStatic external fun surfaceCreated(quality: Int, led: Boolean)
    @JvmStatic external fun surfaceChanged(w: Int, h: Int)
    @JvmStatic external fun drawFrame()
    @JvmStatic external fun surfaceDestroyed()

    // UI thread
    @JvmStatic external fun setMode(led: Boolean, animate: Boolean)
    @JvmStatic external fun getMode(): Boolean
    @JvmStatic external fun setTilt(x: Float, y: Float)
    @JvmStatic external fun hitToggle(x: Float, y: Float): Boolean
    @JvmStatic external fun info(): String
}
