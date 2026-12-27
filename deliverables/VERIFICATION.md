# ReelPilot verification

Prepared 17 November 2026 (Asia/Calcutta).

## Automated results

- `:app:assembleDebug`: **PASS**. Kotlin compilation, resource processing, merged manifest, duplicate-class check, dexing and debug packaging completed.
- `:app:testDebugUnitTest`: **PASS**, 22 tests, zero failures / errors. Command parsing: 7; coroutine scrolling: 10; actual file-backed DataStore persistence and validation: 5.
- `:app:lintDebug`: **PASS**, zero errors. Remaining advisories concern pinned dependency versions, a redundant API check and English-only text in the native overlay. No lint baseline or error suppression was used.
- `:app:dependencies --configuration debugRuntimeClasspath`: resolved successfully. Compose BOM and Gradle selected compatible transitive versions. Duplicate-class validation passed.
- Gradle 8.13 download SHA-256 matched the official distribution checksum; the wrapper enforces that checksum on future downloads.
- APK signing and packaged manifest checks were run using installed Android Build Tools 36.1.0. See the APK checksum in `SHA256SUMS.txt`.

Build environment: installed API 36 SDK / Build Tools 36.1.0, Android Studio bundled Java 17.0.6, project-local Gradle 8.13, Kotlin 2.2.21. The previously installed IDE Kotlin compiler was 1.8.20; the project uses its pinned Gradle Kotlin / Compose compiler instead.

## Android 14 emulator checks

Tested on the installed Pixel 6 Pro API 34 emulator in **headless read-only mode**, without saving its userdata or snapshots:

- APK installation and cold / warm launch succeeded.
- Dark Compose UI rendered, including permission statuses, scrolling settings and command history.
- Microphone denial showed an actionable message and kept the application running.
- Accessibility Settings link exposed the service and its standard Android consent prompt. Enabling it through the normal settings UI resulted in a bound service with gesture capability.
- Display-over-apps setup opened the correct Android settings page. Permission was granted using its normal toggle.
- The floating controls started from the app as an actual **APPLICATION_OVERLAY** window with a **specialUse foreground service**, notification and 0.8 window opacity.
- Expanded controls rendered. Dragging toward the bottom-right edge clamped the overlay to `[558,2385][1440,3036]` inside the usable 1440×3120 display.
- The floating Next button dispatched an Android accessibility swipe with YouTube foreground; command history recorded **“Swipe completed.”** The emulator's outdated YouTube showed an update page, so this confirms real gesture delivery / callback integration, not Shorts navigation.
- Hide removed the overlay and its foreground service. No AndroidRuntime crash remained in the corrected overlay run.

The first overlay test found a non-display-context startup crash. It was fixed by creating an explicit display context before the window context and adding a guarded initialization path; the corrected APK was rebuilt and the overlay test repeated successfully. Gesture coordinate calculation also uses active-window bounds with dynamic display metrics as fallback.

## Not verified

No physical Android device was connected, so **no physical-device testing is claimed**. Live spoken audio, provider-specific hands-free behavior, microphone foreground eligibility on each Android / OEM version, Reels / Shorts navigation and media playback in current Instagram / Facebook / YouTube versions require on-phone acceptance testing. The emulator's Google apps show a Play Protect / old-app limitation; no social-app account was used. Use `../TESTING.md` for the phone checklist.

## Files

- `ReelPilot-debug.apk`: final installable debug build, Android 8.0+.
- `ReelPilot-source.zip`: portable Android Studio project; includes sources, Gradle wrapper, documentation and unit tests. Excludes local SDK paths, caches, generated build directories and signing keys.
- `SHA256SUMS.txt`: checksums.
- `reports/`: build log, Android lint reports and JUnit XML results.
