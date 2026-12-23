# libsignal calls back into these classes from native code.
-keep class org.signal.libsignal.** { *; }
-dontwarn org.signal.libsignal.**
# SQLCipher looks its classes up from native code.
-keep class net.zetetic.database.** { *; }
