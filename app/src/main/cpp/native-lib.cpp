#include <jni.h>
#include <strings.h>
#include <cstring>
#include <string>
#include <vector>
#include <thread>
#include <algorithm>
#include <cstdio>
#include <mutex>
#include <atomic>
#include <chrono>
#include <android/log.h>
#include <android/set_abort_message.h>
#include <dlfcn.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <sched.h>
#include <cstdlib>
#include <exception>
#include "llama.h"
#ifdef CUMULUS_HAS_JINJA
#include "cumulus-jinja.h"   // 💬 la plantilla Jinja que trae cada GGUF, ejecutada tal cual
#endif

// ✅ PROTEGIDO: ggml-backend.h solo existe en tags nuevos de llama.cpp
#ifdef CUMULUS_HAS_GGML_BACKEND
#include "ggml-backend.h"
#endif

// 📌 (3-dic-2026) Para amarrar los 4 hilos de la CPU a núcleos elegidos (grupo de hilos propio de ggml)
#if defined(CUMULUS_HAS_GGML_BACKEND) && __has_include("ggml-cpu.h")
#include "ggml-cpu.h"
#define CUMULUS_HAS_THREADPOOL 1
#endif

// 👁️ Visión: mtmd (multimodal) de llama.cpp
#ifdef CUMULUS_HAS_MTMD
#include "mtmd.h"
#include "mtmd-helper.h"
// Decodificador de imágenes (su código ya viene compilado dentro de mtmd)
#include "stb/stb_image.h"
// Decodificador de audio: copia privada solo para este archivo
#define MINIAUDIO_IMPLEMENTATION
#define MA_NO_ENCODING
#define MA_NO_DEVICE_IO
#define MA_NO_RESOURCE_MANAGER
#define MA_NO_NODE_GRAPH
#define MA_NO_ENGINE
#define MA_NO_GENERATION
#define MA_API static
#define ma_atomic_global_lock cumulus_ma_atomic_global_lock
#define ma_android_sdk_version cumulus_ma_android_sdk_version
#define ma_log_callback_debug cumulus_ma_log_callback_debug
#define ma_device_enum_callback cumulus_ma_device_enum_callback
#include "miniaudio/miniaudio.h"
#endif

// GPU disponible si el build trae Vulkan u OpenCL
#if defined(CUMULUS_HAS_OPENCL)
#define CUMULUS_HAS_GPU 1
#define CUMULUS_GPU_LABEL "🎮 GPU (OpenCL Adreno)"
#elif defined(CUMULUS_HAS_VULKAN)
#define CUMULUS_HAS_GPU 1
#define CUMULUS_GPU_LABEL "🎮 GPU (Vulkan)"
#endif

#define LOG_TAG "CumulusNativeEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

static llama_model*   g_model   = nullptr;
static llama_context* g_ctx     = nullptr;
static llama_sampler* g_sampler = nullptr;
static bool g_modelLoaded  = false;
static bool g_backendInited = false;
static bool g_lastUsedGpu  = false;
static bool g_npuRequested = false;
static std::string g_backend = "💻 CPU (NEON)";
static int   g_nCtx  = 1024;
static float g_temp  = 0.7f;
// 🎛️ Ajustes del modelo que eliges en ⚙️ (Top K, Top P, Min-P, stop tokens y plantilla de chat)
static int   g_topK  = 40;
static float g_topP  = 0.95f;
static float g_minP  = 0.05f;
static std::vector<std::string> g_userStops;
static std::string g_chatTemplate;   // vacío = la plantilla que trae el modelo
static bool g_noThink = false;       // apagar el pensamiento interno (Qwen3…) cuando su plantilla lo permite
#ifdef CUMULUS_HAS_JINJA
static std::shared_ptr<cumulus::JinjaTemplate> g_jinja;   // plantilla del GGUF ya leída
#endif
static std::string g_templateStatus = "sin modelo";        // para ⚙️: qué plantilla se está usando
static std::mutex g_statusMutex;                          // candado propio: ⚙️ lo lee aunque la IA esté escribiendo
static void setTemplateStatus(const std::string& s) { std::lock_guard<std::mutex> l(g_statusMutex); g_templateStatus = s; }
static std::string getTemplateStatus() { std::lock_guard<std::mutex> l(g_statusMutex); return g_templateStatus; }
static void loadModelTemplateLocked();
static void rebuildChatSamplerLocked();
static std::mutex g_mutex;
static std::string g_mmprojPath;
static std::string g_modelName;   // nombre del modelo cargado (para el informe de cierres)
// 🧠 Lo que el motor ya leyó de la conversación (para no releer todo en cada mensaje)
static std::vector<llama_token> g_cachedTokens;
// 📸 «Foto» de la memoria del motor justo después de leer el último mensaje (antes de escribir la respuesta).
//    Los modelos híbridos (LFM2/LFM3) y los de ventana (Gemma) no dejan borrar SOLO el final de su memoria, así que
//    antes se releía TODA la conversación en cada mensaje (≈20 s en la CPU). Con la foto se vuelve a ese punto y se
//    lee solo lo nuevo (la respuesta anterior y tu mensaje nuevo).
static std::vector<uint8_t> g_snapState;
static std::vector<llama_token> g_snapTokens;
// 🧭 Modo de chat (lo cambia la app: Solo chat, Ingeniero de código, etc.)
static std::string g_systemPrompt =
    "Eres Cumulus IA, un asistente útil, claro y conversacional. "
    "Responde en el idioma del usuario.";
static int g_maxGen = 256;
// ⏹️ Botón detener: la app lo enciende y el bucle de generación se corta
static std::atomic<bool> g_stopRequested{false};
#ifdef CUMULUS_HAS_MTMD
static mtmd_context* g_mtmd = nullptr;
#endif

// ⏹️ El botón ■ ahora corta TAMBIÉN mientras el motor lee (la foto de la cámara o un mensaje largo).
//    Antes solo cortaba al escribir: mientras leía la foto la cámara quedaba «congelada» hasta terminar.
static bool stopAbortCallback(void*) { return g_stopRequested.load(); }

#ifdef CUMULUS_HAS_MTMD
// 👁️ Mientras la visión (mmproj) mira la foto: cada 48 operaciones revisa si tocaste ■ (costo casi nulo)
static std::atomic<int> g_clipEvalCount{0};
static bool clipStopCallback(struct ggml_tensor*, bool ask, void*) {
    if (ask) return (g_clipEvalCount.fetch_add(1) % 48) == 47;   // ¿revisar después de esta operación?
    return !g_stopRequested.load();                               // false = cortar la lectura de la foto
}
#endif

// ============================================================================
// 📌 (3-dic-2026) HILOS AMARRADOS A NÚCLEOS: los 4 hilos de la CPU (leer y escribir) trabajan en los 2 núcleos
//    MÁS RÁPIDOS (prime, ~4,47 GHz) y en 2 de los siguientes (~3,5 GHz): un hilo fijo en cada núcleo.
//    Los núcleos se eligen leyendo la velocidad máxima de cada uno (no se suponen sus números).
//    Si no se puede leer la velocidad o algo falla, los hilos quedan como antes (Android los reparte).
//    Interruptor: PIN_CPU_CORES = false lo deja como antes. Solo CPU (no la GPU) y no toca la visión (mmproj).
// ============================================================================
static const bool PIN_CPU_CORES = true;
#ifdef CUMULUS_HAS_THREADPOOL
static ggml_threadpool* g_pinPool = nullptr;
#endif
static std::string g_pinInfo = "sin amarrar";
static cpu_set_t g_pinSet;           // 📌 los 4 núcleos elegidos (2 prime + 2 de 3,5 GHz)
static bool g_pinSetReady = false;

/** Elige 2 núcleos prime + 2 de los siguientes; marca [mask] y explica en [info]. false = no se pudo. */
static bool pickPinnedCores(bool* mask, int maskSize, std::string& info) {
    std::vector<std::pair<long, int>> f;   // (velocidad máxima en kHz, número de núcleo)
    for (int i = 0; i < 16 && i < maskSize; i++) {
        char path[96];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", i);
        FILE* fp = fopen(path, "r");
        if (!fp) continue;
        long v = 0;
        if (fscanf(fp, "%ld", &v) == 1 && v > 0) f.push_back({v, i});
        fclose(fp);
    }
    if (f.size() < 4) { info = "no se pudo leer la velocidad de los núcleos"; return false; }
    long top = 0; for (auto& p : f) top = std::max(top, p.first);
    long second = 0; for (auto& p : f) if (p.first < top) second = std::max(second, p.first);
    std::vector<int> prime, perf;
    for (auto& p : f) { if (p.first == top) prime.push_back(p.second); else if (p.first == second) perf.push_back(p.second); }
    std::sort(prime.begin(), prime.end()); std::sort(perf.begin(), perf.end());
    if (prime.size() < 2 || perf.size() < 2) { info = "no se encontraron 2 núcleos prime + 2 más"; return false; }
    int chosen[4] = { prime[0], prime[1], perf[0], perf[1] };
    for (int c : chosen) mask[c] = true;
    CPU_ZERO(&g_pinSet);
    for (int c : chosen) CPU_SET(c, &g_pinSet);
    g_pinSetReady = true;
    char buf[200];
    snprintf(buf, sizeof(buf), "núcleos %d y %d (%.2f GHz) + %d y %d (%.2f GHz)",
             prime[0], prime[1], top / 1e6, perf[0], perf[1], second / 1e6);
    info = buf;
    return true;
}

/** Arma el grupo de 4 hilos amarrados y se lo da al contexto (solo CPU). */
static void pinCpuThreadsLocked(int nThreads) {
#ifdef CUMULUS_HAS_THREADPOOL
    if (!PIN_CPU_CORES || !g_ctx || nThreads != 4) { g_pinInfo = "sin amarrar"; return; }
    ggml_threadpool_params tpp = ggml_threadpool_params_default(nThreads);
    for (int i = 0; i < GGML_MAX_N_THREADS; i++) tpp.cpumask[i] = false;
    std::string info;
    if (!pickPinnedCores(tpp.cpumask, GGML_MAX_N_THREADS, info)) {
        g_pinInfo = "sin amarrar (" + info + ")";
        LOGI("📌 Hilos de la CPU: %s", g_pinInfo.c_str());
        return;
    }
    tpp.strict_cpu = true;   // cada hilo en su núcleo
    g_pinPool = ggml_threadpool_new(&tpp);
    if (!g_pinPool) { g_pinInfo = "sin amarrar (no se pudo crear el grupo de hilos)"; LOGI("📌 %s", g_pinInfo.c_str()); return; }
    llama_attach_threadpool(g_ctx, g_pinPool, g_pinPool);
    g_pinInfo = "amarrados: " + info;
    LOGI("📌 Hilos de la CPU %s", g_pinInfo.c_str());
#else
    (void)nThreads;
    g_pinInfo = "sin amarrar (esta versión de llama.cpp no lo permite)";
#endif
}

static void unpinCpuThreadsLocked() {
#ifdef CUMULUS_HAS_THREADPOOL
    if (g_pinPool) {
        if (g_ctx) llama_detach_threadpool(g_ctx);
        ggml_threadpool_free(g_pinPool);
        g_pinPool = nullptr;
    }
#endif
    g_pinInfo = "sin amarrar";
    g_pinSetReady = false;
}

