# Rules for the release build (R8).

# UniFFI's bindings call the Rust library through JNA, which finds classes and fields by
# reflection.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class io.github.sobakah.jewelcase.mobile.core.** { *; }
-dontwarn java.awt.**

# Spotify App Remote (app/libs): its own rules leave out two kinds of class it refers to but
# doesn't bring. Its Jackson mapper isn't used (it maps with Gson), and NotNull is an
# annotation.
-dontwarn com.fasterxml.jackson.databind.**
-dontwarn com.spotify.base.annotations.**

# App Remote finds the Spotify app through ReleaseSpotifyLocator, loaded by name and built with
# its no-argument constructor (SpotifyLocator, reflection). Its own rules keep only the class's
# name: R8 dropped the constructor, the method and the interface, and every release build said
# the Spotify app isn't installed. checkReleaseR8Seeds (app/build.gradle.kts) checks these.
-keep interface com.spotify.android.appremote.internal.PackageProvider { *; }
-keep class com.spotify.android.appremote.internal.ReleaseSpotifyLocator { public <init>(); *; }
