# Third-party notices

## Termux terminal libraries

ArchDroid vendors the upstream `terminal-emulator` and `terminal-view` modules from:

- Project: https://github.com/termux/termux-app
- Pinned upstream commit: `8629e632fcb95da272221be327db653fb24befe9`
- Upstream license notes: https://github.com/termux/termux-app/blob/8629e632fcb95da272221be327db653fb24befe9/LICENSE.md

The upstream project identifies the Terminal Emulator for Android code used by these modules as Apache License 2.0. The application module, Termux bootstrap, `termux-shared`, apt/dpkg and Termux `pkg` runtime are not included as Gradle dependencies.

## Launcher icon

The launcher foreground glyph is adapted from the Termux launcher artwork in the same pinned upstream repository. The upstream repository states that its application repository is GPLv3-only. The upstream source and its license information are available at the URL above. ArchDroid's application ID remains `dev.archdroid`.

## Source availability

This repository includes the ArchDroid integration code and pins the upstream terminal source as a Git submodule. The corresponding source for the distributed APK is available from this repository and the pinned upstream commit.
