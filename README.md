# ArchDroid

A native Android terminal project targeting Android 11+ (API 30), written in Kotlin. The UI is native Jetpack Compose / Android Views; no WebView and no Termux runtime.

## Project status

This repository was empty when initialized. This commit establishes the project direction and implementation constraints; it is not yet a complete terminal emulator or a distributable APK.

## Product architecture

- UI: Kotlin + Jetpack Compose, Material 3, native Android views only.
- Terminal renderer: a dedicated terminal surface with ANSI/VT parsing, scrollback, selection, clipboard, font scaling and pinch zoom. Terminal sessions are independent per tab.
- Linux userspace: official Arch Linux ARM AArch64 generic rootfs, unpacked into app-private storage on first launch. A user-mode compatibility layer (proot) is required because an ordinary Android app cannot call chroot or mount filesystems without elevated privileges.
- ADB shell: optional Wireless Debugging integration using the ADB pairing protocol and TLS transport. Pairing is explicit and user initiated; the app does not silently grant itself Android permissions.
- Build: GitHub Actions downloads the current official rootfs at build time, verifies its signature, and packages it as an APK asset. The large rootfs archive is not committed to Git.

## Important platform constraints

1. Pairing with Android Wireless Debugging creates an ADB trust relationship; it does not grant root. Commands run as Android's shell UID (normally UID 2000), subject to Android's security model.
2. Android's app sandbox does not permit an unprivileged app to chroot. Running Arch userspace therefore requires a compatible AArch64 proot implementation (or a rooted device). This project must not claim native kernel boot or hardware GPU acceleration for a userspace rootfs.
3. Arch Linux ARM is rolling release. Its official generic AArch64 rootfs is a bootstrap userspace, not a complete desktop image. Latest is resolved during each CI build and recorded with its checksum and signature metadata.
4. APK size will be very large because the rootfs is bundled. GitHub Actions artifact retention and Android package/install limits must be tested before promising a release size.

## Official rootfs

- Download page: https://archlinuxarm.org/about/downloads
- Generic AArch64 installation: https://archlinuxarm.org/platforms/armv8/generic
- Tarball: https://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz

The CI pipeline must fetch the matching .sig, verify it against the Arch Linux ARM signing key (fingerprint/key ID documented by the official project), and retain a manifest containing the resolved URL, SHA-256 and build timestamp.

## Planned milestones

- [ ] Native Compose shell UI and settings
- [ ] Terminal emulator backend with ANSI/VT support and PTY sessions
- [ ] Multi-tab session lifecycle and special-key toolbar
- [ ] Media background layer behind transparent terminal text
- [ ] AArch64 proot runtime integration
- [ ] First-run extraction with progress, cancellation, atomic install and integrity checks
- [ ] Wireless ADB pairing/connection and shell stream
- [ ] GitHub Actions build, APK artifact and CI smoke checks

## License

The application source will use a permissive open-source license. Third-party libraries and the Arch Linux ARM rootfs retain their own licenses and notices.