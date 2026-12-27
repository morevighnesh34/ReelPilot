# ReelPilot

**Voice- and gesture-controlled Android overlay for navigating vertical feeds.**

![ReelPilot home screen](docs/assets/reelpilot-home.png)

ReelPilot is a native Android app built with Kotlin and Jetpack Compose. It uses Android accessibility gestures, speech recognition, and a floating `WindowManager` overlay to navigate vertical feeds without touching the screen. No account, backend, API key, saved recordings, or custom cloud service is required.

[Download latest release](https://github.com/morevighnesh34/ReelPilot/releases/latest) · [Verification report](docs/verification/v2.md) · [Phone test checklist](TESTING.md)

> **Project status:** Personal/experimental Android project. Accessibility, media-session, and target-app behavior vary by Android version, OEM, and app. Review the limitations below before installing. ReelPilot is not affiliated with Instagram, Facebook, YouTube, or Google.

## What it does

- Controls the next/previous item with Android accessibility swipe gestures.
- Accepts push-to-talk and hands-free voice commands through Android `SpeechRecognizer`.
- Provides a real floating overlay with compact and expanded controls.
- Supports Smart, Timer, and Manual automation modes.
- Keeps scrolling silent by default and stores no recordings or notification contents.
- Includes unit tests, lint checks, and an isolated media-session validation fixture.

## At a glance

| Item | Details |
| --- | --- |
| Platform | Android 8.0+ / API 26+ |
| Language | Kotlin 2.2.21 |
| UI | Jetpack Compose + Material 3 |
| Build | Gradle 8.13, AGP 8.13.2, JDK 17, compile/target SDK 36 |
| Package | `com.reelpilot.app` |
| Version | `2.0.0` (version code 2) |
| Build type | Debug-signed personal testing build |

## Install

Download the latest APK from [GitHub Releases](https://github.com/morevighnesh34/ReelPilot/releases/latest) and install it on Android 8.0 / API 26 or newer. This is a debug-signed personal testing build. Copy it to your phone and allow installation from the app that opens it, or use:

```sh
adb install -r ReelPilot-v2-debug.apk
```

Open **Setup** and grant the permissions you want:

1. **Accessibility:** open Android Accessibility Settings, select ReelPilot scrolling controls and enable it manually. Android 13+ sideload restrictions may require App info → ⋮ → Allow restricted settings. ReelPilot never enables, toggles or starts its accessibility service itself.
2. **Microphone:** grant microphone permission for voice. Check the system microphone privacy switch. Permanently denied permission can be changed in Android app settings.
3. **Display over other apps:** enable ReelPilot, return to Pilot and tap Show floating controls.
4. **Notifications:** grant permission on Android 13+ for persistent voice/overlay controls with Stop. Android's Active apps panel remains available if notifications are denied.
5. **Optional media access:** Android authorizes access to published media sessions through notification-listener access. The system consent grants broad notification access; ReelPilot does not read, reply to or store notification contents. This permission is optional. Enable it only if you want media-session playback controls and completion detection.

Open the desired Reels/Shorts feed and use the floating controls. ReelPilot cannot distinguish a Shorts/Reels feed from every other page in that app; start automation only on the intended feed. Automatic gestures are limited to Instagram, Facebook and YouTube unless Allow other vertical apps is explicitly enabled. Protected Android screens, launchers and ReelPilot are blocked for swipes.

## Accessibility connection

Permission and the actual system binding are separate states:

- **Connected:** a live AccessibilityService instance has received Android's binding callback.
- **Connecting:** permission is enabled but Android has not finished binding; passive checks continue.
- **Disconnected:** permission remains enabled, but no live binding arrived within the 15-second grace period. Late bindings are still accepted.
- **Permission disabled:** the component is absent from Android's enabled-service list.

The runtime observes settings changes, system accessibility state and live binding callbacks, with quick startup checks and a five-second health check. It does not persist a connection boolean, repeatedly restart the service or require toggling after ordinary Activity reopen. `onUnbind` and `onDestroy` detach only their own live gateway and cancel automation/listening.

**Force-stop is different from closing the Activity.** In the tested Android 14 emulator, force-stop removed the component from the enabled accessibility-services list. The app correctly displayed Permission disabled. Android/OEMs can also delay or stop bindings. ReelPilot cannot override those decisions; if Android removed permission, you must enable it again manually. Active voice and automation never silently resume after process death.

## Voice commands

Speak one command after the listening indicator. Each push-to-talk tap accepts one utterance. The floating microphone follows the saved listening mode.

| Say | Action |
| --- | --- |
| Next, Down, Next reel, Scroll down, Go to next video | Swipe up to the next item |
| Previous, Up, Previous video, Scroll up | Swipe down to the previous item |
| Back, Go back | Android Back |
| Pause, Pause scrolling | Pause automatic scrolling |
| Resume, Resume scrolling | Resume a paused scrolling session |
| Pause reel, Pause video | Request video pause and hold automation |
| Play, Play reel, Play video, Resume video | Request video playback |
| Stop, Stop listening | Stop scrolling and microphone |
| Faster / Slower | Change Timer interval by 3 seconds, bounded to 3–120 |
| Auto scroll on, Auto scroll, Start scrolling | Explicitly arm the selected automation mode |
| Auto scroll off, Stop scrolling | Stop automation, keep voice available |

Video pause and scrolling pause are independent. Resume scrolling does not play a paused video. Play video does not enable stopped auto-scroll. A Pause video request holds automation even if the target app rejects playback control. A successful Play request or manual navigation releases the explicit request; a reported paused/buffering state can still hold automation. Scroll while video is paused is a separate opt-in override.

Commands normalize case, punctuation and whitespace, with aliases and recognition variants. Unknown/multi-command phrases are rejected. Fast mode accepts only exact simple navigation partials with confidence ≥0.85 and at least two stable observations spanning 80ms. Ambiguous Pause/Play/Stop/Auto prefixes and providers without confidence scores wait for final results. A committed partial suppresses all further commands from that utterance, including its final result.

The command path has no intentional action delay: typed commands route synchronously, swipes dispatch immediately until their platform callback suspends. Manual navigation cancels automatic jobs and can supersede an automatic platform gesture; manual/manual overlap is rejected. Pending automatic work waits until manual control finishes.

Debug logs under `ReelPilotLatency` include monotonic result-received, command-recognized, dispatched and completed timestamps. Timing starts when Android delivers recognition, not when you begin speaking. Button and automatic traces use the same fields with explicit sources. Non-gesture completion means action request accepted, not confirmed media rendering or Back animation completion.

## Smart, Timer and Manual

- **Smart completion:** advance only after a verified playback end or measured loop. It has no silent timer fallback. If reliable signals are unavailable, it waits and reports why; select Timer or Manual explicitly.
- **Fixed timer:** wait the user interval, swipe, then wait again. This is scheduling, not video-end detection.
- **Manual only:** only voice/button navigation; automatic start is rejected.

Media-session detection requires a unique session matching the foreground app, meaningful content identity, valid duration/position, real provider-reported position updates and credible progression from the beginning. Cached positions and Android-extrapolated `MediaController.getPlaybackState()` getter values are status-only and cannot complete a video. Actual `onPlaybackStateChanged` samples are used. Detection rejects stale timestamps, implausible jumps/seeks, paused/buffering/unknown states and starting near the end. Repeated completion signals are consumed once; navigation waits for distinct next-content data.

When fresh media timelines are unavailable, bounded accessibility scans look for one visible SeekBar/Slider explicitly labelled with elapsed/total times, together with unambiguous playback controls. Percentages, unrelated clocks, buttons alone and blind screen coordinates cannot indicate completion. This fallback may advance only once when the app exposes no distinct identity for subsequent videos; it then waits safely instead of repeatedly skipping. A timer is never presented as detection.

**Instagram, Facebook and YouTube support depends on their published sessions and accessible UI in your installed version.** Many feeds expose no reliable duration, position or per-video identity. V2 does not claim verified smart completion or playback support in those target apps. Media end → swipe integration is tested separately using the native MediaPlayer fixture in `validation/`.

Playback control first uses advertised absolute media-session Play/Pause actions, or an advertised toggle with a known current state. It falls back to visible labelled accessibility controls. Ambiguous sessions, absent controls and rejected actions produce Unsupported status. No arbitrary center tap, app injection, screen recording, notification-content scraping or custom backend is used.

## Overlay and silence

The genuine foreground overlay retains dragging, expand/collapse, edge clamping, opacity and size settings. Compact: Mic, Next, expand, Stop. Expanded: Previous, Back, Video Play/Pause, Scroll Pause/Resume, Auto toggle, mode cycle, live connection/mic/playback/detection indicators and Hide. Opacity changes update the existing window. Android 12+ effective opacity is capped at 80% for obscured-touch restrictions.

ReelPilot generates **no scrolling, Next/Previous or automatic gesture tones**. Legacy sound preferences are migrated to off. Overlay button click sounds are disabled. Separate optional Voice feedback is off by default and speaks status only with the microphone off; it never confirms Next/Previous. Vibration remains optional. ReelPilot does not mute video-app audio. Android's speech provider may generate its own recognition cues, which ReelPilot cannot universally suppress without affecting other audio.

Stop cancels future scheduling and recognition immediately. One platform gesture already dispatched may finish. Hide removes the overlay and stops automation/listening. Locking the phone pauses scrolling and stops microphone sessions; unlocking does not auto-resume them.

## Hands-free and privacy

Android SpeechRecognizer is a session API. ReelPilot prefers available on-device recognition on Android 12+, then requests offline processing from the installed provider. The provider may still process audio online under its privacy policy. ReelPilot stores no recordings, notification contents or sampled media metadata. Recognized history stays in memory, limited to 40 entries.

Healthy hands-free sessions reuse the recognizer and restart after a 200ms cooldown following recognized speech; this does not delay the current command. Provider silence hints are 350/250ms and may be ignored. Errors recreate the recognizer, back off for 1/2/4/8/16 seconds and stop on the sixth consecutive error. Requests have a 20-second watchdog; a hands-free run ends after 15 minutes. Stop releases the recognizer and cancels callbacks.

Foreground eligibility and permissions are checked. Android can reject background microphone starts; start from the visible app when directed. A floating tap works only where Android permits it. Services use START_NOT_STICKY and never promise unlimited background access or unattended restart after termination.

## Build from source

Open this existing folder in an Android Studio compatible with AGP 8.13.2. Pinned configuration remains Gradle 8.13, AGP 8.13.2, Kotlin/Compose compiler 2.2.21, Compose BOM 2025.10.01, lifecycle 2.9.4, DataStore 1.1.7, coroutines 1.10.2 and JUnit 4.13.2. Compile/target SDK 36, Build Tools 36.1.0, min SDK 26, Java 17. No new third-party library was added for V2.

Install SDK Platform 36 and Build Tools 36.1.0. Select JDK 17 for Gradle and generate machine-specific `local.properties` through Studio or set `sdk.dir` yourself.

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-17'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

```sh
chmod +x gradlew
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. First build downloads pinned dependencies. The wrapper verifies the Gradle distribution checksum. `:app:dependencies --configuration debugRuntimeClasspath` shows the resolved graph. Build outputs, local SDK paths, caches, and signing keys stay untracked. Publishing a production build requires your own release signing key and applicable store declarations.

GitHub Actions runs the same build, unit-test, and lint checks on pushes and pull requests through `.github/workflows/android-ci.yml`.

## Verification and architecture

The existing Compose → AppStateViewModel → application-scoped AppRuntime architecture is preserved. Accessibility supplies the live gesture gateway. The runtime shares command, speech, automation, settings, completion and media state across Activity and foreground overlay/voice services. DataStore persists validated settings; sessions never auto-start from saved preferences.

Run `:app:testDebugUnitTest` for parser aliases, partial/final deduplication, lifecycle states, scheduling/manual priority, playback holds, smart completion validity and actual file-backed settings persistence. Run `:app:lintDebug` for Android static checks. `TESTING.md` contains phone acceptance checks. `docs/verification/v2.md` records actual build/emulator outcomes and explicitly separates them from target-app and physical-device testing; `docs/verification/v1.md` preserves the original verification notes. Screenshots from verification are under `docs/assets/`. `validation/README.md` describes the isolated media-session fixture.

API references: [Accessibility services](https://developer.android.com/guide/topics/ui/accessibility/views/service), [MediaSessionManager](https://developer.android.com/reference/android/media/session/MediaSessionManager), [SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer).

## License

MIT © 2026 Vighnesh More. See [LICENSE](LICENSE).
