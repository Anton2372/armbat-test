English · [中文](README.zh.md)

# Armbat (Personal Test Fork)

> **Notice:** This is an unofficial personal fork of `dima-xd/armbat` used solely for private testing and experiments. For official releases, documentation, and support, please visit the upstream repository (`https://github.com/dima-xd/armbat`).

## About

A personal testing repository based on **Armbat** — a compatibility container that runs 32-bit ARM (`armeabi-v7a` / `armeabi`) Android packages on modern 64-bit-only (`arm64-v8a`) devices without root.

## Build Instructions

1. Clone this repository and initialize submodules (`dynarmic` and `boost`):
   ```bash
   git clone https://github.com/Anton2372/armbat-test.git
   cd armbat-test
   git submodule update --init
   ```
2. Fetch the required Android 7.0 guest sysroot and build the release APK:
   ```bash
   runtime/sysroot/tools/fetch-sysroot.sh
   ./gradlew :app:assembleRelease
   ```

## License

This project is licensed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)** — see the `LICENSE` and `NOTICE` files for full details and upstream attributions.
