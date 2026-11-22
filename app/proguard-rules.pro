# Rules for the release build (R8).

# UniFFI's bindings call the Rust library through JNA, which finds classes and fields by
# reflection.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class io.github.sobakah.jewelcase.mobile.core.** { *; }
-dontwarn java.awt.**
