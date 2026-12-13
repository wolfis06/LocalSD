package com.localsd.app

/** Yerel koddan gelen ilerleme olaylari. Herhangi bir is parcacigindan cagrilabilir. */
interface ProgressListener {
    fun onProgress(stage: String, done: Long, total: Long, stepSeconds: Float)
}

/** stable-diffusion.cpp icin JNI sarmalayici. Ayni anda tek bir uretim calisir. */
class SdEngine {
    companion object {
        init {
            System.loadLibrary("sdjni")
        }
    }

    /** Basari: null. Hata: aciklama metni. Model dosyasi ilk uretimde okunur. */
    external fun nativeCreate(modelPath: String, threads: Int): String?

    /** Basari: [genislik, yukseklik, ARGB piksel...]. Hata: null (nativeLastError'a bak). */
    external fun nativeGenerate(
        prompt: String,
        width: Int,
        height: Int,
        steps: Int,
        seed: Long,
        listener: ProgressListener?
    ): IntArray?

    external fun nativeCancel()
    external fun nativeRelease()
    external fun nativeLastError(): String
    external fun nativeSystemInfo(): String
    external fun nativePhysicalCores(): Int
}
