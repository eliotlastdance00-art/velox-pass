#!/usr/bin/env bash
set -euo pipefail

# Bootstrap an Ubuntu/Debian KVM host (VPS or local Linux/WSL2) to run
# VeloxPass Rust CI, Android APK builds, and KVM emulator smoke tests
# as a private GitHub Actions self-hosted runner.

if [[ "$(uname -s)" != "Linux" ]]; then
  echo "This script targets Ubuntu/Debian Linux x86_64/arm64 hosts." >&2
  exit 1
fi

echo "[1/5] Checking KVM virtualization..."
if [[ -e /dev/kvm ]]; then
  echo "KVM device found at /dev/kvm"
else
  echo "Warning: /dev/kvm not found. Enable nested virtualization / KVM before running emulator tests."
fi

echo "[2/5] Installing base system packages..."
sudo apt-get update -y
sudo apt-get install -y \
  curl git unzip zip xz-utils jq \
  openjdk-17-jdk \
  build-essential pkg-config libssl-dev \
  qemu-kvm libvirt-daemon-system bridge-utils \
  libpulse0 libnss3 libxcomposite1 libxcursor1 libxi6 libxtst6 libgl1

if getent group kvm >/dev/null 2>&1; then
  sudo usermod -aG kvm "${USER}" || true
fi

echo "[3/5] Installing Rust toolchain + cargo-ndk..."
if ! command -v rustup >/dev/null 2>&1; then
  curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y
fi
# shellcheck source=/dev/null
source "${HOME}/.cargo/env"
rustup component add rustfmt clippy
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk --locked || true

echo "[4/5] Installing Android SDK commandline-tools & NDK..."
ANDROID_SDK_ROOT="${ANDROID_HOME:-${HOME}/Android/Sdk}"
mkdir -p "${ANDROID_SDK_ROOT}/cmdline-tools"
if [[ ! -x "${ANDROID_SDK_ROOT}/cmdline-tools/latest/bin/sdkmanager" ]]; then
  TMP_ZIP="$(mktemp --suffix=.zip)"
  curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip" -o "${TMP_ZIP}"
  TMP_UNZIP="$(mktemp -d)"
  unzip -q "${TMP_ZIP}" -d "${TMP_UNZIP}"
  rm -rf "${ANDROID_SDK_ROOT}/cmdline-tools/latest"
  mv "${TMP_UNZIP}/cmdline-tools" "${ANDROID_SDK_ROOT}/cmdline-tools/latest"
  rm -rf "${TMP_ZIP}" "${TMP_UNZIP}"
fi

SDKMANAGER="${ANDROID_SDK_ROOT}/cmdline-tools/latest/bin/sdkmanager"
yes | "${SDKMANAGER}" --licenses >/dev/null || true
"${SDKMANAGER}" "platform-tools" "platforms;android-35" "platforms;android-34" "build-tools;35.0.0" "ndk;27.2.12479018" "emulator"

echo "[5/5] Next: Register GitHub Actions self-hosted runner"
cat <<EOF

Setup complete! To connect this machine to your PRIVATE repository without using GitHub-hosted minutes:

1. Open GitHub -> Settings -> Actions -> Runners -> New self-hosted runner (Linux).
2. Download & configure the runner in ~/actions-runner (paste the registration token from GitHub):
   mkdir -p ~/actions-runner && cd ~/actions-runner
   # follow the exact curl + tar + ./config.sh commands shown on GitHub
   sudo ./svc.sh install
   sudo ./svc.sh start

3. Add ANDROID_HOME=${ANDROID_SDK_ROOT} to ~/actions-runner/.env (and re-login so the 'kvm' group applies).
4. Trigger any workflow via workflow_dispatch with runner=self-hosted!
EOF
