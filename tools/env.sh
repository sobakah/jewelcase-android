# Build environment for Jewelcase Mobile: source it (bash) before building.
#   . tools/env.sh
# rustup's toolchain lives apart from Fedora's rust: its cargo home is not ~/.cargo, and
# nothing here is added to the login PATH, so other projects keep using /usr/bin/cargo.
export RUSTUP_HOME="$HOME/.rustup"
export CARGO_HOME="$HOME/.local/share/cargo-rustup"
export PATH="$CARGO_HOME/bin:$PATH"
export ANDROID_HOME="$HOME/Android/Sdk"
export JAVA_HOME="/usr/lib/jvm/java-25-openjdk"
# cargo-ndk takes the newest NDK under $ANDROID_HOME/ndk unless ANDROID_NDK_HOME is set.
