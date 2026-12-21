# JNI entry points live in NativeLib; keep it and everything the engine exposes
-keep class com.section9agent.vdr.engine.NativeLib { *; }
-keepclasseswithmembernames class * { native <methods>; }
-dontwarn java.lang.invoke.StringConcatFactory
