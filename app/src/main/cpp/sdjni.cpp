// stable-diffusion.cpp icin ince JNI koprusu.
// Kotlin tarafi: com.localsd.app.SdEngine
#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#include "stable-diffusion.h"

#define TAG "LocalSD"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

JavaVM* g_vm = nullptr;
sd_ctx_t* g_ctx = nullptr;
std::atomic<bool> g_busy{false};
std::mutex g_err_mu;
std::string g_last_error;
bool g_log_installed = false;

struct ProgressTarget {
    jobject listener = nullptr;  // global ref
    jmethodID method = nullptr;
};
ProgressTarget g_progress;

void set_error(const std::string& msg) {
    std::lock_guard<std::mutex> lock(g_err_mu);
    g_last_error = msg;
    LOGE("%s", msg.c_str());
}

std::string status_error(const char* what, sd_status_t status) {
    const char* detail = sd_get_last_error();
    std::string s = what;
    s += " (kod ";
    s += std::to_string(static_cast<int>(status));
    s += ")";
    if (detail && *detail) {
        s += ": ";
        s += detail;
    }
    return s;
}

void log_cb(enum sd_log_level_t level, const char* text, void*) {
    int prio = ANDROID_LOG_INFO;
    switch (level) {
        case SD_LOG_DEBUG:   prio = ANDROID_LOG_DEBUG; break;
        case SD_LOG_VERBOSE: prio = ANDROID_LOG_VERBOSE; break;
        case SD_LOG_INFO:    prio = ANDROID_LOG_INFO; break;
        case SD_LOG_WARN:    prio = ANDROID_LOG_WARN; break;
        case SD_LOG_ERROR:   prio = ANDROID_LOG_ERROR; break;
    }
    __android_log_print(prio, "sd.cpp", "%s", text ? text : "");
}

void progress_cb(const sd_generation_progress_t* p, void*) {
    if (!p || !g_progress.listener || !g_progress.method || !g_vm) return;

    JNIEnv* env = nullptr;
    bool attached = false;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }

    float step_seconds = 0.f;
    if (p->stage && std::string(p->stage) == "sampling" && p->stage_data) {
        step_seconds = static_cast<const sd_sampling_progress_t*>(p->stage_data)->step_seconds;
    }

    jstring stage = env->NewStringUTF(p->stage ? p->stage : "");
    env->CallVoidMethod(g_progress.listener, g_progress.method, stage,
                        static_cast<jlong>(p->completed), static_cast<jlong>(p->total),
                        static_cast<jfloat>(step_seconds));
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(stage);

    if (attached) g_vm->DetachCurrentThread();
}

struct JStr {
    JNIEnv* env;
    jstring js;
    const char* c;
    JStr(JNIEnv* e, jstring s) : env(e), js(s), c(s ? e->GetStringUTFChars(s, nullptr) : nullptr) {}
    ~JStr() {
        if (c) env->ReleaseStringUTFChars(js, c);
    }
    JStr(const JStr&) = delete;
    JStr& operator=(const JStr&) = delete;
};

jstring to_jstring(JNIEnv* env, const std::string& s) { return env->NewStringUTF(s.c_str()); }

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    g_vm = vm;
    return JNI_VERSION_1_6;
}

// Basari: null. Hata: Turkce aciklama metni.
extern "C" JNIEXPORT jstring JNICALL
Java_com_localsd_app_SdEngine_nativeCreate(JNIEnv* env, jobject, jstring jModelPath, jint threads) {
    if (g_busy.load()) return to_jstring(env, "Uretim sirasinda model degistirilemez.");

    if (!g_log_installed) {
        sd_set_log_callback(log_cb, nullptr, false);
        g_log_installed = true;
    }

    JStr path(env, jModelPath);
    if (!path.c) return to_jstring(env, "Model yolu bos.");

    if (g_ctx) {
        sd_ctx_free(g_ctx);
        g_ctx = nullptr;
    }

    sd_ctx_opt_t* opt = sd_ctx_opt_create();
    if (!opt) return to_jstring(env, "Bellek yetersiz (opt).");

    sd_status_t st = sd_opt_set_string(opt, "model_path", path.c);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "n_threads", threads > 0 ? threads : 4);
    if (st == SD_STATUS_OK) st = sd_opt_set_bool(opt, "enable_mmap", true);
    if (st != SD_STATUS_OK) {
        std::string e = status_error("Model ayari basarisiz", st);
        sd_opt_free(opt);
        set_error(e);
        return to_jstring(env, e);
    }

    sd_ctx_t* ctx = nullptr;
    st = sd_ctx_create(opt, &ctx);
    sd_opt_free(opt);
    if (st != SD_STATUS_OK || !ctx) {
        std::string e = status_error("Model baslatilamadi", st);
        set_error(e);
        return to_jstring(env, e);
    }

    g_ctx = ctx;
    // Onizleme ve konsol ilerlemesi kapali; sadece olaylar gelir.
    sd_ctx_set_progress_callback(g_ctx, progress_cb, nullptr, nullptr);
    LOGI("Baglam olusturuldu. %s", sd_get_system_info());
    return nullptr;
}

