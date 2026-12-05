# Termux terminal engine migration

## Pinned upstream

- Repository: https://github.com/termux/termux-app
- Branch snapshot: `master`
- Pinned commit: `8629e632fcb95da272221be327db653fb24befe9`
- Vendored as a Git submodule at `vendor/termux-app`.

The submodule is pinned to a commit, not a moving branch, so CI builds are reproducible.

## Required product identity

- Android application ID and namespace remain `dev.archdroid`.
- The app icon may use the upstream Termux icon artwork subject to the upstream license and attribution.
- Do not use `com.termux` as the application ID.
- Arch Linux ARM AArch64 is the only user-facing Linux distribution.
- Do not install or initialize the Termux bootstrap package, apt/dpkg environment, or Termux `pkg` command.

## Components to reuse

Reuse only the upstream terminal components:

- `terminal-emulator`: terminal state machine, PTY-backed `TerminalSession`, resize and signal handling.
- `terminal-view`: Android terminal rendering, keyboard/IME, selection, gestures and pinch zoom.
- The native JNI PTY implementation required by `terminal-emulator`.

Do not include the upstream `:app` module or its bootstrap download task. Do not include `termux-shared` unless a concrete required API is identified and reviewed.

## Arch session launch contract

Each tab owns a separate upstream `TerminalSession`. Its executable is the bundled Android AArch64 PRoot binary, with arguments that set the Arch rootfs as the root, bind Android runtime paths, and execute the Arch `/bin/bash --login`. The terminal session must use the actual PRoot process as the PTY child; do not start a pipe-based shell and do not fall back to Android `/system/bin/sh` silently.

The PRoot process must receive a validated environment, including `HOME=/root`, `USER=root`, `SHELL=/bin/bash`, a rootfs-based `PATH`, and `TERM=xterm-256color`. PRoot's simulated UID 0 is not Android root.

## Existing ArchDroid features to port

- multi-session tab management;
- custom shortcut row and key-state handling;
- unbounded user-adjustable terminal font size (bounded only by platform/rendering limits);
- background image, GIF and video with transparent terminal rendering;
- settings and persistence;
- Arch rootfs install, signature/hash validation, progress and diagnostic output;
- Wireless Debugging / ADB pairing UI and implementation, with permissions accurately described.

A feature is not considered migrated merely because the old Compose implementation remains in the repository. Each feature must be connected to the new terminal view and tested.

## Licensing

The upstream `termux-app` repository is GPLv3-only. The terminal-view and terminal-emulator modules contain separately licensed code and their own notices. Preserve upstream copyright and license notices, inspect all vendored module notices, and provide the corresponding source and modifications required by the applicable licenses before distributing binaries. The Termux icon artwork also needs its original attribution/licensing review.

## Acceptance checks

1. Build with submodules fetched recursively.
2. Confirm APK ID is `dev.archdroid`, not `com.termux`.
3. Inspect APK contents to ensure no Termux bootstrap ZIP, apt/dpkg root environment, or Termux package manager is bundled.
4. Confirm the APK includes the Arch rootfs and Android AArch64 PRoot runtime.
5. On an Android 11+ ARM64 device, launch two tabs and verify each has an independent PTY-backed Arch Bash session.
6. Verify `uname -m`, `cat /etc/os-release`, `pacman -V`, Ctrl+C, terminal resize, full-screen programs, and Unicode/ANSI rendering.
7. Verify no silent fallback to the Android shell occurs if Arch or PRoot setup fails.
