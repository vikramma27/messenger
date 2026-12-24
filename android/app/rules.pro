# Nothing of the app itself is ever taken out or renamed, only what the libraries bring and nobody uses.
-keep,allowoptimization class app.relay.** { *; }
# Native code calls these by name.
-keep class org.signal.libsignal.** { *; }
-keep class org.webrtc.** { *; }
-keep class org.jni_zero.** { *; } # the call library looks this up while it loads; without it every call ends the app
-keep class net.zetetic.database.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
# Google's library for the phone's own model finds its parts by name.
-keep class com.google.mlkit.** { *; }
-keep interface com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }

# Compile-time only parts of libraries.
-dontwarn org.jni_zero.JniZeroJni
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Readable line numbers in crash reports; there is no automatic reporting.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