// Basari: [genislik, yukseklik, ARGB piksel...]. Hata: null (nativeLastError'a bak).
extern "C" JNIEXPORT jintArray JNICALL
Java_com_localsd_app_SdEngine_nativeGenerate(JNIEnv* env, jobject, jstring jPrompt, jint width,
                                            jint height, jint steps, jlong seed, jobject listener) {
    if (!g_ctx) {
        set_error("Model yuklu degil.");
        return nullptr;
    }
    bool expected = false;
    if (!g_busy.compare_exchange_strong(expected, true)) {
        set_error("Zaten bir uretim calisiyor.");
        return nullptr;
    }

    jintArray out = nullptr;
    sd_img_gen_opt_t* opt = nullptr;
    sd_result_t* result = nullptr;

    do {
        JStr prompt(env, jPrompt);
        if (!prompt.c || !*prompt.c) {
            set_error("Prompt bos.");
            break;
        }

        // Ilerleme geri cagrisi
        if (g_progress.listener) {
            env->DeleteGlobalRef(g_progress.listener);
            g_progress = ProgressTarget{};
        }
        if (listener) {
            jclass cls = env->GetObjectClass(listener);
            jmethodID mid = env->GetMethodID(cls, "onProgress", "(Ljava/lang/String;JJF)V");
            env->DeleteLocalRef(cls);
            if (mid) {
                g_progress.listener = env->NewGlobalRef(listener);
                g_progress.method = mid;
            } else if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
        }

        sd_cancel_generation(g_ctx, SD_CANCEL_RESET);

        opt = sd_img_gen_opt_create();
        if (!opt) {
            set_error("Bellek yetersiz (uretim ayari).");
            break;
        }

        sd_status_t st = sd_opt_set_string(opt, "prompt", prompt.c);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "width", width);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "height", height);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "seed", static_cast<int64_t>(seed));
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "sample.steps", steps);
        if (st == SD_STATUS_OK) st = sd_opt_set_float(opt, "sample.guidance.txt_cfg", 1.0);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(opt, "sample.method", "euler");
        if (st == SD_STATUS_OK) st = sd_opt_set_string(opt, "sample.scheduler", "discrete");
        if (st != SD_STATUS_OK) {
            set_error(status_error("Uretim ayari basarisiz", st));
            break;
        }

        st = sd_generate_image(g_ctx, opt, &result);
        if (st == SD_STATUS_CANCELLED) {
            set_error("Iptal edildi.");
            break;
        }
        if (st != SD_STATUS_OK || !result) {
            set_error(status_error("Uretim basarisiz", st));
            break;
        }
        if (sd_result_get_image_count(result) < 1) {
            set_error("Sonuc bos geldi.");
            break;
        }

        const sd_tensor_t* img = sd_result_get_image(result, 0);
        if (!img || sd_tensor_type(img) != SD_TENSOR_U8 || sd_tensor_rank(img) < 3) {
            set_error("Beklenmeyen goruntu bicimi.");
            break;
        }
        const int64_t ch = sd_tensor_dim(img, 0);
        const int64_t w = sd_tensor_dim(img, 1);
        const int64_t h = sd_tensor_dim(img, 2);
        const uint8_t* data = static_cast<const uint8_t*>(sd_tensor_data(img));
        if (!data || ch < 3 || w <= 0 || h <= 0 ||
            sd_tensor_byte_size(img) < static_cast<size_t>(ch * w * h)) {
            set_error("Goruntu verisi gecersiz.");
            break;
        }

        const size_t n = static_cast<size_t>(w) * static_cast<size_t>(h);
        std::vector<jint> buf(n + 2);
        buf[0] = static_cast<jint>(w);
        buf[1] = static_cast<jint>(h);
        for (size_t i = 0; i < n; ++i) {
            const uint8_t* px = data + i * static_cast<size_t>(ch);
            buf[i + 2] = static_cast<jint>(0xFF000000u | (static_cast<uint32_t>(px[0]) << 16) |
                                           (static_cast<uint32_t>(px[1]) << 8) |
                                           static_cast<uint32_t>(px[2]));
        }

        out = env->NewIntArray(static_cast<jsize>(buf.size()));
        if (!out) {
            set_error("Bellek yetersiz (cikti).");
            break;
        }
        env->SetIntArrayRegion(out, 0, static_cast<jsize>(buf.size()), buf.data());
    } while (false);

    sd_result_free(result);
    sd_opt_free(opt);
    if (g_progress.listener) {
        env->DeleteGlobalRef(g_progress.listener);
        g_progress = ProgressTarget{};
    }
    g_busy.store(false);
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_com_localsd_app_SdEngine_nativeCancel(JNIEnv*, jobject) {
    if (g_ctx && g_busy.load()) sd_cancel_generation(g_ctx, SD_CANCEL_ALL);
}

extern "C" JNIEXPORT void JNICALL
Java_com_localsd_app_SdEngine_nativeRelease(JNIEnv*, jobject) {
    if (g_busy.load()) return;
    if (g_ctx) {
        sd_ctx_free(g_ctx);
        g_ctx = nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_localsd_app_SdEngine_nativeLastError(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_err_mu);
    return to_jstring(env, g_last_error);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_localsd_app_SdEngine_nativeSystemInfo(JNIEnv* env, jobject) {
    const char* info = sd_get_system_info();
    return to_jstring(env, info ? info : "");
}

extern "C" JNIEXPORT jint JNICALL
Java_com_localsd_app_SdEngine_nativePhysicalCores(JNIEnv*, jobject) {
    return static_cast<jint>(sd_get_num_physical_cores());
}
