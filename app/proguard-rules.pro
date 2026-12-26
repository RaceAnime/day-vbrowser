# Keep GeckoView reflection & WebExtension bridges intact
-keep class org.mozilla.** { *; }
-dontwarn org.mozilla.**

# Keep WireGuard GoBackend JNI & VpnService intact
-keep class com.wireguard.** { *; }
-dontwarn com.wireguard.**
