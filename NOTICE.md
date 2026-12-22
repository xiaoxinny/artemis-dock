# Artemis Dock — License, attribution and modifications

Artemis Dock is a modified fork of **Artemis Android**
([`ClassicOldSong/moonlight-android`](https://github.com/ClassicOldSong/moonlight-android)),
which is itself based on **Moonlight Android** by Cameron Gutman and contributors. The
project is licensed under the **GNU General Public License, version 3.0 (GPL-3.0)**. The
complete license text is retained unmodified in [`LICENSE.txt`](LICENSE.txt).

The `app/src/main/jni/moonlight-core/moonlight-common-c` submodule
(`ClassicOldSong/moonlight-common-c`, used for the Moonlight/Sunshine streaming protocol)
is distributed under GPL-3.0 as well and retains its own `LICENSE.txt`; `enet` retains
its `LICENSE` file.

## Upstream sources

- **Upstream base:** [`ClassicOldSong/moonlight-android`](https://github.com/ClassicOldSong/moonlight-android)
  (`moonlight-noir` commit `3397ec7`, 2025-10-18). The upstream README, disclaimer,
  build notes, authors and license are retained.
- **External-display Presentation work:** ported from commits `877c5c2` and `70b1c1f`
  in [`bynkook/moonlight-android`](https://github.com/bynkook/moonlight-android)
  (GPL-3.0), without the unrelated low-latency codec changes.
- **Public fork / complete corresponding source:** [`xiaoxinny/artemis-dock`](https://github.com/xiaoxinny/artemis-dock).
  Full upstream commit history and this fork's changes are present in the public
  repository. A complete source archive (including the `moonlight-common-c` submodule
  contents) is attached to every release alongside the APKs.

## Modifications in this fork

Artemis Dock adapts Artemis Android into a docked-phone controller for an external
monitor streamed from Sunshine/Apollo:

- **External-display dock mode:** Android `Presentation` hosting in a foreground
  service, compatible transparent surface setup, Home/background keep-alive, 40 Mbps
  default dock bitrate, frame-rate rounding fixes, and debug-file logging gated on
  `BuildConfig.DEBUG`.
- **Dock controller UI:** floating top status/control bar, labelled Phone keys, Full
  keys, Menu and Exit actions with haptics and exit confirmation, mutually exclusive
  keyboards, and controller IME/InputConnection handling.
- **Input and automation:** input ownership release/reclaim across focus loss and
  return, remote/phone input indicator, **Ctrl+Alt+Shift+Z** input toggle, remote
  Alt+Tab via **Ctrl+Alt+Shift+T** and GameMenu, return-to-controller redirects, and
  monitor-attach auto-connect to the remembered host/app.
- **Branding and packaging:** custom launcher and notification icons, release label and
  signing configuration, release logging cleanup, and an installer-friendly manifest
  (removed unused legacy permissions, Android TV EPG/poster components and the optional
  accessibility service).
- **Reliability:** separate excluded stream-host task with a branded status fallback,
  background controller teardown guard, controller recreation, and a partial wake lock
  while a Presentation session is active.
- **Release distribution:** signed APKs, complete corresponding source archive and
  SHA-256 checksums are published on GitHub Releases. Signing credentials are kept
  private and are not part of the repository; debug builds use the standard Android
  debug key.

## License and warranty

This program is free software: you can redistribute it and/or modify it under the terms
of the GNU General Public License as published by the Free Software Foundation, either
version 3 of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but **WITHOUT ANY
WARRANTY**; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See [`LICENSE.txt`](LICENSE.txt) for the full terms, including the
conditions for conveying modified source and object code.
