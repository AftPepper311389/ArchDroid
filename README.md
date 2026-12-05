# ArchDroid

ArchDroid is a native Android application targeting Android 11+ (API 30), written in Kotlin and Jetpack Compose. It does not use WebView or bundle the Termux app/runtime.

## Current implementation status

The app bundles the official Arch Linux ARM AArch64 rootfs and a pinned Android AArch64 PRoot runtime. First launch extracts both into app-private storage and verifies the rootfs SHA-256. Terminal tabs launch `/bin/bash --login` inside the Arch rootfs through PRoot rather than Android's `/system/bin/sh`.

**Runtime caveat:** PRoot runs as the Android app UID while emulating root identity; it does not grant Android root. This phase uses pipe-based process I/O, not a PTY. Interactive full-screen applications, terminal resize, job control and signal delivery are therefore not complete yet. The app has basic ANSI SGR rendering, not a complete VT100/xterm implementation. Validate execution on a physical Android device before treating all Arch packages as compatible.

## Implemented

- Native Compose UI; no WebView and no Termux runtime.\n- Minimal terminal tab bar, black edge-to-edge terminal canvas, text-only shortcut strip, and single-line IME Enter command input.\n- User-selectable image, animated GIF, or looping video terminal background; the selected media URI is persisted with scoped read permission.
- Multiple independent Arch shell sessions, one per tab.
- Official Arch Linux ARM AArch64 rootfs download and detached GPG signature verification in CI.
- First-run rootfs extraction with a complete compressed-asset SHA-256 pass, staging directory, detailed Logcat diagnostics (`ArchDroid.Rootfs`), safe path checks, deferred hardlink creation, and explicit skipping of device nodes/FIFOs that an unprivileged Android app cannot create. PRoot binds the host `/dev` at runtime.
- PRoot 0.15 Android AArch64 runtime pinned to upstream commit `01f83b8841358450c78333d1b33ab30d4943bec4`; CI verifies the exact Git blob hash before bundling.
- First-run extraction of PRoot and its loader into app-private storage.
- Rootfs shell launched as `/bin/bash --login` with `/dev`, `/proc`, `/sys`, `/system` and `/storage` bind mappings.
- Basic ANSI SGR color/bold rendering, bounded scrollback, font-size pinch zoom and multiple tabs.

## Not yet implemented

- PTY-backed terminal with full terminal resize, job control, signal delivery and complete VT100/xterm behavior.
- Wireless ADB pairing/transport. ADB shell authorization does not grant root.
- Persistent custom shortcut-key editor and configurable terminal foreground/background text colors are not implemented yet.
- Persistent customizable shortcut keys.
- Runtime validation on physical devices and release signing.

## Platform constraints

1. An ordinary Android app cannot call `chroot` or mount filesystems. PRoot uses ptrace-based path/process translation and runs under the app's Android UID.
2. Wireless Debugging pairing creates an ADB trust relationship; it does not grant root. ADB shell commands normally run as Android's shell UID and remain subject to Android security restrictions.
3. The official generic AArch64 rootfs is a bootstrap userspace, not a preconfigured desktop image. It does not include KDE or a graphical desktop.
4. PRoot is not hardware virtualization. Guest AArch64 userspace runs on a compatible AArch64 Android device, subject to Android kernel and SELinux restrictions.
5. The PRoot runtime is GPL-licensed upstream software; its source and license notices must accompany redistribution.

## Sources

- Arch Linux ARM: https://archlinuxarm.org/about/downloads
- Arch Linux ARM generic AArch64: https://archlinuxarm.org/platforms/armv8/generic
- PRoot Android build: https://github.com/green-green-avk/build-proot-android
- PRoot source: https://github.com/green-green-avk/proot

## Build

Use the **Android CI** workflow in GitHub Actions. It downloads and verifies the current official rootfs, fetches a pinned PRoot package and verifies its Git blob hash, then uploads the debug APK as `ArchDroid-debug-apk`.

## License

Application source and bundled third-party components retain their respective licenses. See the upstream PRoot repository for its GPL license and source terms.
