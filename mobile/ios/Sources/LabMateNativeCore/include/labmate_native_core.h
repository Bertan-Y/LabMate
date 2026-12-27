#ifndef LABMATE_NATIVE_CORE_H
#define LABMATE_NATIVE_CORE_H

#include <stddef.h>
#include <stdint.h>

#if defined(_WIN32)
#define LABMATE_NATIVE_API __declspec(dllexport)
#else
#define LABMATE_NATIVE_API __attribute__((visibility("default")))
#endif

#define LABMATE_THREAT_NONE 0
#define LABMATE_THREAT_DEBUGGER 1
#define LABMATE_THREAT_ROOT_OR_EMULATOR 2

#ifdef __cplusplus
extern "C" {
#endif

/* Security monitoring */
LABMATE_NATIVE_API int32_t labmate_detect_root_and_emulator(void);
LABMATE_NATIVE_API int32_t labmate_detect_debugging(void);
LABMATE_NATIVE_API void labmate_perform_anti_debugging(void);
LABMATE_NATIVE_API void labmate_silent_exit(void);
LABMATE_NATIVE_API int32_t labmate_run_security_checks(void);

/* Key validation */
LABMATE_NATIVE_API int32_t labmate_validate_key(const uint8_t* key, size_t key_length);

/* Signature helpers (preserves the original NativeCoreHelper behavior) */
LABMATE_NATIVE_API char* labmate_sha256_simple(const uint8_t* data, size_t length);
LABMATE_NATIVE_API int32_t labmate_verify_app_signature(const uint8_t* signature_bytes, size_t length);
LABMATE_NATIVE_API void labmate_perform_signature_check_native(const uint8_t* signature_bytes, size_t length);
LABMATE_NATIVE_API int32_t labmate_is_allowed_signature_hash(const char* hash);
LABMATE_NATIVE_API const char* labmate_allowed_signature_hash(size_t index);
LABMATE_NATIVE_API size_t labmate_allowed_signature_hash_count(void);

/* Memory hygiene */
LABMATE_NATIVE_API void labmate_secure_zero(void* memory, size_t length);

/* Large JSON reader */
LABMATE_NATIVE_API char* labmate_read_large_json(const char* file_path);
LABMATE_NATIVE_API void labmate_free_string(char* value);

/* Background security monitor (JNI_OnLoad equivalent) */
LABMATE_NATIVE_API int32_t labmate_start_security_monitor(void);
LABMATE_NATIVE_API void labmate_stop_security_monitor(void);
LABMATE_NATIVE_API int32_t labmate_security_monitor_is_running(void);

#ifdef __cplusplus
}
#endif

#endif /* LABMATE_NATIVE_CORE_H */