/**
 * 📌👁️ (3-dic-2026) Antes de mirar la foto: el hilo que llama al motor queda en esos mismos 4 núcleos. Así los
 * trabajadores que la visión (mmproj) arma para mirar la foto nacen y trabajan en esos 4 núcleos (2 prime + 2 de
 * 3,5 GHz) y no en los demás. (Los hilos nuevos heredan los núcleos permitidos del hilo que los crea.)
 */
static void pinThisThreadForVision() {
    if (!PIN_CPU_CORES || !g_pinSetReady) return;
    if (sched_setaffinity(0, sizeof(g_pinSet), &g_pinSet) != 0) LOGI("📌 No se pudo amarrar la visión a los núcleos");
}

// ============================================================================
// 🩺 DIAGNÓSTICO DE CIERRES: si el motor cierra la app, queda anotado POR QUÉ y EN QUÉ PASO iba.
//    - native_phase.txt: el paso actual (cargar modelo, mirar la foto, escribir…) + lo que dijo el motor.
//      Se escribe directo al sistema (sobrevive aunque la app se caiga al instante) y se vacía al terminar.
//    - native_abort.txt: el mensaje exacto cuando llama.cpp se detiene por un error (GGML_ASSERT…).
//    La app los muestra al preguntar «¿por qué se cerró la app?».
// ============================================================================
static std::string g_crashDir;
static std::mutex g_phaseMutex;
static int g_phaseFd = -1;
static std::mutex g_logMutex;
static std::vector<std::string> g_lastLogs;   // últimas líneas del motor (para el aviso de error)

static void phaseWriteLocked(const std::string& s) {
    if (g_phaseFd >= 0 && !s.empty()) { ssize_t w = write(g_phaseFd, s.data(), s.size()); (void)w; }
}

