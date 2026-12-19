# Building AmbaSU (fork guide)

New to Android builds? This guide gets you from the **Fork** button to an installable APK. There are two ways:

- **Easiest:** let GitHub Actions build it for you (no installs on your computer).
- **Local:** build on your own machine with Android Studio / the command line.

## Option A — Build with GitHub Actions (recommended for beginners)

1. Click **Fork** at the top of this repository to copy it to your GitHub account.
2. Open your fork → **Actions** tab → click **I understand my workflows, enable them** (GitHub disables Actions on new forks until you confirm).
3. Open the **Build AmbaSU** workflow and click **Run workflow**, or just push any commit — the workflow also runs on every push.
4. Wait for the run to finish (about 10–20 minutes), open it, and download the **AmbaSU-debug-apk** artifact at the bottom. Inside is `app-debug.apk`.
5. Install that APK on your KernelSU-Next device. Note: a debug APK is signed with a debug key, so it installs as a fresh app and will not upgrade over a release-signed AmbaSU — uninstall the old manager first if Android refuses the install (your modules and settings are stored outside the manager and survive).

Every push to your fork rebuilds the APK automatically, so you can edit code in the GitHub web editor and get a fresh build each time.

## Option B — Build locally

### 1. Fork and clone

```bash
git clone https://github.com/<your-username>/AmbaSU.git
cd AmbaSU
```

Clone with git (do not use the "Download ZIP" button — the build reads version info from git history).

### 2. Install the tools

- **JDK 21** (Temurin/Adoptium recommended)
- **Android SDK** with: platform `android-37`, build-tools `37.0.0`, NDK `29.0.14206865`, CMake `3.22.1` — Android Studio's SDK Manager can install all of these, or use `sdkmanager`.
- **Rust** via [rustup](https://rustup.rs), plus the Android targets and `cargo-ndk`:

```bash
rustup target add aarch64-linux-android x86_64-linux-android riscv64gc-linux-android
cargo install cargo-ndk
```

Also install `libclang` (needed by ksud's bindgen step): `sudo apt install libclang-dev` on Debian/Ubuntu, or the equivalent on your system.

### 3. Fetch the prebuilt kernel assets

The ksud daemon embeds prebuilt kernel modules and helper binaries that come from upstream KernelSU-Next. They are not stored in this repo; fetch them once (and again if you update the pinned upstream commit):

```bash
./scripts/fetch-upstream-assets.sh
```

This downloads the pinned KernelSU-Next commit and copies its `userspace/ksud/bin` assets into place.

### 4. Build ksud

```bash
cd userspace/ksud
cargo ndk -t arm64-v8a -t x86_64 -t riscv64 build --release
cd ../..
mkdir -p manager/app/src/main/jniLibs/arm64-v8a manager/app/src/main/jniLibs/x86_64 manager/app/src/main/jniLibs/riscv64
cp userspace/ksud/target/aarch64-linux-android/release/ksud  manager/app/src/main/jniLibs/arm64-v8a/libksud.so
cp userspace/ksud/target/x86_64-linux-android/release/ksud   manager/app/src/main/jniLibs/x86_64/libksud.so
cp userspace/ksud/target/riscv64gc-linux-android/release/ksud manager/app/src/main/jniLibs/riscv64/libksud.so
```

### 5. Build the manager APK

The repo ships without the Gradle wrapper jar (it is a binary); generate it once, or let Android Studio do it:

```bash
cd manager
gradle wrapper --gradle-version 9.2.0   # only needed the first time, if ./gradlew complains
./gradlew :app:assembleDebug
```

Your APK lands in `manager/app/build/outputs/apk/debug/app-debug.apk`.

### 6. Release builds and signing

`assembleDebug` needs no setup and is signed with the standard debug key — perfect for testing your fork.

For a release build (`./gradlew :app:assembleRelease`), sign with **your own** keystore:

1. Create one: `keytool -genkeypair -v -keystore my-release.jks -alias ambasu -keyalg RSA -keysize 2048 -validity 10000`
2. In `manager/gradle.properties`, fill in `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` with your keystore's values.
3. Never commit your keystore or passwords — `.gitignore` already excludes `*.jks`/`*.keystore`, and the passwords in the repo copy are blank on purpose.

Remember: Android only upgrades an app when the new APK is signed with the **same** key as the installed one. Keep your keystore safe and backed up; if you lose it, users of your fork must uninstall before installing builds signed with a new key.

## Making changes

- Manager UI/logic: `manager/app/src/main/java/com/rifsxd/ksunext/`
- AmbaSU customization features: `.../ui/customize/`
- Strings: `manager/app/src/main/res/values*/strings_ambasu.xml` (add new strings to `values/strings_ambasu.xml` first)
- ksud daemon: `userspace/ksud/src/`

Test on a real KernelSU-Next device before opening a pull request, and describe what you tested in the PR.
