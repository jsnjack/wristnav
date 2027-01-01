# The Connect IQ SDK binds to Garmin Connect through AIDL and reflection.
-keep class com.garmin.android.connectiq.** { *; }
-keep class com.garmin.android.apps.connectmobile.connectiq.** { *; }

# MapLibre's native renderer calls back into its Java classes by name. Its own
# rules rely on @Keep annotations; the release build cannot be tried on a
# device before it ships, so keep all of MapLibre rather than risk a crash.
-keep class org.maplibre.android.** { *; }

# A crash in phone.log (PhoneLog) names the class and method: there is
# no mapping file at hand when it is read, and the source is public.
-keepnames class io.github.jsnjack.wristnav.** { *; }
-keepattributes SourceFile,LineNumberTable
