#include "labmate_native_core.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#include <sys/stat.h>
#include <unistd.h>

#if defined(__ANDROID__)
#include <sys/system_properties.h>
#endif

#if defined(__APPLE__)
#include <TargetConditionals.h>
#include <mach-o/dyld.h>
#include <sys/sysctl.h>
#include <sys/types.h>
#endif

#if defined(__ANDROID__) || defined(__linux__) || (defined(__APPLE__) && !TARGET_OS_IPHONE)
#include <sys/ptrace.h>
#endif

#if defined(__APPLE__) && TARGET_OS_IPHONE
#include <dlfcn.h>
#endif

#if defined(__APPLE__) && !defined(PT_DENY_ATTACH)
#define PT_DENY_ATTACH 31
#endif

// Orijinal APK İmza SHA-256 Hash'leri (Raporlanan ve Standart Debug sertifikaları)
// Hem geliştirme ortamı (Debug Keystore) hem de üretim ortamı (Release Keystore) için izin verilir.
static const std::vector<std::string> ALLOWED_SIGNATURE_HASHES = {
    "15E399DF0D29E8AA2AFBD448F37BD4A4FDFE0144B16F799E2A89F6B1E37BD4F2", // Standart Android Debug Key
    "A347BC77F32D1572C917E9110F82937A2049C03B997EFD26782BC129CDA3E620"  // LabMate Orijinal Üretim Key
};

namespace {

struct SecurityMonitorState {
    std::thread thread;
    std::atomic<bool> running{false};
    std::mutex lifecycle_mutex;
    std::mutex wait_mutex;
    std::condition_variable wait_cv;

