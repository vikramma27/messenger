# Native code calls these by name.
-keep class org.signal.libsignal.** { *; }
-keep class org.webrtc.** { *; }
-keep class net.zetetic.database.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }

# Compile-time only parts of libraries.
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Readable line numbers in crash reports; there is no automatic reporting.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
