# Firebase
-keepattributes Signature, InnerClasses, EnclosingMethod
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.firebase.**

# WebRTC (stream-webrtc-android)
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# ZXing
-keep class com.google.zxing.** { *; }

# ML Kit
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# Komponen Android milik aplikasi
-keep class com.familyguard.app.service.** { *; }
-keep class com.familyguard.app.chat.** { *; }
-keep class com.familyguard.app.messaging.** { *; }