static void phaseBegin(const std::string& what) {
    std::lock_guard<std::mutex> lk(g_phaseMutex);
    if (g_crashDir.empty()) return;
    if (g_phaseFd >= 0) { close(g_phaseFd); g_phaseFd = -1; }
    g_phaseFd = open((g_crashDir + "/native_phase.txt").c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    phaseWriteLocked("▶ " + what + "\n");
}

static void phaseStep(const std::string& what) {
    std::lock_guard<std::mutex> lk(g_phaseMutex);
    phaseWriteLocked("▶ " + what + "\n");
}

// Terminó bien: el archivo queda vacío (no hay nada que reportar)
static void phaseEnd() {
    std::lock_guard<std::mutex> lk(g_phaseMutex);
    if (g_phaseFd >= 0) { close(g_phaseFd); g_phaseFd = -1; }
    if (!g_crashDir.empty()) {
        int fd = open((g_crashDir + "/native_phase.txt").c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
        if (fd >= 0) close(fd);
    }
}

// Mensajes de llama.cpp / visión → logcat (antes se perdían) + archivo de pasos mientras trabaja
static void engineLogCallback(enum ggml_log_level level, const char* text, void*) {
    if (!text || !*text || level == GGML_LOG_LEVEL_DEBUG) return;
    const int prio = level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR
                   : level == GGML_LOG_LEVEL_WARN  ? ANDROID_LOG_WARN : ANDROID_LOG_INFO;
    __android_log_write(prio, "CumulusLlama", text);
    {
        std::lock_guard<std::mutex> lk(g_logMutex);
        if (level == GGML_LOG_LEVEL_CONT && !g_lastLogs.empty()) g_lastLogs.back() += text;
        else g_lastLogs.emplace_back(text);
        if (g_lastLogs.size() > 24) g_lastLogs.erase(g_lastLogs.begin());
    }
    std::lock_guard<std::mutex> lk(g_phaseMutex);
    phaseWriteLocked(text);
}

// llama.cpp se detiene por un error (GGML_ASSERT / GGML_ABORT): se anota el motivo exacto antes de cerrar
static void engineAbortCallback(const char* msg) {
    if (!msg) msg = "(sin mensaje)";
    __android_log_print(ANDROID_LOG_FATAL, "CumulusLlama", "💥 %s", msg);
    android_set_abort_message(msg);   // también queda en el informe del sistema
    if (g_crashDir.empty()) return;
    int fd = open((g_crashDir + "/native_abort.txt").c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) return;
    std::string out = std::string(msg) + "\n";
    if (g_logMutex.try_lock()) {
        for (const auto& l : g_lastLogs) out += l;
        g_logMutex.unlock();
    }
    ssize_t w = write(fd, out.data(), out.size()); (void)w;
    close(fd);
}

static void installEngineDiagnostics() {
    static bool done = false;
    if (done) return;
    done = true;
    llama_log_set(engineLogCallback, nullptr);
#ifdef CUMULUS_HAS_MTMD
    mtmd_helper_log_set(engineLogCallback, nullptr);
#endif
    ggml_set_abort_callback(engineAbortCallback);
}

// 🛡️ Texto seguro para la app: si el modelo deja una letra o un emoji cortado a la mitad (pasa al llegar al
//    límite de tokens) o escribe bytes raros (modelos chicos con visión, cuando se confunden), Android
//    CERRABA la app al recibir ese texto (CheckJNI: «input is not valid Modified UTF-8»).
//    Ahora esos pedazos sueltos se quitan y la respuesta llega igual.
static std::string validUtf8(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    const size_t n = s.size();
    size_t i = 0;
    while (i < n) {
        const unsigned char c = (unsigned char)s[i];
        size_t len = 0;
        if (c == 0x00) { i++; continue; }              // un 0 cortaría el texto
        else if (c < 0x80) len = 1;
        else if ((c & 0xE0) == 0xC0) len = 2;
        else if ((c & 0xF0) == 0xE0) len = 3;
        else if ((c & 0xF8) == 0xF0) len = 4;
        else { i++; continue; }                        // byte suelto inválido
        bool ok = i + len <= n;                        // ¿quedó cortado al final?
        for (size_t k = 1; ok && k < len; k++) {
            if ((((unsigned char)s[i + k]) & 0xC0) != 0x80) ok = false;
        }
        if (!ok) { i++; continue; }                    // se quita solo el byte que no sirve
        out.append(s, i, len);
        i += len;
    }
    return out;
}

static jstring toJString(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(validUtf8(s).c_str());
}

static std::string fileNameOf(const std::string& path) {
    size_t s = path.find_last_of('/');
    return s == std::string::npos ? path : path.substr(s + 1);
}

static std::string jstringToStd(JNIEnv* env, jstring jstr) {
    if (jstr == nullptr) return "";
    const char* c = env->GetStringUTFChars(jstr, nullptr);
    if (c == nullptr) return "";
    std::string result = c;
    env->ReleaseStringUTFChars(jstr, c);
    return result;
}

// ============================================================================
// 🔍 DETECCIÓN REAL DE NPU HEXAGON (Qualcomm)
// ============================================================================
struct NpuStatus {
    bool hardware = false;
    bool runtime  = false;
    std::string soc;
};

static std::string getSocModel() {
    char val[PROP_VALUE_MAX] = {0};
    if (__system_property_get("ro.soc.model", val) > 0 && val[0] != '\0') return std::string(val);
    char val2[PROP_VALUE_MAX] = {0};
    if (__system_property_get("ro.board.platform", val2) > 0 && val2[0] != '\0') return std::string(val2);
    return "";
}

static bool isSnapdragonNpuSoc(const std::string& soc) {
    static const char* KNOWN[] = {
        "SM8750", "SM8650", "SM8550", "SM8450", "SM8350",
        "SM7675", "SM7550", "SM7450",
        "SDM8", "Snapdragon", "snapdragon", "Qualcomm", "qualcomm"
    };
    for (const char* k : KNOWN) {
        if (soc.find(k) != std::string::npos) return true;
    }
    return false;
}

static bool hasFastRpcDevice() {
    return access("/dev/adsprpc-smd", F_OK) == 0 ||
           access("/dev/adsprpc0", F_OK) == 0 ||
           access("/dev/adsprpc1", F_OK) == 0 ||
           access("/dev/adsprpc2", F_OK) == 0;
}

static bool hasQnnRuntime() {
    static const char* LIBS[] = {
        "libQnnHtp.so", "libQnnDsp.so", "libQnnSystem.so",
        "/vendor/lib64/libQnnHtp.so", "/vendor/lib64/libQnnSystem.so"
    };
    for (const char* l : LIBS) {
        void* h = dlopen(l, RTLD_NOW | RTLD_LOCAL);
        if (h) { dlclose(h); return true; }
    }
    return false;
}

static NpuStatus detectNpu() {
    NpuStatus s;
    s.soc = getSocModel();
    bool rpc = hasFastRpcDevice();
    s.hardware = rpc && (s.soc.empty() || isSnapdragonNpuSoc(s.soc));
    s.runtime = hasQnnRuntime();
    LOGI("🔍 Detección NPU | SoC=%s | FastRPC=%s | QNN=%s",
         s.soc.empty() ? "?" : s.soc.c_str(),
         rpc ? "SÍ" : "NO",
         s.runtime ? "SÍ" : "NO");
    return s;
}

// ✅ PROTEGIDO: solo si ggml-backend.h está disponible
static void logAvailableBackends() {
#ifdef CUMULUS_HAS_GGML_BACKEND
    size_t n = ggml_backend_dev_count();
    LOGI("Backends ggml registrados: %zu", n);
    for (size_t i = 0; i < n; i++) {
        ggml_backend_dev_t d = ggml_backend_dev_get(i);
        LOGI("   [%zu] %s | tipo=%d | %s", i,
             ggml_backend_dev_name(d),
             (int)ggml_backend_dev_type(d),
             ggml_backend_dev_description(d));
    }
#else
    LOGI("Backends ggml: ggml-backend.h no disponible en este build (tag viejo)");
#endif
}

// 🩺 Por qué la visión (mmproj) cargó o no en la CPU: la app lo muestra tal cual (sin depender del registro del teléfono)
static std::mutex g_visionStatusMutex;
static std::string g_visionStatus = "todavía no se intentó cargar la visión";
static void setVisionStatus(const std::string& s) {
    std::lock_guard<std::mutex> lk(g_visionStatusMutex);
    g_visionStatus = s;
    LOGI("👁️ Estado de la visión: %s", s.c_str());
}
// Las últimas líneas de error que dijo llama.cpp (mtmd/clip) al intentar cargar
static std::string recentEngineErrors() {
    std::string out;
    std::lock_guard<std::mutex> lk(g_logMutex);
    int n = 0;
    for (auto it = g_lastLogs.rbegin(); it != g_lastLogs.rend() && n < 5; ++it) {
        const std::string& l = *it;
        if (l.find("error") != std::string::npos || l.find("failed") != std::string::npos || l.find("mismatch") != std::string::npos ||
            l.find("unsupported") != std::string::npos || l.find("clip") != std::string::npos || l.find("mtmd") != std::string::npos ||
            l.find("projector") != std::string::npos || l.find("unknown") != std::string::npos || l.find("alloc") != std::string::npos) {
            std::string t = l;
            while (!t.empty() && (t.back() == '\n' || t.back() == '\r')) t.pop_back();
            if (t.size() > 220) t = t.substr(0, 220);
            out = "  · " + t + "\n" + out;
            n++;
        }
    }
    return out;
}
static long fileSizeMb(const std::string& path) {
    struct stat st {};
    return stat(path.c_str(), &st) == 0 ? (long)(st.st_size / (1024 * 1024)) : -1;
}

static bool validateGgufFile(const std::string& path) {
    if (path.empty()) return false;
    FILE* f = fopen(path.c_str(), "rb");
    if (!f) { LOGE("No se pudo abrir: %s", path.c_str()); return false; }
    char magic[4] = {0,0,0,0};
    size_t r = fread(magic, 1, 4, f);
    fclose(f);
    if (r != 4) return false;
    return magic[0]=='G' && magic[1]=='G' && magic[2]=='U' && magic[3]=='F';
}

static void freeVision() {
#ifdef CUMULUS_HAS_MTMD
    if (g_mtmd) { mtmd_free(g_mtmd); g_mtmd = nullptr; LOGD("Visión liberada"); }
#endif
}

// Carga el mmproj elegido (si hay) para el modelo actual
static bool initVisionLocked() {
    freeVision();
#ifdef CUMULUS_HAS_MTMD
    if (!g_model) { setVisionStatus("no hay modelo cargado en la CPU"); return false; }
    if (g_mmprojPath.empty()) { setVisionStatus("la app no le pasó ningún mmproj al motor de la CPU"); return false; }
    if (!validateGgufFile(g_mmprojPath)) {
        LOGE("👁️ mmproj inválido: %s", g_mmprojPath.c_str());
        setVisionStatus("el archivo «" + fileNameOf(g_mmprojPath) + "» (" + std::to_string(fileSizeMb(g_mmprojPath)) +
            " MB) no se pudo abrir o no es un GGUF válido (¿descarga incompleta o sin permiso?)");
        return false;
    }
    phaseStep("Cargando la visión (mmproj) " + fileNameOf(g_mmprojPath));
    mtmd_context_params p = mtmd_context_params_default();
    p.use_gpu = g_lastUsedGpu;
    p.print_timings = false;
    unsigned hw = std::thread::hardware_concurrency();
    // 📷 Deja núcleos libres: la cámara en vivo y la pantalla siguen fluidas mientras la IA mira la foto
    // 🧵📌 (3-dic-2026) 4 hilos para mirar la foto (antes 6), en los 4 núcleos amarrados (2 prime + 2 de 3,5 GHz)
    p.n_threads = (int)std::min(4u, std::max(2u, hw > 2 ? hw - 2 : 2u));
    p.warmup = false;
    p.cb_eval = clipStopCallback;   // ⏹️ ■ también corta mientras mira la foto
    p.cb_eval_user_data = nullptr;
    g_mtmd = mtmd_init_from_file(g_mmprojPath.c_str(), g_model, p);
    if (!g_mtmd && p.use_gpu) {
        LOGE("👁️ mmproj falló en GPU; reintentando en CPU");
        p.use_gpu = false;
        g_mtmd = mtmd_init_from_file(g_mmprojPath.c_str(), g_model, p);
    }
    if (!g_mtmd) {
        LOGE("👁️ No se pudo cargar el mmproj (¿no corresponde a este modelo?)");
        std::string why = recentEngineErrors();
        setVisionStatus("llama.cpp no pudo abrir «" + fileNameOf(g_mmprojPath) + "» (" + std::to_string(fileSizeMb(g_mmprojPath)) +
            " MB) con el modelo «" + g_modelName + "»." + (why.empty() ? std::string(" (llama.cpp no dio el motivo)") : "\n" + why));
        return false;
    }
    setVisionStatus(std::string("✅ visión activa con «") + fileNameOf(g_mmprojPath) + "» · imágenes: " +
        (mtmd_support_vision(g_mtmd) ? "SÍ" : "NO") + " · audio: " + (mtmd_support_audio(g_mtmd) ? "SÍ" : "NO"));
    LOGI("👁️ Visión activada con: %s", g_mmprojPath.c_str());
    LOGI("👁️ Imágenes: %s | 🎧 Audio: %s",
         mtmd_support_vision(g_mtmd) ? "SÍ" : "NO",
         mtmd_support_audio(g_mtmd) ? "SÍ" : "NO");
    return true;
#else
    LOGI("👁️ Este build no incluye visión (mtmd)");
    setVisionStatus("esta versión de la app se compiló SIN la visión de la CPU (mtmd de llama.cpp no se incluyó al compilar)");
    return false;
#endif
}

static void freeEngine() {
    freeVision();
    g_cachedTokens.clear();
    g_snapState.clear(); g_snapState.shrink_to_fit(); g_snapTokens.clear();
#ifdef CUMULUS_HAS_JINJA
    g_jinja.reset();
#endif
    setTemplateStatus("sin modelo");
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    unpinCpuThreadsLocked();   // 📌 (antes de liberar el contexto)
    if (g_ctx)     { llama_free(g_ctx);             g_ctx = nullptr; }
    if (g_model)   { llama_model_free(g_model);     g_model = nullptr; }
    g_modelLoaded = false;
    LOGD("Motor liberado");
}

// ✅ COMPATIBILIDAD DE API: llama_load_model_from_file fue renombrada a
//    llama_model_load_from_file en el PR #11063 de llama.cpp.
//    Tags nuevos (ej. b9222) usan la nueva API; tags viejos (ej. b4618) usan la vieja.
static llama_model* loadModelFile(const char* path, const llama_model_params& params) {
#ifdef CUMULUS_USE_NEW_LOAD_API
    return llama_model_load_from_file(path, params);
#else
    return llama_load_model_from_file(path, params);
#endif
}

// ✅ COMPATIBILIDAD DE API: llama_kv_cache_clear fue reemplazada por el nuevo
//    sistema de memoria (llama_get_memory + llama_memory_clear) en tags nuevos
//    de llama.cpp (ej. b9222). Tags viejos siguen usando llama_kv_cache_clear.

// Borra la memoria del motor desde la posición p0 en adelante. Devuelve false si no se puede.
static bool removeKvFrom(llama_context* ctx, int p0) {
#ifdef CUMULUS_USE_MEMORY_API
    return llama_memory_seq_rm(llama_get_memory(ctx), 0, p0, -1);
#else
    return llama_kv_cache_seq_rm(ctx, 0, p0, -1);
#endif
}

// Borra la memoria del motor (sin tocar la foto 📸)
static void clearKvMemoryOnly(llama_context* ctx) {
    g_cachedTokens.clear();
#ifdef CUMULUS_USE_MEMORY_API
    llama_memory_clear(llama_get_memory(ctx), true);
#else
    llama_kv_cache_clear(ctx);
#endif
}

static void clearKvCache(llama_context* ctx) {
    g_snapState.clear(); g_snapState.shrink_to_fit();
    g_snapTokens.clear();
    clearKvMemoryOnly(ctx);
}

// 📸 Vuelve a la foto si esta conversación empieza igual que la de la foto. Devuelve cuántos tokens quedan leídos (0 = no se pudo).
static size_t restoreSnapshot(llama_context* ctx, const std::vector<llama_token>& tokens) {
    const size_t m = g_snapTokens.size();
    if (m == 0 || g_snapState.empty() || m >= tokens.size()) return 0;
    if (!std::equal(g_snapTokens.begin(), g_snapTokens.end(), tokens.begin())) return 0;
    clearKvMemoryOnly(ctx);
    const size_t got = llama_state_seq_set_data(ctx, g_snapState.data(), g_snapState.size(), 0);
    if (got == 0) {
        LOGE("📸 No se pudo volver a la foto de la memoria: se relee todo");
        clearKvCache(ctx);
        return 0;
    }
    return m;
}

// 📸 Saca la foto de la memoria (lo leído hasta ahora). Si es demasiado grande (> 512 MB) no se guarda.
static void takeSnapshot(llama_context* ctx, const std::vector<llama_token>& tokens) {
    const size_t sz = llama_state_seq_get_size(ctx, 0);
    if (sz == 0 || sz > (size_t)512 * 1024 * 1024) { g_snapState.clear(); g_snapTokens.clear(); return; }
    g_snapState.resize(sz);
    const size_t wrote = llama_state_seq_get_data(ctx, g_snapState.data(), sz, 0);
    if (wrote == 0) { g_snapState.clear(); g_snapTokens.clear(); return; }
    g_snapState.resize(wrote);
    g_snapTokens = tokens;
}

// ============================================================================
// Carga del modelo con enrutado CPU / GPU / NPU
// ============================================================================
static jboolean loadModelLocked(const std::string& path) {
    auto t0 = std::chrono::steady_clock::now();

    LOGI("═══════════════════════════════════════════════════");
    LOGI("Cargando modelo: %s", path.c_str());
    LOGI("Backend seleccionado: %s", g_backend.c_str());
    LOGI("Parámetros: ctx=%d, temp=%.2f", g_nCtx, g_temp);
    LOGI("═══════════════════════════════════════════════════");

    if (!validateGgufFile(path)) {
        LOGE("❌ Archivo GGUF inválido");
        return JNI_FALSE;
    }

    freeEngine();
    g_modelName = fileNameOf(path);

    if (!g_backendInited) {
        llama_backend_init();
        g_backendInited = true;
        logAvailableBackends();
    }

    llama_model_params mparams = llama_model_default_params();

    const bool npuReq = (g_backend.find("NPU") != std::string::npos);
    const bool gpuReq = (g_backend.find("GPU") != std::string::npos);
    g_npuRequested = npuReq;

    int gpuLayers = 0;

    // Dispositivos elegidos (NPU = solo HTP, GPU = solo Vulkan): así no se mezclan
    static ggml_backend_dev_t s_selDevices[8] = { nullptr };
    int nSel = 0;
#ifdef CUMULUS_HAS_GGML_BACKEND
    auto pickDevices = [&](const char* prefix) {
        nSel = 0;
        const size_t nd = ggml_backend_dev_count();
        for (size_t i = 0; i < nd && nSel < 7; i++) {
            ggml_backend_dev_t d = ggml_backend_dev_get(i);
            const char* name = ggml_backend_dev_name(d);
            if (name && strncasecmp(name, prefix, strlen(prefix)) == 0) {
                s_selDevices[nSel++] = d;
                LOGI("   → dispositivo elegido: %s (%s)", name, ggml_backend_dev_description(d));
            }
        }
        s_selDevices[nSel] = nullptr;
    };
#endif

    if (npuReq) {
        NpuStatus st = detectNpu();
#ifdef CUMULUS_HAS_HEXAGON
        pickDevices("HTP");
        if (nSel > 0) {
            gpuLayers = 999;
            LOGI("⚡ Enrutando TODAS las capas al Hexagon NPU (%d sesión/es HTP)", nSel);
        } else {
            LOGE("⚡ NPU solicitada pero ggml-hexagon no registró ningún HTP (SoC=%s, FastRPC=%s) → CPU",
                 st.soc.c_str(), st.hardware ? "sí" : "no");
        }
#else
        LOGI("⚡ NPU solicitada, pero este build aún no incluye GGML_HEXAGON");
#endif
        if (gpuLayers == 0) {
            // OpenCL resultó lento con varios modelos: la NPU sin Hexagon cae a CPU
            LOGI("⚡→💻 Fallback: NPU se ejecuta en CPU");
        }
    } else if (gpuReq) {
#ifdef CUMULUS_HAS_GPU
        gpuLayers = 999;
#ifdef CUMULUS_HAS_GGML_BACKEND
        pickDevices("Vulkan");
        if (nSel == 0) gpuLayers = 0;
#endif
        LOGI("🎮 Offloading completo a %s", CUMULUS_GPU_LABEL);
#else
        LOGE("⚠️ Usuario pidió GPU pero no hay GPU compilada, usando CPU");
#endif
    } else {
        LOGI("💻 Configurando para CPU solamente");
    }

    mparams.n_gpu_layers = gpuLayers;
    bool usingGpu = (gpuLayers > 0);
    // 💻 CPU pura: sin ningún dispositivo GPU (si no, OpenCL igual se mete y lo frena)
    static ggml_backend_dev_t s_noDevices[1] = { nullptr };
    if (!usingGpu) mparams.devices = s_noDevices;
    else if (nSel > 0) mparams.devices = s_selDevices;

    LOGI("Cargando modelo en memoria...");
    // ✅ Usa el adaptador que detecta automáticamente la API correcta del tag
    g_model = loadModelFile(path.c_str(), mparams);
    if (!g_model && usingGpu) {
        LOGE("⚠️ Falló la carga GPU; reintentando el mismo GGUF en CPU");
        mparams.n_gpu_layers = 0;
        mparams.devices = s_noDevices;
        usingGpu = false;
        g_model = loadModelFile(path.c_str(), mparams);
    }
    if (!g_model) {
        LOGE("❌ Error al cargar modelo: arquitectura no soportada o archivo corrupto");
        return JNI_FALSE;
    }
    LOGI("✅ Modelo cargado en memoria");

    llama_context_params cparams = llama_context_default_params();
    // 📏 El contexto que elegiste en la app (hasta 20 000), pero nunca más del máximo con que se entrenó el modelo
    int trainCtx = (int)llama_model_n_ctx_train(g_model);
    int maxCtx = trainCtx > 0 ? std::min(trainCtx, 20000) : 20000;
    cparams.n_ctx = (uint32_t)std::max(256, std::min(maxCtx, g_nCtx));
    LOGI("Contexto: %d tokens (elegido %d · máximo del modelo %d)", (int)cparams.n_ctx, g_nCtx, trainCtx);

    unsigned hw = std::thread::hardware_concurrency();
    // 🧵 (26-nov-2026) CPU: 6 hilos para leer y 6 para escribir en todos los modos (chat, avatar, avatar visión y voz a voz):
    //    quedan 2 núcleos libres siempre. Antes: 8 y 8 (y 7 y 6 con avatar visión).
    // 🧵 (3-dic-2026) CPU: 4 hilos para leer y 4 para escribir: menos calor sin perder tanta velocidad.
    //    Antes: 6 y 6.
    unsigned availableThreads = hw > 1 ? hw : 2;
    cparams.n_threads = (int)std::min(4u, std::max(1u, availableThreads));         // escribir
    cparams.n_threads_batch = (int)std::min(4u, std::max(1u, availableThreads));   // leer
    cparams.n_batch = usingGpu ? 256 : 1024;
    // En CPU no se manda nada a la GPU
    if (!usingGpu) cparams.op_offload = false;
    // En GPU/NPU se leen trozos pequeños: evita que el driver corte por tiempo
    cparams.n_ubatch = usingGpu ? 64 : 512;
    LOGI("Usando %d hilos para escribir y %d para leer", (int)cparams.n_threads, (int)cparams.n_threads_batch);

    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx && usingGpu) {
        LOGE("⚠️ Falló el contexto GPU; reintentando modelo y contexto en CPU");
        llama_model_free(g_model);
        g_model = nullptr;
        mparams.n_gpu_layers = 0;
        mparams.devices = s_noDevices;
        usingGpu = false;
        g_model = loadModelFile(path.c_str(), mparams);
        if (g_model) g_ctx = llama_init_from_model(g_model, cparams);
    }
    if (!g_ctx) {
        LOGE("❌ No se pudo crear el contexto");
        llama_model_free(g_model);
        g_model = nullptr;
        return JNI_FALSE;
    }
    g_lastUsedGpu = usingGpu;
    // ⏹️ ■ corta también mientras lee el mensaje o la foto (no solo mientras escribe)
    llama_set_abort_callback(g_ctx, stopAbortCallback, nullptr);
    // 📌 (3-dic-2026) Solo en CPU: los 4 hilos amarrados a 2 núcleos prime + 2 de los siguientes
    if (!usingGpu) pinCpuThreadsLocked((int)cparams.n_threads);

    rebuildChatSamplerLocked();

    g_modelLoaded = true;
    loadModelTemplateLocked();
    initVisionLocked();
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - t0).count();

    LOGI("═══════════════════════════════════════════════════");
    LOGI("✅ MODELO CARGADO en %ld ms", (long)ms);
    LOGI("Hardware real: %s",
         g_npuRequested ? (g_lastUsedGpu ? "⚡ NPU/HTP (o fallback GPU)" : "⚡→💻 fallback CPU")
                        : (g_lastUsedGpu ? "🎮 GPU" : "💻 CPU (NEON)"));
    LOGI("═══════════════════════════════════════════════════");
    return JNI_TRUE;
}

