# R8 rules for KubeDroid.
# Compose, DataStore, kotlinx-serialization and the platform ship consumer rules.
-keepattributes SourceFile,LineNumberTable

# Ktor (M4 MCP host) probes the JVM debugger via java.lang.management classes
# that do not exist on Android — silence the missing-class errors; the probe
# simply reports "not connected" when the classes are absent.
-dontwarn java.lang.management.**
-dontwarn javax.management.**