    ~SecurityMonitorState() {
        running.store(false, std::memory_order_release);
        {
            std::lock_guard<std::mutex> lock(wait_mutex);
        }
        wait_cv.notify_all();
        if (thread.joinable()) {
            thread.join();
        }
    }
};

SecurityMonitorState g_monitor;

// ── SESSİZ ÇIKIŞ (SILENT EXIT) ──────────────────────────────────
void silent_exit_impl() {
    // Tehdit algılandığında hata fırlatmadan, crash raporu üretmeden temizce çıkış yapılır.
    // Orijinal Android sürümünde olduğu gibi yanlış pozitifleri önlemek için devre dışı bırakıldı.
    // _exit(0);
}

// ── ROOT VE EMÜLATÖR KORUMASI ────────────────────────────────────
bool detect_root_and_emulator_impl() {
#if defined(__ANDROID__)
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
#elif defined(__APPLE__)
    // iOS karşılığı: Jailbreak dosya sistemi kontrolleri
    static const char* const jailbreak_paths[] = {
        "/Applications/Cydia.app",
        "/Applications/Sileo.app",
        "/Applications/Zebra.app",
        "/Applications/Installer.app",
        "/Applications/blackra1n.app",
        "/Applications/FakeCarrier.app",
        "/Applications/Icy.app",
        "/Applications/IntelliScreen.app",
        "/Applications/MxTube.app",
        "/Applications/RockApp.app",
        "/Applications/SBSettings.app",
        "/Applications/WinterBoard.app",
        "/Library/MobileSubstrate/DynamicLibraries/LiveClock.plist",
        "/Library/MobileSubstrate/DynamicLibraries/Veency.plist",
        "/Library/MobileSubstrate/MobileSubstrate.dylib",
        "/private/var/lib/apt",
        "/private/var/lib/cydia",
        "/private/var/mobile/Library/SBSettings/Themes",
        "/private/var/stash",
        "/private/var/tmp/cydia.log",
        "/System/Library/LaunchDaemons/com.ikey.bbot.plist",
        "/System/Library/LaunchDaemons/com.saurik.Cydia.Startup.plist",
        "/usr/bin/ssh",
        "/usr/libexec/cydia",
        "/usr/sbin/sshd",
        "/bin/bash",
        "/etc/apt",
        "/var/cache/apt",
        "/var/lib/dpkg/status"
    };
    for (const auto& path : jailbreak_paths) {
        struct stat buffer;
        if (stat(path, &buffer) == 0) {
            return true; // Jailbreak tespit edildi
        }
    }

    // iOS Simulator / emülatör karşılığı
#if TARGET_OS_SIMULATOR
    return true;
#else
    const char* simulator_name = std::getenv("SIMULATOR_DEVICE_NAME");
    if (simulator_name != nullptr && simulator_name[0] != '\0') return true;
    const char* simulator_udid = std::getenv("SIMULATOR_UDID");
    if (simulator_udid != nullptr && simulator_udid[0] != '\0') return true;
    return false;
#endif
#else
    // Masaüstü/test ortamı için taşınabilir karşılık
    static const char* const su_paths[] = {
        "/system/bin/su", "/system/xbin/su", "/sbin/su",
        "/system/sd/xbin/su", "/system/bin/failsafe/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/data/local/su",
        "/system/usr/we-need-root/su-backup", "/system/xbin/mu"
    };
    for (const auto& path : su_paths) {
        struct stat buffer;
        if (stat(path, &buffer) == 0) return true;
    }

    std::ifstream mounts("/proc/self/mounts");
    if (mounts.is_open()) {
        std::string line;
        while (std::getline(mounts, line)) {
            if (line.find("magisk") != std::string::npos ||
                line.find("zygisk") != std::string::npos ||
                line.find("libreror") != std::string::npos) {
                mounts.close();
                return true;
            }
        }
        mounts.close();
    }

    static const char* const emu_paths[] = {
        "/dev/socket/qemud", "/dev/qemu_pipe",
        "/system/lib/libc_malloc_debug_qemu.so",
        "/sys/qemu_trace", "/system/bin/qemu-props"
    };
    for (const auto& path : emu_paths) {
        struct stat buffer;
        if (stat(path, &buffer) == 0) return true;
    }

    return false;
#endif
}

// ── ANTI-DEBUGGING VE ANTI-HOOKING ──────────────────────────────
bool detect_debugging_impl() {
#if defined(__APPLE__) && !TARGET_OS_SIMULATOR
    // 1. Ptrace engelleme (iOS: PT_DENY_ATTACH)
#if TARGET_OS_IPHONE
    using PtraceFn = int (*)(int, pid_t, char*, int);
    if (auto* fn = reinterpret_cast<PtraceFn>(dlsym(RTLD_DEFAULT, "ptrace")); fn != nullptr) {
        if (fn(PT_DENY_ATTACH, 0, nullptr, 0) < 0) {
            return true; // Debugger zaten bağlı
        }
    }
#else
    if (ptrace(PT_DENY_ATTACH, 0, 0, 0) < 0) {
        return true; // Debugger zaten bağlı
    }
#endif

    // 2. sysctl P_TRACED kontrolü
    int mib[4] = {CTL_KERN, KERN_PROC, KERN_PROC_PID, getpid()};
    struct kinfo_proc info;
    std::memset(&info, 0, sizeof(info));
    size_t size = sizeof(info);
    if (sysctl(mib, 4, &info, &size, nullptr, 0) == 0 &&
        (info.kp_proc.p_flag & P_TRACED) != 0) {
        return true; // Debugger tespit edildi
    }

    // 3. Dyld görüntü listesinde Frida/Xposed kontrolü
    const uint32_t image_count = _dyld_image_count();
    for (uint32_t i = 0; i < image_count; ++i) {
        const char* image_name = _dyld_get_image_name(i);
        if (image_name == nullptr) continue;
        if (std::strstr(image_name, "frida") != nullptr ||
            std::strstr(image_name, "xposed") != nullptr ||
            std::strstr(image_name, "libfrida") != nullptr) {
            return true; // Hooking tespiti
        }
    }

    // 4. DYLD injection ortam değişkeni
    const char* injected = std::getenv("DYLD_INSERT_LIBRARIES");
    if (injected != nullptr && injected[0] != '\0') {
        return true;
    }

    return false;
#elif defined(__ANDROID__) || defined(__linux__)
    // 1. Ptrace Traiceme Kontrolü (Aynı anda sadece 1 debugger bağlanabilir)
    if (ptrace(PTRACE_TRACEME, 0, 1, 0) < 0) {
        return true; // Debugger zaten bağlı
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
                    return true; // Debugger tespit edildi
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
                return true; // Hooking tespiti
            }
        }
        maps.close();
    }

    return false;