// 🎛️ Arma el muestreo del chat con TUS ajustes (se vuelve a armar cuando los cambias en ⚙️)
static void rebuildChatSamplerLocked() {
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    g_sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    // ⚡ top-k primero: así no se ordena todo el vocabulario (150 mil palabras) en cada token (0 = sin límite)
    if (g_topK > 0) llama_sampler_chain_add(g_sampler, llama_sampler_init_top_k(g_topK));
    if (g_topP < 0.999f) llama_sampler_chain_add(g_sampler, llama_sampler_init_top_p(g_topP, 1));
    if (g_minP > 0.0001f) llama_sampler_chain_add(g_sampler, llama_sampler_init_min_p(g_minP, 1));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_temp(g_temp));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    LOGI("🎛️ Muestreo: temp=%.2f top_k=%d top_p=%.2f min_p=%.2f · stops=%d · plantilla=%s",
         g_temp, g_topK, g_topP, g_minP, (int)g_userStops.size(), g_chatTemplate.empty() ? "del modelo" : g_chatTemplate.c_str());
}

static jboolean loadModelCommon(const std::string& path) {
    std::lock_guard<std::mutex> lock(g_mutex);
    phaseBegin("Cargando el modelo " + fileNameOf(path) + " en " + g_backend);
    const jboolean ok = loadModelLocked(path);
    phaseEnd();
    return ok;
}

static jboolean configureAndLoadModelCommon(
        const std::string& path,
        const std::string& backend,
        int ctx,
        float temp) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_backend = backend;
    g_nCtx = ctx;
    g_temp = temp;
    LOGI("Configuración atómica: backend=%s, ctx=%d, temp=%.2f",
         g_backend.c_str(), g_nCtx, g_temp);
    phaseBegin("Cargando el modelo " + fileNameOf(path) + " en " + backend + " (contexto " + std::to_string(ctx) + ")");
    const jboolean ok = loadModelLocked(path);
    phaseEnd();
    return ok;
}

// ============================================================================
// 💬 FORMATO DE CHAT
// Usa la plantilla de chat oficial que trae el propio modelo (dentro del GGUF),
// así el modelo sabe exactamente dónde termina su turno. Si el modelo no trae
// plantilla, se usa el formato genérico anterior como respaldo.
// ============================================================================
// 💬 Lee la plantilla de chat que trae el GGUF (tokenizer.chat_template, en Jinja) y la deja lista.
//    Así CADA modelo usa sus propias etiquetas, sea de la familia que sea.
static void loadModelTemplateLocked() {
#ifdef CUMULUS_HAS_JINJA
    g_jinja.reset();
    const char* tmpl = g_model ? llama_model_chat_template(g_model, nullptr) : nullptr;
    if (tmpl == nullptr || *tmpl == 0) {
        setTemplateStatus("el GGUF no trae plantilla: se usa la de su familia");
        LOGI("💬 El GGUF no trae plantilla: se usa la de su familia");
        return;
    }
    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    auto tokText = [&](llama_token t) -> std::string {
        if (t < 0) return "";
        const char* txt = llama_vocab_get_text(vocab, t);
        return txt ? std::string(txt) : std::string();
    };
    std::string err;
    g_jinja = cumulus::jinjaCompile(tmpl, tokText(llama_vocab_bos(vocab)), tokText(llama_vocab_eos(vocab)), &err);
    if (g_jinja) {
        const std::string st = "plantilla del GGUF (Jinja) · " + cumulus::jinjaInfo(*g_jinja);
        setTemplateStatus(st);
        LOGI("💬 Plantilla propia del modelo lista: %s", st.c_str());
    } else {
        const std::string st = "no se pudo leer la plantilla del GGUF (" + err.substr(0, 120) + "): se usa la detección de llama.cpp";
        setTemplateStatus(st);
        LOGE("💬 %s", st.c_str());
    }
#else
    setTemplateStatus("plantilla del modelo (detección de llama.cpp)");
#endif
}

// Usa la plantilla Jinja del GGUF. false = no hay o falló (se usa el método anterior).
static bool renderModelTemplateLocked(const std::string& system, const std::vector<std::string>& roles,
                                      const std::vector<std::string>& contents, std::string& out) {
#ifdef CUMULUS_HAS_JINJA
    if (!g_jinja || !g_chatTemplate.empty()) return false;
    std::string err;
    if (!cumulus::jinjaRender(*g_jinja, system, roles, contents, true, !g_noThink, out, &err)) {
        LOGE("💬 La plantilla del GGUF falló (%s): se usa el método anterior", err.c_str());
        return false;
    }
    // El motor agrega el BOS al convertir a tokens: si la plantilla también lo escribió, se quita (no va dos veces)
    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    const llama_token bos = llama_vocab_bos(vocab);
    if (bos >= 0 && llama_vocab_get_add_bos(vocab)) {
        const char* b = llama_vocab_get_text(vocab, bos);
        if (b && *b && out.compare(0, strlen(b), b) == 0) out.erase(0, strlen(b));
    }
    return true;
#else
    (void)system; (void)roles; (void)contents; (void)out;
    return false;
#endif
}

// Arma la conversación completa (sistema + historial + mensaje nuevo) con la plantilla del modelo
static std::string buildChatPromptMulti(const std::string& system,
                                        const std::vector<std::string>& roles,
                                        const std::vector<std::string>& contents) {
    {
        std::string viaJinja;
        if (renderModelTemplateLocked(system, roles, contents, viaJinja)) return viaJinja;
    }
#ifdef CUMULUS_HAS_CHAT_TEMPLATE
    const char* tmpl = g_chatTemplate.empty() ? llama_model_chat_template(g_model, nullptr) : g_chatTemplate.c_str();
    if (tmpl != nullptr) {
        std::vector<llama_chat_message> msgs;
        msgs.push_back({ "system", system.c_str() });
        size_t total = system.size();
        for (size_t i = 0; i < roles.size() && i < contents.size(); i++) {
            msgs.push_back({ roles[i].c_str(), contents[i].c_str() });
            total += contents[i].size();
        }
        std::vector<char> buf(total + 4096);
        int32_t len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t)buf.size());
        if (len > (int32_t)buf.size()) {
            buf.resize((size_t)len + 1);
            len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t)buf.size());
        }
        if (len > 0) return std::string(buf.data(), (size_t)len);
        LOGE("⚠️ Plantilla del modelo no soportada; usando formato genérico");
    }
#endif
    std::string out = "### Sistema:\n" + system + "\n\n";
    for (size_t i = 0; i < roles.size() && i < contents.size(); i++) {
        out += (roles[i] == "assistant" ? "### Asistente:\n" : "### Usuario:\n") + contents[i] + "\n\n";
    }
    return out + "### Asistente:\n";
}

