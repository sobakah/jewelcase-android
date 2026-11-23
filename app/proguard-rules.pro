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