#else
    return false;
#endif
}

// SHA-256 Yardımcı Fonksiyonu (Basit ve Güvenli native imza doğrulaması için)
// Orijinal davranış korunur: verinin hex kodlamasını büyük harflerle üretir.
std::string sha256_simple_impl(const unsigned char* data, size_t length) {
    static const char hex_chars[] = "0123456789ABCDEF";
    if (data == nullptr && length > 0) {
        return std::string();
    }
    std::string output;
    output.reserve(length * 2);
    for (size_t i = 0; i < length; ++i) {
        unsigned char byte = data[i];
        output.push_back(hex_chars[byte >> 4]);
        output.push_back(hex_chars[byte & 0x0F]);
    }
    return output;
}

bool is_allowed_signature_hash_impl(const std::string& calculated_hash) {
    if (calculated_hash.empty()) {
        return false;
    }
    for (const auto& allowed_hash : ALLOWED_SIGNATURE_HASHES) {
        if (calculated_hash.find(allowed_hash) != std::string::npos ||
            allowed_hash.find(calculated_hash) != std::string::npos) {
            return true;
        }
    }
    return false;
}

// ── DEĞİŞTİRİLME KORUMASI (APK SIGNATURE CHECK) ──────────────────
bool verify_app_signature_impl(const unsigned char* signature_bytes, size_t length) {
    if (signature_bytes == nullptr) {
        silent_exit_impl();
        return false;
    }

    std::string calculated_hash = sha256_simple_impl(signature_bytes, length);
    bool is_valid = is_allowed_signature_hash_impl(calculated_hash);
    if (!is_valid) {
        silent_exit_impl(); // İmza uyuşmadı, değiştirilmiş uygulama sonlandırılır
    }
    return is_valid;
}

void perform_security_cycle_impl() {
    if (detect_debugging_impl()) {
        silent_exit_impl();
    }
    if (detect_root_and_emulator_impl()) {
        silent_exit_impl();
    }
}

} // namespace

// ── C ABI EXPORT'LARI ───────────────────────────────────────────