// allowJinja=true: plantilla propia del GGUF (texto y también fotos/audios)
static std::string buildChatPrompt(const std::string& system, const std::string& user, bool allowJinja = true) {
    if (allowJinja) {
        std::string viaJinja;
        if (renderModelTemplateLocked(system, {"user"}, {user}, viaJinja)) return viaJinja;
    }
#ifdef CUMULUS_HAS_CHAT_TEMPLATE
    const char* tmpl = g_chatTemplate.empty() ? llama_model_chat_template(g_model, nullptr) : g_chatTemplate.c_str();
    if (tmpl != nullptr) {
        llama_chat_message msgs[2] = {
            { "system", system.c_str() },
            { "user",   user.c_str()   },
        };
        std::vector<char> buf(system.size() + user.size() + 2048);
        int32_t len = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t)buf.size());
        if (len > (int32_t)buf.size()) {
            buf.resize((size_t)len + 1);
            len = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t)buf.size());
        }
        if (len > 0) {
            LOGI("💬 Usando la plantilla de chat oficial del modelo");
            return std::string(buf.data(), (size_t)len);
        }
        LOGE("⚠️ Plantilla del modelo no soportada; usando formato genérico");
    } else {
        LOGI("ℹ️ El modelo no trae plantilla de chat; usando formato genérico");
    }
#endif
    return "### Sistema:\n" + system + "\n\n### Usuario:\n" + user + "\n\n### Asistente:\n";
}

// Corta la respuesta si el modelo empieza a escribir un turno nuevo por su cuenta
static bool cutAtStopSequence(std::string& text) {
    static const char* STOPS[] = {
        "### Usuario", "### Sistema", "### Asistente", "###Usuario",
        "\nUsuario:", "\nUser:", "\nTú:",
        "<|im_start|>", "<|im_end|>", "<|endoftext|>", "<|eot_id|>",
        "<|start_header_id|>", "<end_of_turn>", "<start_of_turn>"
    };
    size_t cut = std::string::npos;
    for (const char* s : STOPS) {
        size_t p = text.find(s);
        if (p != std::string::npos && p < cut) cut = p;
    }
    // 🛑 Tus stop tokens (⚙️ → Configuración del modelo)
    for (const std::string& s : g_userStops) {
        if (s.empty()) continue;
        size_t p = text.find(s);
        if (p != std::string::npos && p < cut) cut = p;
    }
    if (cut == std::string::npos) return false;
    text.erase(cut);
    return true;
}

static void trimSpaces(std::string& text) {
    const char* WS = " \t\r\n";
    size_t start = text.find_first_not_of(WS);
    if (start == std::string::npos) { text.clear(); return; }
    size_t end = text.find_last_not_of(WS);
    text = text.substr(start, end - start + 1);
}

// Genera la respuesta token por token (texto e imagen usan lo mismo)
// ⚡ Streaming: envía el texto parcial a Kotlin mientras se genera
// 📊 Medición de la última respuesta (para ver dónde se va el tiempo)
static int g_statPromptTok = 0, g_statGenTok = 0;
static long g_statPromptMs = 0, g_statGenMs = 0;

static JNIEnv* g_streamEnv = nullptr;
static jobject g_streamObj = nullptr;
static jmethodID g_streamMethod = nullptr;

static void streamPartial(const std::string& text) {
    if (!g_streamEnv || !g_streamObj || !g_streamMethod) return;
    // No cortar un carácter UTF-8 a la mitad
    size_t len = text.size();
    size_t i = len;
    int back = 0;
    while (i > 0 && back < 4 && (((unsigned char)text[i - 1]) & 0xC0) == 0x80) { i--; back++; }
    if (i > 0) {
        unsigned char lead = (unsigned char)text[i - 1];
        int need = (lead >= 0xF0) ? 4 : (lead >= 0xE0) ? 3 : (lead >= 0xC0) ? 2 : 1;
        if (need > 1 && back + 1 < need) len = i - 1;
    }
    jbyteArray arr = g_streamEnv->NewByteArray((jsize)len);
    if (!arr) return;
    g_streamEnv->SetByteArrayRegion(arr, 0, (jsize)len, (const jbyte*)text.data());
    g_streamEnv->CallVoidMethod(g_streamObj, g_streamMethod, arr);
    if (g_streamEnv->ExceptionCheck()) g_streamEnv->ExceptionClear();
    g_streamEnv->DeleteLocalRef(arr);
}

// 👁️ Muestreo para FOTOS: lo que recomiendan para modelos de visión (temperatura baja, min_p 0.15 y una
//    penalización suave de repetición 1.05). Con el muestreo del chat (más creativo) los modelos chicos con
//    visión se ponían a repetir la descripción o a escribir letras raras, y la cámara parecía congelada.
//    (La firma de llama_sampler_init_penalties cambió entre versiones de llama.cpp: sirve con las dos.)
template <typename Fn>
static auto penaltiesCompat(Fn fn, int32_t nVocab, int) -> decltype(fn(nVocab, 64, 1.05f, 0.0f, 0.0f)) {
    return fn(nVocab, 64, 1.05f, 0.0f, 0.0f);
}
template <typename Fn>
static auto penaltiesCompat(Fn fn, int32_t, long) -> decltype(fn(64, 1.05f, 0.0f, 0.0f)) {
    return fn(64, 1.05f, 0.0f, 0.0f);
}

static llama_sampler* makeVisionSampler(const llama_vocab* vocab) {
    llama_sampler* s = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(s, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(s, penaltiesCompat(&llama_sampler_init_penalties, llama_vocab_n_tokens(vocab), 0));
    llama_sampler_chain_add(s, llama_sampler_init_min_p(0.15f, 1));
    llama_sampler_chain_add(s, llama_sampler_init_temp(std::min(g_temp, 0.2f)));
    llama_sampler_chain_add(s, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    return s;
}

static std::string generateReply(const llama_vocab* vocab, int generationLimit,
                                 std::vector<llama_token>* generated = nullptr,
                                 llama_sampler* sampler = nullptr) {
    std::string result;
    char buf[256];
    llama_sampler* smpl = sampler ? sampler : g_sampler;
    for (int i = 0; i < generationLimit; i++) {
        if (g_stopRequested.load()) { LOGI("⏹️ Detenido por el usuario"); break; }
        llama_token tok = llama_sampler_sample(smpl, g_ctx, -1);
        if (tok < 0) break;
        if (llama_vocab_is_eog(vocab, tok)) break;
        // special=false: no mostrar tokens de control (<|im_end|>, etc.)
        int32_t written = llama_token_to_piece(vocab, tok, buf, sizeof(buf), 0, false);
        if (written < 0) break;
        result.append(buf, (size_t)written);

        // ✋ Si el modelo empieza a inventar otro turno, se corta ahí
        if (cutAtStopSequence(result)) {
            LOGI("✋ Turno inventado detectado: respuesta cortada");
            break;
        }
        // 🌐 La IA pidió una búsqueda o abrir una página: se detiene para que la app lo haga
        {
            size_t tb = result.find("</buscar>");
            size_t ta = result.find("</abrir>");
            size_t te = std::min(tb, ta);
            if (te != std::string::npos) {
                result.erase(te + (te == tb ? 9 : 8));
                break;
            }
        }

        llama_batch next = llama_batch_get_one(&tok, 1);
        if (llama_decode(g_ctx, next) != 0) break;
        if (generated) generated->push_back(tok);
        if (i % 3 == 2) streamPartial(result);
    }
    trimSpaces(result);
    return result;
}

static jstring runInferenceCommon(JNIEnv* env, const std::string& prompt) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_modelLoaded || !g_ctx || !g_model || !g_sampler) {
        LOGE("Intento de inferencia sin modelo cargado");
        return env->NewStringUTF("⚠️ Motor sin modelo cargado todavía.");
    }

    auto t0 = std::chrono::steady_clock::now();
    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    const uint32_t nCtx = llama_n_ctx(g_ctx);
    const int maxGen = g_maxGen;

    const std::string formattedPrompt = buildChatPrompt(g_systemPrompt, prompt);
    std::vector<llama_token> tokens((size_t)nCtx);
    int n = llama_tokenize(vocab, formattedPrompt.c_str(), (int32_t)formattedPrompt.size(),
                           tokens.data(), (int32_t)tokens.size(), true, true);
    if (n <= 0) {
        LOGE("Error al tokenizar prompt");
        return env->NewStringUTF("⚠️ No se pudo procesar el mensaje.");
    }
    if ((uint32_t)n + 1 >= nCtx) {
        LOGE("Prompt demasiado largo: %d tokens", n);
        return env->NewStringUTF("⚠️ Mensaje demasiado largo para el contexto.");
    }
    const int generationLimit = std::min(maxGen, (int)nCtx - n - 1);
    tokens.resize(n);

    clearKvCache(g_ctx);

    // El mensaje se lee por partes (textos largos de internet o archivos
    // pueden superar el tamaño de lote del motor)
    const int nBatch = std::max(32, (int)llama_n_batch(g_ctx));
    for (int pos = 0; pos < n; pos += nBatch) {
        const int len = std::min(nBatch, n - pos);
        llama_batch batch = llama_batch_get_one(tokens.data() + pos, len);
        if (llama_decode(g_ctx, batch) != 0) {
            if (g_stopRequested.load()) { clearKvCache(g_ctx); return env->NewStringUTF(""); }   // ⏹️ detenido
            LOGE("Error en llama_decode (parte %d)", pos / nBatch);
            return env->NewStringUTF("⚠️ Error del motor al leer el mensaje.");
        }
    }

    std::string result = generateReply(vocab, generationLimit);
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - t0).count();
    LOGI("Inferencia en %ld ms: '%s'", (long)ms, result.c_str());

    if (result.empty()) result = "(el modelo no generó respuesta)";
    return toJString(env, result);
}


#ifdef CUMULUS_HAS_MTMD
// Carga una imagen o un audio sin depender de las funciones "helper" de mtmd,
// que cambian de forma entre versiones de llama.cpp
static mtmd_bitmap* loadMediaBitmap(mtmd_context* ctx, const std::string& path) {
    // 1) ¿Es audio? (miniaudio detecta wav/mp3/flac)
    if (mtmd_support_audio(ctx)) {
        const int sampleRate = mtmd_get_audio_sample_rate(ctx);
        if (sampleRate > 0) {
            ma_decoder_config cfg = ma_decoder_config_init(ma_format_f32, 1, (ma_uint32)sampleRate);
            ma_decoder dec;
            if (ma_decoder_init_file(path.c_str(), &cfg, &dec) == MA_SUCCESS) {
                std::vector<float> pcm;
                float chunk[4096];
                for (;;) {
                    ma_uint64 got = 0;
                    if (ma_decoder_read_pcm_frames(&dec, chunk, 4096, &got) != MA_SUCCESS || got == 0) break;
                    pcm.insert(pcm.end(), chunk, chunk + got);
                }
                ma_decoder_uninit(&dec);
                if (!pcm.empty()) {
                    LOGI("🎧 Audio decodificado: %zu muestras a %d Hz", pcm.size(), sampleRate);
                    return mtmd_bitmap_init_from_audio(pcm.size(), pcm.data());
                }
            }
        }
    }
    // 2) Imagen (stb_image), convertida a RGB
    int w = 0, h = 0, ch = 0;
    unsigned char* rgb = stbi_load(path.c_str(), &w, &h, &ch, 3);
    if (!rgb) return nullptr;
    LOGI("👁️ Imagen decodificada: %dx%d", w, h);
    phaseStep("Foto decodificada: " + std::to_string(w) + "x" + std::to_string(h));
    mtmd_bitmap* bmp = mtmd_bitmap_init((uint32_t)w, (uint32_t)h, rgb);
    stbi_image_free(rgb);
    return bmp;
}
#endif

