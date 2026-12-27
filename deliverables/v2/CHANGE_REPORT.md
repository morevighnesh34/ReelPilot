# ReelPilot V2 change report

Updated in the existing project on 17 November 2026 (Asia/Calcutta). Version 2.0.0 / code 2. V1 artifacts remain in the parent deliverables folder. No new third-party dependency was added. Full modified/added-file inventory: `MODIFIED_FILES.txt`, compared against the retained V1 source archive.

## Accessibility root cause and fix

V1's runtime held a callback-only MutableStateFlow<Boolean>; its gateway considered any non-null service reference connected. It detached in onDestroy but did not handle onUnbind. The UI could label enabled permission plus false runtime state as connecting indefinitely. This confused permission, delayed binding and an actual missing binding; it did not explain Android's force-stop behavior.

V2 derives connection status from both the enabled component and a service instance that has received onServiceConnected and still has live serviceInfo. Shared idempotent cleanup handles onUnbind/onDestroy, cancels inspection work and only detaches that instance. Permission observation uses a secure-settings observer, AccessibilityManager listener, startup checks and periodic health checks. A 15-second grace distinguishes Connecting from Disconnected; late system connections are still accepted. No service is manually started, restarted or toggled. No connection boolean is persisted or static.

Ordinary Activity reopen and APK-update reconnection were verified without toggling. Force-stop in the API 34 emulator removed the component from Android's enabled accessibility list. V2 correctly showed Permission disabled. An app cannot restore that consent or guarantee Android/OEM rebinding. This is a system limitation separate from the corrected indefinite Connecting UI.

## Sound and responsiveness

Removed ReelPilot's ToneGenerator command-feedback path. Legacy sound preferences validate/migrate to off; Next/Previous and automatic gestures have no tone path. Native overlay buttons disable click sound effects. Separate optional TTS voice feedback is off by default, only speaks non-navigation control status with the mic off, and never changes target-app audio. Android speech-provider cues may still sound; no stream muting is used.

Precompiled command normalization patterns and separate typed video/scroll commands. Non-swipe routing is synchronous; swipe execution begins undispatched until the genuine gesture callback suspends. Manual navigation cancels automatic coroutine work, guards manual/manual overlap and can supersede a dispatched automatic gesture using Android's dispatchGesture behavior. Automatic scheduling/completion is held during manual commands.

Healthy recognition sessions reuse the provider and restart after 200ms, reduced from 1000ms; this cooldown never delays the current action. Errors recreate the provider and retain bounded exponential backoff, watchdog and maximum run/error limits. Stable exact navigation partials require ≥0.85 confidence and two observations over ≥80ms. Other partials wait for final. One utterance commits once, including partial/final disagreement. Provider confidence and silence-hint support vary.

ReelPilotLatency logs result receipt, parse/recognition, dispatch and completion with an explicit source. No raw speech or media identity is logged. The UI shows the latest timing. Actual emulator button swipes dispatched in 12.46–22.86ms and completed in 376.49–378.81ms with 350ms configured gestures. These two samples are not spoken-command latency or a performance guarantee. Three automatic swipes completed in 373.29–398.50ms. Live spoken latency was not measured.

## Genuine completion detection and playback

ReelCompletionDetector consumes real samples, requiring duration, position, content identity and credible progression from the start. It rejects cached timestamps, getter-only/extrapolated positions, seeks/jumps, near-end starts, paused/buffering/unknown states, repeat identities and obsolete callbacks. It accepts a measured end or end-to-start loop once, then waits for distinct next-content data. Passive observation while automation is off/held cannot consume an armed completion; the emulator exposed this activation bug and the fix has a regression test.

MediaSessionBridge uses optional user-granted notification-listener authorization and selects a single session matching the foreground package. It uses actual onPlaybackStateChanged data. Android may extrapolate MediaController.getPlaybackState getter positions, so getter-only values report status and cannot qualify as completion. Controller generations reject queued callbacks from replaced sessions. No notification contents are read/stored.

When a fresh media timeline is unavailable, bounded/throttled accessibility scans accept only one explicit elapsed/total SeekBar/Slider plus unambiguous playback controls. Percentages, buttons alone, vague state changes and blind coordinates are not completion signals. This generic UI fallback may be unable to distinguish subsequent same-duration videos and then waits safely. No app-specific completion event is invented.

Modes: Smart waits for reliable completion with no automatic timer fallback; Timer explicitly schedules the selected interval; Manual only runs user commands. Unsupported Smart shows availability status and waits until the user changes mode.

VIDEO_PLAY/VIDEO_PAUSE are independent of SCROLL_PAUSE/SCROLL_RESUME. Playback uses advertised absolute media actions, or advertised toggle with known state, then visible labelled accessibility controls. Unsupported/ambiguous actions report limitations. Pause video holds automation even if playback control fails; Play does not enable stopped scrolling. Separate scroll-while-paused opt-in is persisted.

Actual MediaPlayer → MediaSession callbacks → Smart detection → gesture → new identity was verified in the isolated `validation/` Android app. Independent media Play/Pause, playback hold and Resume scrolling remaining distinct were verified there. This is not Instagram/Facebook/YouTube verification. Target-app media metadata, playback controls and completion capability remain dependent on the installed app versions; V2 makes no verified target-app Smart/playback claim.

## Overlay, settings and validation

Extended the existing real WindowManager overlay with Video Play/Pause, separate Scroll Pause/Resume, mode switching and live binding/mic/playback/completion state. Kept compact/expanded dragging and clamping. Opacity updates the existing window; notification updates are deduplicated and separated from partial transcript updates. Shared runtime logic drives every control. Overlay edge clamping and service/window removal were verified.

DataStore persists the new mode, voice feedback, fast-command and pause-override preferences. Duplicate protection is always enabled. Existing interval, gesture, language, vibration and overlay preferences remain validated.

Gradle assembleDebug, testDebugUnitTest and lintDebug all pass: 54 tests, zero failures/errors, zero lint errors. There are 18 nonblocking warnings (version update advisories, one redundant API check and English overlay text). APK signature and packaged version/permissions were verified. Detailed evidence and scope: `VERIFICATION.md` and `reports/`. Physical-device speech, OEM restrictions and current social-app integration still require phone acceptance checks in `TESTING.md`.
