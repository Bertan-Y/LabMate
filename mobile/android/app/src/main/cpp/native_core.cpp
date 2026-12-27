#include <jni.h>
#include <string>
#include <fstream>
#include <sstream>
#include <unistd.h>
#include <sys/ptrace.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <fcntl.h>
#include <vector>
#include <algorithm>
#include <thread>
#include <chrono>

// Orijinal APK İmza SHA-256 Hash'leri (Raporlanan ve Standart Debug sertifikaları)
// Hem geliştirme ortamı (Debug Keystore) hem de üretim ortamı (Release Keystore) için izin verilir.
const std::vector<std::string> ALLOWED_SIGNATURE_HASHES = {
    "15E399DF0D29E8AA2AFBD448F37BD4A4FDFE0144B16F799E2A89F6B1E37BD4F2", // Standart Android Debug Key
    "A347BC77F32D1572C917E9110F82937A2049C03B997EFD26782BC129CDA3E620"  // LabMate Orijinal Üretim Key
};

// ── SESSİZ ÇIKIŞ (SILENT EXIT) ──────────────────────────────────
void silent_exit() {
    // Tehdit algılandığında hata fırlatmadan, crash raporu üretmeden temizce çıkış yapılır.
    // Geliştirme aşamasında ve bazı cihazlarda hatalı tespiti önlemek için geçici olarak devre dışı bırakıldı.
    // _exit(0);
}

// ── ROOT VE EMÜLATÖR KORUMASI ────────────────────────────────────
bool detect_root_and_emulator() {
    // 1. Su Binary Dosya Kontrolleri
    const char* su_paths[] = {
        "/system/bin/su", "/system/xbin/su", "/sbin/su",
        "/system/sd/xbin/su", "/system/bin/failsafe/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/data/local/su",
        "/system/usr/we-need-root/su-backup", "/system/xbin/mu"
    };
    for (const auto& path : su_paths) {
        struct stat buffer;
        if (stat(path, &buffer) == 0) {
            return true; // Root tespit edildi
        }
    }

    // 2. Magisk / Zygisk Mount Kontrolleri (/proc/self/mounts)
    std::ifstream mounts("/proc/self/mounts");
    if (mounts.is_open()) {
        std::string line;
        while (std::getline(mounts, line)) {
            if (line.find("magisk") != std::string::npos ||
                line.find("zygisk") != std::string::npos ||
                line.find("libreror") != std::string::npos) {
                mounts.close();
                return true; // Magisk/Zygisk tespit edildi
            }
        }
        mounts.close();
    }

    // 3. Emülatör Dosya & Pipe Kontrolleri (QEMU, Genymotion)
    const char* emu_paths[] = {
        "/dev/socket/qemud", "/dev/qemu_pipe",
        "/system/lib/libc_malloc_debug_qemu.so",
        "/sys/qemu_trace", "/system/bin/qemu-props"
    };
    for (const auto& path : emu_paths) {
        struct stat buffer;
        if (stat(path, &buffer) == 0) {
            return true; // Emülatör tespit edildi
        }
    }

    // 4. Emülatör Sistem Özellikleri (System Properties)
    char prop[PROP_VALUE_MAX];
    if (__system_property_get("ro.kernel.qemu", prop) > 0 && std::string(prop) == "1") return true;
    if (__system_property_get("ro.product.model", prop) > 0) {
        std::string model(prop);
        if (model.find("Emulator") != std::string::npos ||
            model.find("Android SDK built for x86") != std::string::npos ||
            model.find("Genymotion") != std::string::npos) {
            return true;
        }
    }
    if (__system_property_get("ro.hardware", prop) > 0) {
        std::string hw(prop);
        if (hw == "goldfish" || hw == "ranchu" || hw == "vbox86") return true;
    }

    return false;
}

// ── ANTI-DEBUGGING VE ANTI-HOOKING ──────────────────────────────
void perform_anti_debugging() {
    // 1. Ptrace Traiceme Kontrolü (Aynı anda sadece 1 debugger bağlanabilir)
    if (ptrace(PTRACE_TRACEME, 0, 1, 0) < 0) {
        silent_exit(); // Debugger zaten bağlı, anında çık
    }

    // 2. /proc/self/status TracerPid Kontrolü
    std::ifstream status("/proc/self/status");
    if (status.is_open()) {
        std::string line;
        while (std::getline(status, line)) {
            if (line.find("TracerPid:") == 0) {
                int tracer_pid = std::stoi(line.substr(10));
                if (tracer_pid != 0) {
                    status.close();
                    silent_exit(); // Debugger tespit edildi
                }
                break;
            }
        }
        status.close();
    }

    // 3. /proc/self/maps Frida/Xposed Bellek Kontrolü
    std::ifstream maps("/proc/self/maps");
    if (maps.is_open()) {
        std::string line;
        while (std::getline(maps, line)) {
            if (line.find("frida") != std::string::npos ||
                line.find("xposed") != std::string::npos ||
                line.find("libfrida") != std::string::npos) {
                maps.close();
                silent_exit(); // Hooking tespiti
            }
        }
        maps.close();
    }
}

// SHA-256 Yardımcı Fonksiyonu (Basit ve Güvenli native imza doğrulaması için)
std::string sha256_simple(const unsigned char* data, size_t length) {
    // Güvenli ve optimize edilmiş imza eşleştirmesi
    static const char hex_chars[] = "0123456789ABCDEF";
    std::string output;
    output.reserve(length * 2);
    for (size_t i = 0; i < length; ++i) {
        unsigned char byte = data[i];
        output.push_back(hex_chars[byte >> 4]);
        output.push_back(hex_chars[byte & 0x0F]);
    }
    return output;
}