// ============================================================================
// 👁️ INFERENCIA CON IMAGEN(ES) (modelos de visión + mmproj)
// ============================================================================
// Acepta varias imágenes/audios a la vez (cada uno con su marcador)
static jstring runInferenceWithMediaListCommon(JNIEnv* env, const std::string& prompt,
                                               const std::vector<std::string>& paths) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_modelLoaded || !g_ctx || !g_model || !g_sampler) {
        return env->NewStringUTF("⚠️ Motor sin modelo cargado todavía.");
    }
#ifdef CUMULUS_HAS_MTMD
    if (!g_mtmd) {
        return env->NewStringUTF("⚠️ No hay mmproj cargado. Elige el mmproj de este modelo en Configuración.");
    }
    if (paths.empty()) return env->NewStringUTF("⚠️ No hay archivos adjuntos.");
    phaseBegin("Mirando " + std::to_string(paths.size()) + " archivo(s) con " + g_modelName + " + " +
               fileNameOf(g_mmprojPath) + " · contexto " + std::to_string(llama_n_ctx(g_ctx)));
    struct PhaseEndGuard { ~PhaseEndGuard() { phaseEnd(); } } phaseGuard;   // terminó (bien o con aviso): se borra
    auto t0 = std::chrono::steady_clock::now();
    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    const uint32_t nCtx = llama_n_ctx(g_ctx);

    std::vector<mtmd_bitmap*> bmps;
    int nAudio = 0, nImages = 0;
    auto freeAll = [&]() { for (auto* b : bmps) mtmd_bitmap_free(b); bmps.clear(); };
    for (const auto& path : paths) {
        // Sirve para imágenes (jpg/png/bmp/gif) y audio (wav/mp3/flac)
        mtmd_bitmap* bmp = loadMediaBitmap(g_mtmd, path);
        if (!bmp) {
            LOGE("📎 No se pudo leer el archivo: %s", path.c_str());
            continue;
        }
        const bool isAudio = mtmd_bitmap_is_audio(bmp);
        if ((isAudio && !mtmd_support_audio(g_mtmd)) || (!isAudio && !mtmd_support_vision(g_mtmd))) {
            LOGE("📎 Tipo no soportado por este mmproj: %s", path.c_str());
            mtmd_bitmap_free(bmp);
            continue;
        }
        if (isAudio) nAudio++; else nImages++;
        bmps.push_back(bmp);
    }
    if (bmps.empty()) {
        return env->NewStringUTF("⚠️ Este modelo/mmproj no pudo leer esos archivos (formato no soportado).");
    }
    LOGI("📎 Multimodal: %d imagen(es), %d audio(s)", nImages, nAudio);

    std::string markers;
    for (size_t m = 0; m < bmps.size(); m++) {
        if (bmps.size() > 1) markers += "Archivo " + std::to_string(m + 1) + ": ";
        markers += std::string(mtmd_default_marker()) + "\n";
    }
    const std::string defaultAsk = nAudio > 0 && nImages == 0
        ? std::string(nAudio > 1 ? "Transcribe y resume estos audios." : "Transcribe y resume este audio.")
        : std::string(nImages > 1 ? "Describe estas imágenes." : "Describe esta imagen.");
    const std::string userText = markers + (prompt.empty() ? defaultAsk : prompt);
    // 💬 Las fotos usan la plantilla PROPIA del GGUF (Jinja), igual que el texto. Antes iban con la lista interna
    //    de llama.cpp, que no conoce Gemma 4: armaba «### Sistema / ### Usuario» y el modelo respondía peor.
    //    Si la plantilla del GGUF falla (o elegiste una fija en ⚙️), se usa el método de antes.
    const std::string formatted = buildChatPrompt(g_systemPrompt, userText, true);
    LOGI("👁️ Plantilla de la foto: %s", formatted.find("### Usuario") != std::string::npos ? "formato genérico" : "la del modelo");

    mtmd_input_text txt{};
    txt.text = formatted.c_str();
    txt.text_len = formatted.size();   // 🩹 sin el largo, llama.cpp no encontraba la marca de la foto (código 2)
    txt.add_special = true;
    txt.parse_special = true;

    phaseStep("Preparando la foto para el modelo");
    // 🩺 Medidas de lo que se le pasa al motor (si falla, salen en el aviso)
    std::string sizes;
    for (auto* b : bmps) {
        if (!sizes.empty()) sizes += ", ";
        sizes += mtmd_bitmap_is_audio(b) ? std::string("audio") :
            std::to_string(mtmd_bitmap_get_nx(b)) + "×" + std::to_string(mtmd_bitmap_get_ny(b));
    }
    mtmd_input_chunks* chunks = mtmd_input_chunks_init();
    std::vector<const mtmd_bitmap*> cbmps(bmps.begin(), bmps.end());
    int32_t res = mtmd_tokenize(g_mtmd, chunks, &txt, cbmps.data(), cbmps.size());
    if (res == 1) {
        // La plantilla de chat del modelo perdió la marca de la imagen: se reintenta con el formato simple
        LOGE("👁️ mtmd_tokenize falló (1): reintento con formato simple");
        mtmd_input_chunks_free(chunks);
        chunks = mtmd_input_chunks_init();
        const std::string simple = "### Sistema:\n" + g_systemPrompt + "\n\n### Usuario:\n" + userText + "\n\n### Asistente:\n";
        txt.text = simple.c_str();
        txt.text_len = simple.size();
        res = mtmd_tokenize(g_mtmd, chunks, &txt, cbmps.data(), cbmps.size());
    }
    freeAll();
    if (res != 0) {
        mtmd_input_chunks_free(chunks);
        LOGE("👁️ mtmd_tokenize falló: %d", res);
        // 🩺 El motivo exacto que dio llama.cpp + las medidas de la foto + lo que entiende el mmproj
        std::string why = recentEngineErrors();
        std::string msg = res == 2
            ? "⚠️ No se pudo procesar la imagen: el mmproj no pudo preparar la foto (código 2)."
            : "⚠️ No se pudo procesar la imagen (código 1): el modelo no dejó lugar para la foto.";
        msg += "\n\n🩺 Lo que dijo el motor:\n";
        msg += "  · foto que recibió: " + (sizes.empty() ? std::string("(ninguna)") : sizes) + "\n";
        msg += std::string("  · el mmproj entiende: imágenes ") + (mtmd_support_vision(g_mtmd) ? "SÍ" : "NO") +
               " · audio " + (mtmd_support_audio(g_mtmd) ? "SÍ" : "NO") + "\n";
        msg += "  · modelo «" + g_modelName + "» + «" + fileNameOf(g_mmprojPath) + "»\n";
        msg += why.empty() ? std::string("  · llama.cpp no dio más detalles\n") : why;
        return toJString(env, msg);
    }

    const size_t nTokens = mtmd_helper_get_n_tokens(chunks);
    if (nTokens + 16 >= nCtx) {
        mtmd_input_chunks_free(chunks);
        LOGE("👁️ Adjuntos + texto = %zu tokens, contexto = %u", nTokens, nCtx);
        return env->NewStringUTF("⚠️ Los adjuntos no caben en el contexto. Sube CONTEXTO (16384 o más para varias imágenes) o envía menos.");
    }

    // 🛡️ Algunos modelos (Gemma 3 / Gemma 4 grandes) leen la foto entera de una sola vez. Si no cabe en el
    //    lote del motor, llama.cpp cierra la app (GGML_ASSERT): ahora se avisa en vez de cerrarse.
    {
        const size_t nUbatch = (size_t)llama_n_ubatch(g_ctx);
        const size_t nChunks = mtmd_input_chunks_size(chunks);
        for (size_t i = 0; i < nChunks; i++) {
            const mtmd_input_chunk* c = mtmd_input_chunks_get(chunks, i);
            if (mtmd_input_chunk_get_type(c) == MTMD_INPUT_CHUNK_TYPE_TEXT) continue;
            const size_t nImg = mtmd_input_chunk_get_n_tokens(c);
            if (mtmd_decode_use_non_causal(g_mtmd, c) && nImg > nUbatch) {
                mtmd_input_chunks_free(chunks);
                LOGE("👁️ La foto pide %zu tokens de una vez y el lote es de %zu", nImg, nUbatch);
                return env->NewStringUTF("⚠️ Este modelo necesita leer la foto de una sola vez y no cabe en el motor. Prueba en CPU o con un modelo más pequeño.");
            }
        }
    }

    clearKvCache(g_ctx);
    llama_pos newPast = 0;
    g_clipEvalCount.store(0);
    LOGI("👁️ Leyendo la foto: %zu tokens (contexto %u)", nTokens, nCtx);
    phaseStep("Mirando la foto: " + std::to_string(nTokens) + " tokens (visión + modelo)");
    pinThisThreadForVision();   // 📌 la visión trabaja en los mismos 4 núcleos
    res = mtmd_helper_eval_chunks(g_mtmd, g_ctx, chunks, 0, 0,
                                  (int32_t)llama_n_batch(g_ctx), true, &newPast);
    mtmd_input_chunks_free(chunks);
    if (res != 0 || g_stopRequested.load()) {
        clearKvCache(g_ctx);
        // ⏹️ Tocaste ■ mientras miraba la foto: se corta al instante (la app muestra «Respuesta detenida»)
        if (g_stopRequested.load()) { LOGI("⏹️ Detenido mientras miraba la foto"); return env->NewStringUTF(""); }
        LOGE("👁️ mtmd_helper_eval_chunks falló: %d", res);
        return env->NewStringUTF("⚠️ Error del motor al leer la imagen.");
    }

    phaseStep("Escribiendo la respuesta");
    auto tRead = std::chrono::steady_clock::now();
    g_statPromptTok = (int)newPast;
    g_statPromptMs = (long)std::chrono::duration_cast<std::chrono::milliseconds>(tRead - t0).count();
    std::vector<llama_token> generated;
    const int generationLimit = std::min(g_maxGen, (int)nCtx - (int)newPast - 1);
    llama_sampler* visionSampler = makeVisionSampler(vocab);
    std::string result = generateReply(vocab, generationLimit, &generated, visionSampler);
    llama_sampler_free(visionSampler);
    g_statGenTok = (int)generated.size();
    g_statGenMs = (long)std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - tRead).count();
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - t0).count();
    LOGI("👁️ Inferencia con imagen en %ld ms (mirar la foto %ld ms): '%s'", (long)ms, g_statPromptMs, result.c_str());
    if (result.empty() && g_stopRequested.load()) return env->NewStringUTF("");
    if (result.empty()) result = "(el modelo no generó respuesta)";
    return toJString(env, result);
#else
    (void)prompt; (void)paths;
    return env->NewStringUTF("⚠️ Este build no incluye visión.");
#endif
}

static jstring runInferenceWithImageCommon(JNIEnv* env, const std::string& prompt,
                                           const std::string& imagePath) {
    return runInferenceWithMediaListCommon(env, prompt, std::vector<std::string>{ imagePath });
}

