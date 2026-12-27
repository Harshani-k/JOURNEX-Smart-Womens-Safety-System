# JOURNEX ProGuard / R8 Keep Rules

# Preserve Room entities and DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# Preserve Retrofit & OkHttp annotations/interfaces
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**

# Preserve Gson serialized models (API DTOs & OSM models)
-keep class com.journex.safety.data.remote.model.** { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Preserve Android Keystore & security helpers
-keep class com.journex.safety.data.security.** { *; }

# Preserve osmdroid classes
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