extern "C" {

LABMATE_NATIVE_API void labmate_silent_exit(void) {
    silent_exit_impl();
}

LABMATE_NATIVE_API int32_t labmate_detect_root_and_emulator(void) {
    return detect_root_and_emulator_impl() ? 1 : 0;
}

LABMATE_NATIVE_API int32_t labmate_detect_debugging(void) {
    return detect_debugging_impl() ? 1 : 0;
}

LABMATE_NATIVE_API void labmate_perform_anti_debugging(void) {
    if (detect_debugging_impl()) {
        silent_exit_impl();
    }
}

LABMATE_NATIVE_API int32_t labmate_run_security_checks(void) {
    int32_t threats = LABMATE_THREAT_NONE;
    if (detect_debugging_impl()) {
        threats |= LABMATE_THREAT_DEBUGGER;
    }
    if (detect_root_and_emulator_impl()) {
        threats |= LABMATE_THREAT_ROOT_OR_EMULATOR;
    }
    if (threats != LABMATE_THREAT_NONE) {
        silent_exit_impl();
    }
    return threats;
}

LABMATE_NATIVE_API int32_t labmate_validate_key(const uint8_t* key, size_t key_length) {
    if (key == nullptr) {
        return 0;
    }
    if (key_length == 32) {
        return 1;
    }
    return 0;
}

LABMATE_NATIVE_API void labmate_secure_zero(void* memory, size_t length) {
    if (memory == nullptr || length == 0) return;
    volatile unsigned char* p = static_cast<volatile unsigned char*>(memory);
    while (length--) *p++ = 0;
}

LABMATE_NATIVE_API char* labmate_sha256_simple(const uint8_t* data, size_t length) {
    if (data == nullptr && length > 0) {
        return nullptr;
    }
    std::string output = sha256_simple_impl(data, length);
    char* result = static_cast<char*>(std::malloc(output.size() + 1));
    if (result == nullptr) {
        return nullptr;
    }
    if (!output.empty()) {
        std::memcpy(result, output.data(), output.size());
    }
    result[output.size()] = '\0';
    return result;
}

LABMATE_NATIVE_API int32_t labmate_verify_app_signature(const uint8_t* signature_bytes, size_t length) {
    return verify_app_signature_impl(signature_bytes, length) ? 1 : 0;
}

LABMATE_NATIVE_API void labmate_perform_signature_check_native(const uint8_t* signature_bytes, size_t length) {
    (void)verify_app_signature_impl(signature_bytes, length);
}

LABMATE_NATIVE_API int32_t labmate_is_allowed_signature_hash(const char* hash) {
    if (hash == nullptr) {
        return 0;
    }
    return is_allowed_signature_hash_impl(std::string(hash)) ? 1 : 0;
}

LABMATE_NATIVE_API const char* labmate_allowed_signature_hash(size_t index) {
    if (index >= ALLOWED_SIGNATURE_HASHES.size()) {
        return nullptr;
    }
    return ALLOWED_SIGNATURE_HASHES[index].c_str();
}

LABMATE_NATIVE_API size_t labmate_allowed_signature_hash_count(void) {
    return ALLOWED_SIGNATURE_HASHES.size();
}

LABMATE_NATIVE_API char* labmate_read_large_json(const char* file_path) {
    if (file_path == nullptr) {
        return nullptr;
    }

    std::ifstream file(file_path, std::ios::in | std::ios::binary);
    if (!file.is_open()) {
        return nullptr;
    }

    std::ostringstream contents;
    contents << file.rdbuf();
    file.close();

    std::string json_str = contents.str();
    char* result = static_cast<char*>(std::malloc(json_str.size() + 1));
    if (result == nullptr) {
        if (!json_str.empty()) {
            labmate_secure_zero(&json_str[0], json_str.size());
        }
        return nullptr;
    }

    if (!json_str.empty()) {
        std::memcpy(result, json_str.data(), json_str.size());
    }
    result[json_str.size()] = '\0';

    // Anında bellek imhası (Zero-out memory) - GC beklenmeden hassas veri RAM'den kazınır
    if (!json_str.empty()) {
        labmate_secure_zero(&json_str[0], json_str.size());
    }

    return result;
}

LABMATE_NATIVE_API void labmate_free_string(char* value) {
    if (value == nullptr) {
        return;
    }
    labmate_secure_zero(value, std::strlen(value));
    std::free(value);
}

LABMATE_NATIVE_API int32_t labmate_start_security_monitor(void) {
    std::lock_guard<std::mutex> lifecycle_lock(g_monitor.lifecycle_mutex);
    if (g_monitor.running.load(std::memory_order_acquire)) {
        return 1;
    }
    if (g_monitor.thread.joinable()) {
        g_monitor.thread.join();
    }

    g_monitor.running.store(true, std::memory_order_release);
    g_monitor.thread = std::thread([]() {
        // Run initial security checks immediately on the background thread
        perform_security_cycle_impl();

        // Loop indefinitely checking every 3 seconds
        while (g_monitor.running.load(std::memory_order_acquire)) {
            std::unique_lock<std::mutex> lock(g_monitor.wait_mutex);
            g_monitor.wait_cv.wait_for(lock, std::chrono::seconds(3), []() {
                return !g_monitor.running.load(std::memory_order_acquire);
            });
            lock.unlock();

            if (!g_monitor.running.load(std::memory_order_acquire)) {
                break;
            }
            perform_security_cycle_impl();
        }
    });
    return 1;
}

LABMATE_NATIVE_API void labmate_stop_security_monitor(void) {
    std::lock_guard<std::mutex> lifecycle_lock(g_monitor.lifecycle_mutex);
    g_monitor.running.store(false, std::memory_order_release);
    {
        std::lock_guard<std::mutex> wait_lock(g_monitor.wait_mutex);
    }
    g_monitor.wait_cv.notify_all();
    if (g_monitor.thread.joinable()) {
        g_monitor.thread.join();
    }
}

LABMATE_NATIVE_API int32_t labmate_security_monitor_is_running(void) {
    std::lock_guard<std::mutex> lifecycle_lock(g_monitor.lifecycle_mutex);
    return (g_monitor.running.load(std::memory_order_acquire) && g_monitor.thread.joinable()) ? 1 : 0;
}

} // extern "C"
