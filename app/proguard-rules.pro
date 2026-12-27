# Gson: keep save-data classes so field names survive minification
-keep class com.kebumen.warmhorizon.data.SaveSnapshot { *; }
-keep class com.kebumen.warmhorizon.data.PhotoRecord { *; }
-keepattributes Signature
-keepattributes *Annotation*

# Filament JNI bindings
-keep class com.google.android.filament.** { *; }
