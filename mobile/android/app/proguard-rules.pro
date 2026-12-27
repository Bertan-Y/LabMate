# ── PROGUARD / R8 AGGRESSIVE OBFUSCATION RULES ─────────────────

# 1. En Üst Düzey Optimizasyon ve Obfuscation Seviyesini Etkinleştir
-repackageclasses 'o'
-allowaccessmodification

# 2. Native Metotlar (JNI / C++) ve NativeCoreHelper Sınıfını Koru
-keepclasseswithmembernames class * {
    native <methods>;
}

-keep class com.labmate.app.logic.NativeCoreHelper {
    suspend fun initNative(android.content.Context);
    external fun validateKeyNative(byte[]);
    external fun readLargeJsonNative(java.lang.String);
    external fun performSignatureCheckNative(android.content.Context);
}

# 3. Model Sınıflarını Koru (JSON Serileştirme / GSON için Parity)
-keep class com.labmate.app.data.** { *; }
-keepattributes Signature, *Annotation*, EnclosingMethod, InnerClasses

# 4. Google Drive ve Diğer API Sınıfları için Gerekli İstisnalar
-keep class com.google.api.** { *; }
-keep class com.google.android.gms.** { *; }

# Ana ekran widget sağlayıcıları ve RemoteViews servislerini koru
-keep class com.labmate.app.widget.** { *; }

# 5. Loglama ve Debug Sınıflarını Koddan Tamamen Temizle (Strip Logs)
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