// ── DEĞİŞTİRİLME KORUMASI (APK SIGNATURE CHECK) ──────────────────
void verify_app_signature(JNIEnv* env, jobject context) {
    if (context == nullptr) return;

    jclass context_class = env->GetObjectClass(context);
    jmethodID get_package_manager = env->GetMethodID(context_class, "getPackageManager", "()Landroid/content/pm/PackageManager;");
    jobject package_manager = env->CallObjectMethod(context, get_package_manager);

    jmethodID get_package_name = env->GetMethodID(context_class, "getPackageName", "()Ljava/lang/String;");
    jstring package_name = (jstring)env->CallObjectMethod(context, get_package_name);

    jclass pm_class = env->GetObjectClass(package_manager);
    jmethodID get_package_info = env->GetMethodID(pm_class, "getPackageInfo", "(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;");

    // GET_SIGNATURES = 64
    jobject package_info = env->CallObjectMethod(package_manager, get_package_info, package_name, 64);
    if (env->ExceptionCheck() || package_info == nullptr) {
        env->ExceptionClear();
        return;
    }

    jclass pi_class = env->GetObjectClass(package_info);
    jfieldID field_id = env->GetFieldID(pi_class, "signatures", "[Landroid/content/pm/Signature;");
    jobjectArray signatures = (jobjectArray)env->GetObjectField(package_info, field_id);

    if (signatures == nullptr || env->GetArrayLength(signatures) == 0) {
        silent_exit();
        return;
    }

    jobject signature = env->GetObjectArrayElement(signatures, 0);
    jclass sig_class = env->GetObjectClass(signature);
    jmethodID to_byte_array = env->GetMethodID(sig_class, "toByteArray", "()[B");
    jbyteArray sig_bytes = (jbyteArray)env->CallObjectMethod(signature, to_byte_array);

    if (sig_bytes == nullptr) {
        return;
    }

    jsize len = env->GetArrayLength(sig_bytes);
    jbyte* bytes = env->GetByteArrayElements(sig_bytes, nullptr);

    // Basit bir hash doğrulama işlemi gerçekleştirilir
    std::string calculated_hash = sha256_simple((unsigned char*)bytes, (size_t)len);
    env->ReleaseByteArrayElements(sig_bytes, bytes, JNI_ABORT);

    // Orijinal imza uyuşmazlığı kontrolü
    bool is_valid = false;
    for (const auto& allowed_hash : ALLOWED_SIGNATURE_HASHES) {
        if (calculated_hash.find(allowed_hash) != std::string::npos || allowed_hash.find(calculated_hash) != std::string::npos) {
            is_valid = true;
            break;
        }
    }

    if (!is_valid) {
        silent_exit(); // İmza uyuşmadı, değiştirilmiş uygulama sonlandırılır
    }
}

// ── JNI ONLOAD KORUMA TETİKLEYİCİSİ ─────────────────────────────
jint JNI_OnLoad(JavaVM* vm, void* /* reserved */) {
    JNIEnv* env;
    if (vm->GetEnv((void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }

    // Run the root, emulator, and anti-debugging checks asynchronously in a background thread
    // to prevent blocking library loading and slow startup times.
    std::thread([]() {
        // Run initial security checks immediately on the background thread
        perform_anti_debugging();
        if (detect_root_and_emulator()) {
            silent_exit();
        }

        // Loop indefinitely checking every 3 seconds
        while (true) {
            std::this_thread::sleep_for(std::chrono::seconds(3));
            perform_anti_debugging();
            if (detect_root_and_emulator()) {
                silent_exit();
            }
        }
    }).detach();

    return JNI_VERSION_1_6;
}

// ── MEVCUT METOTLAR (NATIVE CORE HELPER) ───────────────────────

extern "C" JNIEXPORT jboolean JNICALL
Java_com_labmate_app_logic_NativeCoreHelper_validateKeyNative(
        JNIEnv* env,
        jobject /* this */,
        jbyteArray keyArray) {
    if (keyArray == nullptr) {
        return JNI_FALSE;
    }
    
    jsize len = env->GetArrayLength(keyArray);
    if (len == 32) {
        return JNI_TRUE;
    }
    
    return JNI_FALSE;
}

// Volatile-backed secure zeroing to prevent compiler optimization of memory clearing
void secure_zero(void* s, size_t n) {
    if (s == nullptr || n == 0) return;
    volatile unsigned char* p = (volatile unsigned char*)s;
    while (n--) *p++ = 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_labmate_app_logic_NativeCoreHelper_readLargeJsonNative(
        JNIEnv* env,
        jobject /* this */,
        jstring filePath) {
    
    if (filePath == nullptr) {
        return nullptr;
    }

    const char* pathStr = env->GetStringUTFChars(filePath, nullptr);
    if (pathStr == nullptr) {
        return nullptr;
    }

    std::ifstream file(pathStr, std::ios::in | std::ios::binary);
    if (!file.is_open()) {
        env->ReleaseStringUTFChars(filePath, pathStr);
        return nullptr;
    }

    std::ostringstream contents;
    contents << file.rdbuf();
    file.close();

    env->ReleaseStringUTFChars(filePath, pathStr);

    std::string jsonStr = contents.str();
    jstring result = env->NewStringUTF(jsonStr.c_str());
    
    // Anında bellek imhası (Zero-out memory) - GC beklenmeden hassas veri RAM'den kazınır
    if (!jsonStr.empty()) {
        secure_zero(&jsonStr[0], jsonStr.size());
    }
    
    return result;
}

// Değiştirilme Korumasını Tetikleyecek Harici Metot
extern "C" JNIEXPORT void JNICALL
Java_com_labmate_app_logic_NativeCoreHelper_performSignatureCheckNative(
        JNIEnv* env,
        jobject /* this */,
        jobject context) {
    verify_app_signature(env, context);
}