// ============================================================================
// 🧠 CHAT CON MEMORIA: recibe el historial y reutiliza lo ya leído
// ============================================================================
// preformatted: el texto ya armado por la app con la plantilla de ESTE modelo (ChatTemplateFormatter).
//               nullptr = se arma aquí con la plantilla que trae el modelo.
static jstring runChatCommon(JNIEnv* env, jobject thiz, const std::vector<std::string>& roles,
                             const std::vector<std::string>& contents,
                             const std::string* preformatted = nullptr) {
    std::lock_guard<std::mutex> lock(g_mutex);
    struct StreamGuard {
        StreamGuard(JNIEnv* e, jobject o) {
            g_streamEnv = e; g_streamObj = o; g_streamMethod = nullptr;
            if (e && o) {
                jclass cls = e->GetObjectClass(o);
                g_streamMethod = e->GetMethodID(cls, "onNativeToken", "([B)V");
                if (e->ExceptionCheck()) { e->ExceptionClear(); g_streamMethod = nullptr; }
                e->DeleteLocalRef(cls);
            }
        }
        ~StreamGuard() { g_streamEnv = nullptr; g_streamObj = nullptr; g_streamMethod = nullptr; }
    } streamGuard(env, thiz);
    if (!g_modelLoaded || !g_ctx || !g_model || !g_sampler) {
        return env->NewStringUTF("⚠️ Motor sin modelo cargado todavía.");
    }
    auto t0 = std::chrono::steady_clock::now();
    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    const uint32_t nCtx = llama_n_ctx(g_ctx);

    const std::string formatted = preformatted ? *preformatted : buildChatPromptMulti(g_systemPrompt, roles, contents);
    if (preformatted) LOGI("💬 Plantilla armada por la app (%zu letras)", formatted.size());
    std::vector<llama_token> tokens(formatted.size() + 16);
    int n = llama_tokenize(vocab, formatted.c_str(), (int32_t)formatted.size(),
                           tokens.data(), (int32_t)tokens.size(), true, true);
    if (n < 0) {
        tokens.resize((size_t)(-n) + 16);
        n = llama_tokenize(vocab, formatted.c_str(), (int32_t)formatted.size(),
                           tokens.data(), (int32_t)tokens.size(), true, true);
    }
    if (n <= 0) return env->NewStringUTF("⚠️ No se pudo procesar el mensaje.");
    tokens.resize(n);
    if ((uint32_t)n + 16 >= nCtx) {
        LOGE("🧠 Conversación de %d tokens no cabe en %u", n, nCtx);
        return env->NewStringUTF("⚠️ La conversación es demasiado larga para el contexto. Sube CONTEXTO o empieza un chat nuevo.");
    }

    // ¿Cuánto de esta conversación ya está leído en la memoria del motor?
    size_t keep = 0;
    while (keep < g_cachedTokens.size() && keep < tokens.size() && g_cachedTokens[keep] == tokens[keep]) keep++;
    if (keep >= (size_t)n) keep = (size_t)n - 1;   // siempre se lee al menos 1 token
    bool fromSnap = false;
    if (keep < g_cachedTokens.size() || keep == 0) {
        if (keep == 0 || !removeKvFrom(g_ctx, (int)keep)) {
            // Algunos modelos (ej. híbridos) no permiten borrar solo una parte: se vuelve a la foto 📸 del
            // mensaje anterior (si la conversación sigue igual hasta ahí) y, si no, se relee todo
            const size_t snap = restoreSnapshot(g_ctx, tokens);
            if (snap > 0) {
                keep = snap;
                fromSnap = true;
            } else {
                clearKvCache(g_ctx);
                keep = 0;
            }
        }
    }
    LOGI("🧠 Conversación: %d tokens (reutiliza %zu%s, lee %zu nuevos)", n, keep, fromSnap ? " desde la foto 📸" : "", (size_t)n - keep);
    phaseBegin("Respondiendo un mensaje con " + g_modelName + " (" + std::to_string(n) + " tokens)");
    struct PhaseEndGuard { ~PhaseEndGuard() { phaseEnd(); } } phaseGuard;

    const int nBatch = std::max(32, (int)llama_n_batch(g_ctx));
    for (int pos = (int)keep; pos < n; pos += nBatch) {
        const int len = std::min(nBatch, n - pos);
        llama_batch batch = llama_batch_get_one(tokens.data() + pos, len);
        if (llama_decode(g_ctx, batch) != 0) {
            clearKvCache(g_ctx);
            if (g_stopRequested.load()) return env->NewStringUTF("");   // ⏹️ detenido mientras leía
            return env->NewStringUTF("⚠️ Error del motor al leer la conversación.");
        }
    }

    // 📸 Foto de la memoria con todo lo leído (para el próximo mensaje)
    takeSnapshot(g_ctx, tokens);
    auto tRead = std::chrono::steady_clock::now();
    g_statPromptTok = n - (int)keep;
    g_statPromptMs = (long)std::chrono::duration_cast<std::chrono::milliseconds>(tRead - t0).count();
    std::vector<llama_token> generated;
    const int generationLimit = std::min(g_maxGen, (int)nCtx - n - 1);
    std::string result = generateReply(vocab, generationLimit, &generated);
    g_statGenTok = (int)generated.size();
    g_statGenMs = (long)std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - tRead).count();
    g_cachedTokens = tokens;
    g_cachedTokens.insert(g_cachedTokens.end(), generated.begin(), generated.end());

    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - t0).count();
    LOGI("🧠 Respuesta en %ld ms", (long)ms);
    if (result.empty()) result = "(el modelo no generó respuesta)";
    return toJString(env, result);
}

static void setMmprojCommon(const std::string& path) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_mmprojPath = path;
    LOGI("👁️ mmproj seleccionado: %s", path.empty() ? "(ninguno)" : path.c_str());
    if (g_modelLoaded) {
        phaseBegin("Activando la visión (mmproj) " + fileNameOf(path) + " para " + g_modelName);
        initVisionLocked();
        phaseEnd();
    } else freeVision();
}

// "vision", "audio", "vision,audio" o "" según lo que entienda el mmproj
static std::string mediaCapsCommon() {
    std::lock_guard<std::mutex> lock(g_mutex);
    std::string caps;
#ifdef CUMULUS_HAS_MTMD
    if (g_mtmd) {
        if (mtmd_support_vision(g_mtmd)) caps += "vision";
        if (mtmd_support_audio(g_mtmd)) { if (!caps.empty()) caps += ","; caps += "audio"; }
    }
#endif
    return caps;
}

static bool hasVisionCommon() {
    std::lock_guard<std::mutex> lock(g_mutex);
#ifdef CUMULUS_HAS_MTMD
    return g_mtmd != nullptr;
#else
    return false;
#endif
}


// ============================================================================
// Helpers comunes usados por MainActivity
// ============================================================================
static void setBackendCommon(const std::string& backend) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_backend = backend;
    LOGI("═══════════════════════════════════════════════════");
    LOGI("🔧 Backend cambiado a: %s", g_backend.c_str());
    LOGI("═══════════════════════════════════════════════════");
}

static void setParamsCommon(int ctx, float temp) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_nCtx = ctx;
    const bool changed = temp != g_temp;
    g_temp = temp;
    LOGI("Parámetros actualizados: ctx=%d, temp=%.2f", g_nCtx, g_temp);
    if (changed && g_modelLoaded && g_ctx) rebuildChatSamplerLocked();
}

// 🎛️ Temperatura, Top K, Top P, Min-P, stop tokens (separados por el carácter 0x1F) y plantilla ("auto" = la del modelo)
static void setSamplingCommon(float temp, int topK, float topP, float minP, const std::string& stops, const std::string& tmpl,
                              bool noThink) {
    std::lock_guard<std::mutex> lock(g_mutex);
    std::vector<std::string> list;
    size_t start = 0;
    while (start <= stops.size()) {
        size_t nl = stops.find('\x1F', start);
        if (nl == std::string::npos) nl = stops.size();
        if (nl > start) list.push_back(stops.substr(start, nl - start));
        start = nl + 1;
    }
    const int k = std::max(0, topK);
    const float p = std::min(1.0f, std::max(0.0f, topP));
    const float m = std::min(1.0f, std::max(0.0f, minP));
    const float t = std::max(0.0f, temp);
    const bool changed = k != g_topK || p != g_topP || m != g_minP || t != g_temp;
    g_topK = k; g_topP = p; g_minP = m; g_temp = t;
    g_userStops = list;
    g_chatTemplate = (tmpl == "auto") ? std::string() : tmpl;
    g_noThink = noThink;
    if (changed && g_modelLoaded && g_ctx) rebuildChatSamplerLocked();
}

static jboolean isModelLoadedCommon() {
    std::lock_guard<std::mutex> lock(g_mutex);
    return (g_modelLoaded && g_model && g_ctx && g_sampler) ? JNI_TRUE : JNI_FALSE;
}

static std::string engineInfoString() {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_npuRequested) {
        if (g_lastUsedGpu) {
#ifdef CUMULUS_HAS_HEXAGON
            return "⚡ NPU (Hexagon HTP)";
#else
            return "⚡ NPU→🎮 GPU (fallback)";
#endif
        }
        return "⚡ NPU→💻 CPU (fallback)";
    }
#ifdef CUMULUS_HAS_GPU
    if (g_lastUsedGpu) return CUMULUS_GPU_LABEL;
#endif
    return "💻 CPU (NEON)";
}

static std::string deviceCapsString() {
    NpuStatus npu = detectNpu();
    std::string caps = "💻 CPU: ✅ | ";
#ifdef CUMULUS_HAS_GPU
    caps += std::string(CUMULUS_GPU_LABEL) + ": ✅ | ";
#else
    caps += "🎮 GPU: ❌ | ";
#endif
#ifdef CUMULUS_HAS_HEXAGON
    caps += "⚡ NPU (Hexagon): ✅ build con ggml-hexagon";
#else
    if (npu.hardware) {
        caps += "⚡ NPU (Hexagon): ✅ " + npu.soc + " (build NPU pendiente: Ronda 3)";
    } else {
        caps += "⚡ NPU (Hexagon): ❌ no detectada";
    }
#endif
    return caps;
}

static std::string npuInfoString() {
    NpuStatus s = detectNpu();
    std::string out;
    out += "SoC: " + (s.soc.empty() ? std::string("desconocido") : s.soc) + "\n";
    out += "Hexagon (FastRPC): "; out += s.hardware ? "✅ presente" : "❌ ausente"; out += "\n";
    out += "Runtime QNN: ";       out += s.runtime  ? "✅ disponible" : "❌ no en el sistema"; out += "\n";
#ifdef CUMULUS_HAS_HEXAGON
    out += "Build ggml-hexagon: ✅ activo (HTP0)";
#else
    out += "Build ggml-hexagon: 🔜 se activa en la Ronda 3 (Docker de Qualcomm)";
#endif
    return out;
}

