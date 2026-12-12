# R8 rules for KubeDroid.
# Compose, DataStore, kotlinx-serialization and the platform ship consumer rules.
-keepattributes SourceFile,LineNumberTable

# Ktor (M4 MCP host) probes the JVM debugger via java.lang.management classes
# that do not exist on Android — silence the missing-class errors; the probe
# simply reports "not connected" when the classes are absent.
-dontwarn java.lang.management.**
-dontwarn javax.management.**

# --- Vendored BlackBox runtime (:third_party:bcore) — release R8 guard ---
# Device (signed release): Settings -> Sandboxed APKs printed the raw text
# `top.niunaijun.blackbox.BlackBoxCore` with no cards: R8 renamed/stripped
# the framework while Class.forName("top.niunaijun.blackbox.BlackBoxCore")
# still used the original name (ClassNotFoundException) and the page
# rendered e.message as a row. Keep every namespace Bcore loads by string,
# reflects into, or proxies — plus our own direct references.
-keep class top.niunaijun.blackbox.** { *; }
-keep class top.niunaijun.blackbox.closecode.** { *; }
-keep class top.niunaijun.jnihook.** { *; }
-keep class top.niunaijun.blackreflection.** { *; }
-keep @interface top.niunaijun.blackreflection.annotation.**
-keep @top.niunaijun.blackreflection.annotation.BClass class * { *; }
-keep @top.niunaijun.blackreflection.annotation.BClassName class * { *; }
-keep @top.niunaijun.blackreflection.annotation.BClassNameNotProcess class * { *; }
-keepclasseswithmembernames class * {
    @top.niunaijun.blackreflection.annotation.BField.* <methods>;
    @top.niunaijun.blackreflection.annotation.BFieldNotProcess.* <methods>;
    @top.niunaijun.blackreflection.annotation.BFieldSetNotProcess.* <methods>;
    @top.niunaijun.blackreflection.annotation.BFieldCheckNotProcess.* <methods>;
    @top.niunaijun.blackreflection.annotation.BMethod.* <methods>;
    @top.niunaijun.blackreflection.annotation.BStaticField.* <methods>;
    @top.niunaijun.blackreflection.annotation.BStaticMethod.* <methods>;
    @top.niunaijun.blackreflection.annotation.BMethodCheckNotProcess.* <methods>;
    @top.niunaijun.blackreflection.annotation.BConstructor.* <methods>;
    @top.niunaijun.blackreflection.annotation.BConstructorNotProcess.* <methods>;
}
-keep class mirror.** { *; }
-keep class black.android.** { *; }
# bcore compiles fake framework classes INTO the app (loaded by name).
-keep class android.app.ActivityThread { *; }
-keep class android.app.ContentProviderHolder { *; }
-keep class android.content.IContentProvider { *; }
-keep class android.content.SyncInfo { *; }
-keep class android.content.SyncStatusInfo { *; }
-keep class android.content.pm.ManifestDigest { *; }
-keep class android.content.pm.PackageParser { *; }
-keep class android.content.pm.PackageUserState { *; }
-keep class android.content.pm.VerifierInfo { *; }
-keep class android.location.LocationRequest { *; }
-keep class android.os.ParcelableException { *; }
-keep class android.os.SELinux { *; }
-keep class android.os.ServiceManager { *; }
# FreeReflection (bcore dependency) + toml4j config reads.
-keep class com.github.tiann.** { *; }
-keep class com.moandjiezana.toml.** { *; }
-dontwarn com.github.tiann.**
