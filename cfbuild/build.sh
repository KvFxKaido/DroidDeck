#!/usr/bin/env bash
# Test branch only: builds libdroiddeckstores.so on Cloudflare Workers Builds and leaves it in dist/.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
crate="$here/../app/src/main/rust/stores"
dist="$here/dist"
work=$(mktemp -d)
rm -rf "$dist"; mkdir -p "$dist"

ndk_version=$(sed -n 's/^CI_ANDROID_NDK_VERSION=//p' "$here/../tools/ci/toolchains.env")
test "$ndk_version" = 30.0.16248370
fetch_ndk() {
  curl -fsSL --retry 3 -o "$work/ndk.zip" https://dl.google.com/android/repository/android-ndk-r30-linux.zip
  echo "5107f898313790e449e87eee2183d9a20602dee9  $work/ndk.zip" | sha1sum -c -
  unzip -q "$work/ndk.zip" 'android-ndk-r30/toolchains/llvm/prebuilt/linux-x86_64/*' -d "$work"
  rm "$work/ndk.zip"
}
fetch_rust() {
  curl -fsSL --retry 3 https://sh.rustup.rs | sh -s -- -y -q --profile minimal --default-toolchain stable --target aarch64-linux-android
}
fetch_ndk & ndk_job=$!
fetch_rust & rust_job=$!
wait "$ndk_job"
wait "$rust_job"
export PATH="$HOME/.cargo/bin:$PATH" CARGO_TERM_COLOR=never

bin="$work/android-ndk-r30/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android26-clang"
export CC_aarch64_linux_android="$bin/aarch64-linux-android26-clang"
export AR_aarch64_linux_android="$bin/llvm-ar"

cd "$crate"
date -u +%T
cargo build --release --locked --target aarch64-linux-android
cp target/aarch64-linux-android/release/libdroiddeckstores.so "$dist/"
date -u +%T

status=0
timeout 480 cargo test --locked > "$work/tests.log" 2>&1 || status=$?
{ echo "exit $status"; tail -n 80 "$work/tests.log"; } | tee "$dist/tests.txt"
date -u +%T

cd "$dist"
{
  echo "commit $(git -C "$here" rev-parse HEAD)"
  rustc -V
  echo "ndk $ndk_version"
  sha256sum libdroiddeckstores.so
} | tee build.txt
cat > index.html <<'H'
<!doctype html><meta name="viewport" content="width=device-width"><title>DroidDeck SSD test</title>
<ul><li><a href="libdroiddeckstores.so" download>libdroiddeckstores.so</a><li><a href="tests.txt">tests.txt</a><li><a href="build.txt">build.txt</a></ul>
H
