# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
-keep class com.bitchat.android.protocol.** { *; }
-keep class com.bitchat.android.crypto.** { *; }
-dontwarn org.bouncycastle.**
-keep class org.bouncycastle.** { *; }

# Keep SecureIdentityStateManager from being obfuscated to prevent reflection issues
-keep class com.bitchat.android.identity.SecureIdentityStateManager {
    private android.content.SharedPreferences prefs;
    *;
}

# Keep all classes that might use reflection
-keep class com.bitchat.android.favorites.** { *; }
-keep class com.bitchat.android.nostr.** { *; }
-keep class com.bitchat.android.identity.** { *; }

# Room loads generated database implementations by name and invokes their no-argument
# constructors reflectively. R8 full-mode can otherwise optimize away WorkDatabase_Impl's
# constructor, causing AndroidX Startup to crash before Application.onCreate.
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}

# ML Kit discovers Firebase component registrars from manifest metadata and calls
# their no-argument constructors reflectively. Keeping the class alone does not
# retain that constructor in R8 full mode, leaving BarcodeScanning without its
# registered components and crashing when the verification scanner opens.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}



# Fix for AbstractMethodError on API < 29 where LocationListener methods are abstract
-keepclassmembers class * implements android.location.LocationListener {
    public <methods>;
}

# MoshGrid: venues.json is read by Gson into these classes; keep them and their fields.
-keep class com.bitchat.android.mosh.Venue { <fields>; <init>(...); }
-keep class com.bitchat.android.mosh.VenueRegistry$VenueFile { <fields>; <init>(...); }
# MoshGrid 1.8: the saved outbox of unconfirmed messages (Gson, explicit @SerializedName names).
-keep class com.bitchat.android.services.OutboxRecord { <fields>; <init>(...); }
# MoshGrid 1.8: saved "delete for everyone" requests and early deletes (Gson, explicit @SerializedName names).
-keep class com.bitchat.android.services.DeleteRecord { <fields>; <init>(...); }
-keep class com.bitchat.android.services.EarlyDeleteRecord { <fields>; <init>(...); }
-keep class com.bitchat.android.services.DeleteBookRecord { <fields>; <init>(...); }
