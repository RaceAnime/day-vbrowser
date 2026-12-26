# Keep GeckoView reflection & WebExtension bridges intact
-keep class org.mozilla.** { *; }
-dontwarn org.mozilla.**

# Keep WireGuard GoBackend JNI & VpnService intact
-keep class com.wireguard.** { *; }
-dontwarn com.wireguard.**

# Keep embedded OpenVPN engine (ics-openvpn / OpenVPN3) intact
-keep class de.blinkt.** { *; }
-dontwarn de.blinkt.**

# Keep FFmpegKit JNI callbacks intact
-keep class com.arthenica.ffmpegkit.** { *; }
-dontwarn com.arthenica.ffmpegkit.**