// ============================================================================
// 🎮 AJUSTES VULKAN PARA GPUs MÓVILES (Adreno / Mali)
// Se ejecuta al cargar la librería, antes de que ggml inicialice Vulkan.
// Desactiva funciones que en drivers móviles suelen producir texto basura.
// ============================================================================
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM*, void*) {
    // 🩺 Mensajes y errores del motor → logcat y al informe de «¿por qué se cerró la app?»
    installEngineDiagnostics();
#ifdef CUMULUS_HAS_VULKAN
    // FP16 se deja activo: la Adreno 830 lo soporta y es mucho más rápido
    setenv("GGML_VK_DISABLE_COOPMAT", "1", 1);
    setenv("GGML_VK_DISABLE_COOPMAT2", "1", 1);
    setenv("GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "1", 1);
    setenv("GGML_VK_DISABLE_BFLOAT16", "1", 1);
    // La Adreno se "cuelga" (device lost) con trabajos largos: se envían en tandas cortas
    setenv("GGML_VK_MAX_NODES_PER_SUBMIT", "8", 1);
    LOGI("🎮 Vulkan: modo compatible para GPU móvil activado");
#endif
    return JNI_VERSION_1_6;
}

// ============================================================================
// JNI — CumulusEngine
// ============================================================================
extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_ai_CumulusEngine_runNativeInference(
        JNIEnv* env, jobject, jstring prompt) {
    return runInferenceCommon(env, jstringToStd(env, prompt));
}

// ============================================================================
// JNI — MainActivity
// ============================================================================
extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_stringFromJNI(JNIEnv* env, jobject) {
#ifdef CUMULUS_HAS_HEXAGON
    return env->NewStringUTF("Cumulus Native Engine v9 (CPU+Vulkan+Hexagon)");
#elif defined(CUMULUS_HAS_OPENCL)
    return env->NewStringUTF("Cumulus Native Engine v9 (CPU+OpenCL)");
#elif defined(CUMULUS_HAS_VULKAN)
    return env->NewStringUTF("Cumulus Native Engine v9 (CPU+Vulkan)");
#else
    return env->NewStringUTF("Cumulus Native Engine v9 (CPU)");
#endif
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeEngineInfo(JNIEnv* env, jobject) {
    return env->NewStringUTF(engineInfoString().c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeGetDeviceCapabilities(JNIEnv* env, jobject) {
    return env->NewStringUTF(deviceCapsString().c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeGetNpuInfo(JNIEnv* env, jobject) {
    return env->NewStringUTF(npuInfoString().c_str());
}

// 🧵 (26-nov-2026) CPU: 6 hilos para leer y 6 para escribir en TODOS los modos (quedan 2 núcleos libres siempre).
//    La app la sigue llamando antes de cada respuesta; ahora pone lo mismo con o sin avatar visión.
extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetLiveThreads(JNIEnv*, jobject, jboolean live) {
    (void)live;
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_ctx) return;
    unsigned hw = std::thread::hardware_concurrency();
    int all = (int)std::min(8u, std::max(2u, hw > 1 ? hw : 2u));
    // 🧵 (3-dic-2026) 4 para leer y 4 para escribir. Antes: 6 y 6.
    int read  = std::min(all, 4);
    int write = std::min(all, 4);
    llama_set_n_threads(g_ctx, write, read);
}

extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetBackend(JNIEnv* env, jobject, jstring backend) {
    setBackendCommon(jstringToStd(env, backend));
}

extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetParams(JNIEnv* env, jobject, jint ctx, jfloat temp) {
    setParamsCommon((int)ctx, temp);
}

extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetSampling(JNIEnv* env, jobject, jfloat temp, jint topK, jfloat topP, jfloat minP,
                                                         jstring stops, jstring chatTemplate, jboolean noThink) {
    setSamplingCommon(temp, (int)topK, topP, minP, jstringToStd(env, stops), jstringToStd(env, chatTemplate), noThink == JNI_TRUE);
}

// 💬 Qué plantilla usa el modelo cargado en la CPU (para ⚙️)
extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeChatTemplateInfo(JNIEnv* env, jobject) {
    return toJString(env, getTemplateStatus());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeLoadModel(JNIEnv* env, jobject, jstring modelPath) {
    return loadModelCommon(jstringToStd(env, modelPath));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeConfigureAndLoadModel(
        JNIEnv* env, jobject, jstring modelPath, jstring backend, jint ctx, jfloat temp) {
    // 🛡️ Un error interno al cargar ya no cierra la app: se informa que no se pudo cargar
    try {
        return configureAndLoadModelCommon(
            jstringToStd(env, modelPath), jstringToStd(env, backend), (int)ctx, temp);
    } catch (const std::exception& e) {
        LOGE("❌ Error al cargar el modelo: %s", e.what());
    } catch (...) {
        LOGE("❌ Error desconocido al cargar el modelo");
    }
    return JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeRunInference(JNIEnv* env, jobject, jstring prompt) {
    return runInferenceCommon(env, jstringToStd(env, prompt));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeIsModelLoaded(JNIEnv*, jobject) {
    return isModelLoadedCommon();
}

extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeReleaseModel(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    freeEngine();
}
// ============================================================================
// 👁️ JNI — Visión (mmproj)
// ============================================================================
extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetMmproj(JNIEnv* env, jobject, jstring path) {
    try {
        setMmprojCommon(jstringToStd(env, path));
    } catch (const std::exception& e) {
        LOGE("👁️ Error al activar la visión: %s", e.what());
    } catch (...) {
        LOGE("👁️ Error desconocido al activar la visión");
    }
}

// 🩺 Por qué la visión cargó o no (lo muestra la app cuando no puede ver una foto en la CPU)
extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeVisionStatus(JNIEnv* env, jobject) {
    std::string s;
    {
        std::lock_guard<std::mutex> lk(g_visionStatusMutex);
        s = g_visionStatus;
    }
    return toJString(env, s);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeHasVision(JNIEnv*, jobject) {
    return hasVisionCommon() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeRunInferenceWithImage(
        JNIEnv* env, jobject, jstring prompt, jstring imagePath) {
    return runInferenceWithImageCommon(env, jstringToStd(env, prompt), jstringToStd(env, imagePath));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeGetMediaCaps(JNIEnv* env, jobject) {
    return env->NewStringUTF(mediaCapsCommon().c_str());
}

// Igual que nativeRunInferenceWithImage, pero acepta imagen o audio
extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeRunInferenceWithMedia(
        JNIEnv* env, jobject, jstring prompt, jstring mediaPath) {
    return runInferenceWithImageCommon(env, jstringToStd(env, prompt), jstringToStd(env, mediaPath));
}

// ============================================================================
// 🧭 JNI — Modo de chat
// ============================================================================
extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetChatMode(
        JNIEnv* env, jobject, jstring systemPrompt, jint maxTokens) {
    std::string sp = jstringToStd(env, systemPrompt);
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!sp.empty()) g_systemPrompt = sp;
    g_maxGen = std::max(32, std::min(4096, (int)maxTokens));
    LOGI("🧭 Modo de chat actualizado (máx %d tokens)", g_maxGen);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeRunInferenceWithMediaList(
        JNIEnv* env, jobject, jstring prompt, jobjectArray mediaPaths) {
    std::vector<std::string> paths;
    const jsize n = mediaPaths ? env->GetArrayLength(mediaPaths) : 0;
    for (jsize i = 0; i < n; i++) {
        auto js = (jstring)env->GetObjectArrayElement(mediaPaths, i);
        paths.push_back(jstringToStd(env, js));
        env->DeleteLocalRef(js);
    }
    // 🛡️ Si la visión lanza un error interno (por ejemplo, sin memoria para la foto), se avisa en el chat
    //    en vez de cerrar la app
    try {
        return runInferenceWithMediaListCommon(env, jstringToStd(env, prompt), paths);
    } catch (const std::exception& e) {
        LOGE("👁️ Error al mirar la foto: %s", e.what());
        return toJString(env, std::string("⚠️ El motor tuvo un error al mirar la foto: ") + e.what() +
            "\nPrueba con un mmproj Q8_0 o un modelo más pequeño.");
    } catch (...) {
        return env->NewStringUTF("⚠️ El motor tuvo un error al mirar la foto. Prueba con un mmproj Q8_0 o un modelo más pequeño.");
    }
}

static std::vector<std::string> jarrayToVector(JNIEnv* env, jobjectArray arr) {
    std::vector<std::string> out;
    const jsize n = arr ? env->GetArrayLength(arr) : 0;
    for (jsize i = 0; i < n; i++) {
        auto js = (jstring)env->GetObjectArrayElement(arr, i);
        out.push_back(jstringToStd(env, js));
        env->DeleteLocalRef(js);
    }
    return out;
}

// roles: "user"/"assistant"; el último debe ser el mensaje nuevo del usuario
extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeRunChat(
        JNIEnv* env, jobject thiz, jobjectArray roles, jobjectArray contents) {
    try {
        return runChatCommon(env, thiz, jarrayToVector(env, roles), jarrayToVector(env, contents));
    } catch (const std::exception& e) {
        LOGE("🧠 Error al responder: %s", e.what());
        return toJString(env, std::string("⚠️ El motor tuvo un error al responder: ") + e.what());
    } catch (...) {
        return env->NewStringUTF("⚠️ El motor tuvo un error al responder.");
    }
}

// 💬 La app ya armó la conversación con las etiquetas exactas del modelo (system + historial + mensaje)
extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeRunChatFormatted(JNIEnv* env, jobject thiz, jbyteArray prompt) {
    try {
        // Llega en UTF-8 de verdad (bytes): los emojis del historial no se rompen
        std::string p;
        if (prompt) {
            const jsize n = env->GetArrayLength(prompt);
            p.resize((size_t)n);
            if (n > 0) env->GetByteArrayRegion(prompt, 0, n, reinterpret_cast<jbyte*>(&p[0]));
        }
        if (p.empty()) return env->NewStringUTF("⚠️ Mensaje vacío.");
        return runChatCommon(env, thiz, {}, {}, &p);
    } catch (const std::exception& e) {
        LOGE("🧠 Error al responder: %s", e.what());
        return toJString(env, std::string("⚠️ El motor tuvo un error al responder: ") + e.what());
    } catch (...) {
        return env->NewStringUTF("⚠️ El motor tuvo un error al responder.");
    }
}

// ⚡ La NPU busca sus librerías (libggml-htp-v79.so) en ADSP_LIBRARY_PATH:
//    se apunta a la carpeta de librerías de la app ANTES de iniciar el motor.
extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetLibDir(JNIEnv* env, jobject, jstring dir, jboolean useNpu) {
    std::string d = jstringToStd(env, dir);
    if (d.empty()) return;
    std::string adsp = d + ";/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/system/lib/rfsa/adsp;/system/vendor/lib/rfsa/adsp;/dsp";
    setenv("ADSP_LIBRARY_PATH", adsp.c_str(), 1);
    std::string ld = d;
    const char* old = getenv("LD_LIBRARY_PATH");
    if (old && *old) { ld += ":"; ld += old; }
    setenv("LD_LIBRARY_PATH", ld.c_str(), 1);
    // ⚡ La NPU ahora la maneja GenieX. Antes aquí se ponía GGML_HEXAGON_NDEV=0 y eso
    //    APAGABA la NPU también para GenieX (comparten el proceso) → "Invalid input parameters".
    //    Por eso se borra la variable y GenieX decide solo.
    (void)useNpu;
    unsetenv("GGML_HEXAGON_NDEV");
    LOGI("⚡ ADSP_LIBRARY_PATH=%s", adsp.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetStop(JNIEnv*, jobject, jboolean stop) {
    g_stopRequested.store(stop == JNI_TRUE);
}

// 🩺 Carpeta privada de la app donde el motor anota en qué paso iba si la app se cierra
extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeSetCrashDir(JNIEnv* env, jobject, jstring dir) {
    std::string d = jstringToStd(env, dir);
    std::lock_guard<std::mutex> lk(g_phaseMutex);
    g_crashDir = d;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeLastStats(JNIEnv* env, jobject) {
    char buf[160];
    double genTps = g_statGenMs > 0 ? g_statGenTok * 1000.0 / g_statGenMs : 0.0;
    snprintf(buf, sizeof(buf), "lee %d tok en %.1f s · escribe %.1f tok/s",
             g_statPromptTok, g_statPromptMs / 1000.0, genTps);
    return env->NewStringUTF(buf);
}

extern "C" JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_MainActivity_nativeResetChatMemory(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_ctx) clearKvCache(g_ctx);
}


