# Build environment for Jewelcase Mobile: source it (fish) before building.
#   source tools/env.fish
# The same as tools/env.sh.
set -gx RUSTUP_HOME $HOME/.rustup
set -gx CARGO_HOME $HOME/.local/share/cargo-rustup
fish_add_path --global --move --path $CARGO_HOME/bin
set -gx ANDROID_HOME $HOME/Android/Sdk
set -gx JAVA_HOME /usr/lib/jvm/java-25-openjdk
