# Artemis Dock

Artemis Dock is a docked-phone controller fork of [Artemis Android](https://github.com/ClassicOldSong/moonlight-android) (GPL-3.0). It streams a full-screen desktop from a Sunshine/Apollo host to an external monitor over USB-C DisplayPort while the phone acts as the touchpad, keyboard and remote-control surface.

- **External-display dock mode:** Full External Display Mode is enabled by default. Video is shown on the external display through an Android `Presentation` hosted in a foreground service, with a separate controller UI on the phone. Backgrounding the app keeps the stream alive; use the ongoing notification, Recents, launcher or Alt+Tab to return to the controller.
- **Dock controls:** floating top bar with host and state, **Phone keys** (Android soft keyboard forwarded to the remote), **Full keys** (built-in PC keyboard), **Menu** and **Exit** with confirmation. Phone/Full keyboards are mutually exclusive and buttons use haptic feedback. Drag to move, tap to click, two-finger scroll; no persistent touchpad overlay. Default dock bitrate is 40 Mbps.
- **Input ownership:** pointer/keyboard capture is released to the phone when the controller loses focus (Home, Recents, other apps) and restored on return. The top bar shows `Remote input` or `Phone input`; toggle with **Ctrl+Alt+Shift+Z**. While `Phone input` is active, soft-keyboard text is not forwarded to the remote.
- **Remote Alt+Tab:** Android reserves plain hardware Alt+Tab for phone recent apps. Use **Ctrl+Alt+Shift+T** or **Menu → Send special keys → Alt + Tab (Switch remote windows)** to send Alt+Tab to the remote desktop. Returning to the app via Recents/launcher/Alt+Tab restores the live controller.
- **Auto-connect on monitor attach:** remembers the last dock host/app and connects once when an external display is attached while the PC list or app list is open (Settings option, default on). Unplug/replug re-arms it; a manual Exit is not auto-restarted.
- **Background survival:** background controller cleanup does not end the presentation session, the controller is recreated on return, and a partial wake lock is held while a dock session is active so CPU/network survive phone screen-off. If an OEM battery manager still force-stops the app, allow unrestricted background activity for Artemis Dock.
- **Recents/task cleanup:** the headless stream-host Activity uses its own excluded task; if it is shown briefly it displays a branded "Streaming to <host> on the external display" status view instead of a black window, with recents screenshots disabled on Android 13+.
- **Manifest and packaging:** the manifest omits unnecessary sensitive permissions/components (legacy storage/telephony, Android TV EPG/poster components and the optional accessibility service) for clean package-installation checks; settings remain complete. Release label is **Artemis Dock** (`com.xiaoxin.artemisdock`, signed release) and debug uses `com.xiaoxin.artemisdock.debug` (can coexist). Release builds write no debug file log and use the `Dock streaming` notification channel.
- **Clipboard:** upstream Smart Clipboard Sync and Menu → Upload/Fetch Clipboard are present, but require an Apollo-compatible host exposing `/actions/clipboard`; stock Sunshine does not provide that endpoint.
- **Downloads and source:** signed APKs, SHA-256 sums and complete corresponding source (including the `moonlight-common-c` submodule) are published on [GitHub Releases](https://github.com/xiaoxinny/artemis-dock/releases). Source is at [xiaoxinny/artemis-dock](https://github.com/xiaoxinny/artemis-dock).
- **Build:** `./gradlew :app:assembleNonRoot_gameRelease` (uses release signing properties when provided via `ARTEMIS_DOCK_KEYSTORE_PROPERTIES` or an untracked root `keystore.properties`; otherwise builds unsigned) and `:app:assembleNonRoot_gameDebug`. Signing credentials are not committed.
- **License (GPL-3.0):** [`LICENSE.txt`](LICENSE.txt) is retained unmodified; upstream attribution, source references and a summary of fork modifications are in [`NOTICE.md`](NOTICE.md).

---

# Artemis Android

Previously named Moonlight Noir

An open source client for [Apollo](https://github.com/ClassicOldSong/Apollo)/[Sunshine](https://github.com/LizardByte/Sunshine).

Artemis Android will allow you to stream your collection of games from your Windows PC to your Android device,
whether in your own home or over the internet.

Artemis is currently the best fork of Moonlight with loads of optimizations for office usage.

A more seamless experience with virtual display will be Artemis paired with [Apollo](https://github.com/ClassicOldSong/Apollo).

# Features

If you switch back to the main stream version, you'll be missing the following awesome features which are very unlikely to be added there:

1. Custom virtual buttons with import and export support.
2. [Custom resolutions](https://github.com/moonlight-stream/moonlight-android/pull/1349).
3. Custom bitrates.
4. [Multiple mouse mode switching](https://github.com/moonlight-stream/moonlight-android/pull/1304) (normal mouse, [multi-touch](https://github.com/moonlight-stream/moonlight-android/pull/1364), touchpad, disabled, local cursor mode).
5. Optimized virtual gamepad skins and free joystick.
6. External monitor mode.
7. Joycon D-pad support.
8. Simplified performance information display.
9. [Game back menu](https://github.com/moonlight-stream/moonlight-android/pull/1171).
10. Custom shortcut commands.
11. Easy soft keyboard switching.
12. Portrait mode.
13. Display on top mode, useful for foldable phones.
14. [Virtual touchpad space and sensitivity adjustment](https://github.com/moonlight-stream/moonlight-android/issues/1348#issuecomment-2236344729) for playing right-click view games, such as Warcraft.
15. Force use device's own vibration motor (in case your gamepad's vibration is not effective).
16. Gamepad debugging page to view gamepad vibration and gyroscope information, as well as Android kernel version information.
17. Trackpad tap/scrolling support
18. Natural track pad mode with touch screen
19. Non-QWERTY keyboard layout support
20. Quick Meta key with physical BACK button
21. Frame rate lock fix for some devices
22. Video scale mode: Fit/Fill/Stretch
23. View pan/zoom support
24. Rotate screen in-game
25. Add option to quit app directly
26. Samsung DeX scrolling support
27. Proper click/scroll/right-click for trackpad on generic Android tablet when using local cursor
28. Virtual Display integration with [Apollo](https://github.com/ClassicOldSong/Apollo)
29. Server Command integration with [Apollo](https://github.com/ClassicOldSong/Apollo)
30. Clipboard sync (requires Apollo)
31. SBS 3D for external Displays (Using AI MiDaS v2 Lite)

# Disclaimer

This is the `go away` version of Moonlight Android.

I got kicked from Moonlight and Sunshine's Discord server literally for helping people out.

This is what I got for finding a bug, opened an issue, getting no response, troubleshoot myself, fixed the issue myself, shared it by PR to the main repo hoping my efforts can help someone else during the maintainance gap.

Yes, I'm going away. Fixes and improvements on this fork are not necessarily be merged to the main repo either. I have also started [a fork of Sunshine called Apollo](https://github.com/ClassicOldSong/Apollo) and will add useful features that will never get merged by the main repo shortly. [Apollo](https://github.com/ClassicOldSong/Apollo) and [Moonlight Noir](https://github.com/ClassicOldSong/moonlight-android) will no longer be compatible with OG Sunshine and OG Moonlight eventually, but they'll work even better with much more carefully designed features.

The main repo had stayed silent for 5 months, with nobody actually responding to issues, and people are getting totally no help besides the limited FAQ in their Discord server. I tried to answer issues and questions, solve problems within my ablilty but I got kicked out just for helping others.

**PRs for feature improvements are welcomed here unlike the main repo, your ideas are more likely to be appreciated and your efforts are actually being respected. We welcome people who can and willing to share their efforts, helping yourselves and other people in need.**

**Update**: They have contacted me and apologized for this incident, but the fact it **happened** still motivated me to start my own fork.

## Downloads
* [Download APK directly](https://github.com/ClassicOldSong/moonlight-android/releases)
* [Use Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.limelight.noir%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FClassicOldSong%2Fmoonlight-android%22%2C%22author%22%3A%22ClassicOldSong%22%2C%22name%22%3A%22Artemis%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22nonRoot%5C%22%2C%5C%22matchGroutToUse%5C%22%3A%5C%22%241%5C%22%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22v(.%2B)%5C%22%7D%22%7D) (recommended)

## Building
* Install Android Studio and the Android NDK
* Run ‘git submodule update --init --recursive’ from within moonlight-android/
* In moonlight-android/, create a file called ‘local.properties’. Add an ‘ndk.dir=’ property to the local.properties file and set it equal to your NDK directory.
* Build the APK using Android Studio or gradle

## Authors

* [Cameron Gutman](https://github.com/cgutman)  
* [Diego Waxemberg](https://github.com/dwaxemberg)  
* [Aaron Neyer](https://github.com/Aaronneyer)  
* [Andrew Hennessy](https://github.com/yetanothername)

Moonlight is the work of students at [Case Western](http://case.edu) and was
started as a project at [MHacks](http://mhacks.org).
