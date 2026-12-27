# ReelPilot V2 verification

Prepared 17 November 2026 (Asia/Calcutta). Existing application upgraded in place. Version 2.0.0 / code 2.

## Automated build

Final command used installed Java 17.0.6, project-local Gradle 8.13 and SDK 36 / Build Tools 36.1.0:

```powershell
:app:assembleDebug :app:testDebugUnitTest :app:lintDebug -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false
```

The compiler flags avoid a Windows/OneDrive incremental-cache file lock observed during an earlier run; no production behavior or dependency change is implied.

- assembleDebug: PASS. Kotlin/resource compilation, merged manifest, duplicate classes, DEX and APK packaging succeeded.
- testDebugUnitTest: PASS, 54 tests, zero failures/errors.
- lintDebug: PASS, zero errors and 18 warnings. Warnings: version update advisories (9), redundant API check (1), English native overlay text (8). No error baseline was added.
- No new third-party library. Existing Gradle runtime dependencies resolve and duplicate-class validation passes.
- apksigner: final debug APK verifies with APK Signature Scheme v2. Debug certificate SHA-256: c0807fa26e4675854aed3142e861752bc56c577b368ba2b1505cba6b48dc4e50.
- aapt2 packaged manifest: com.reelpilot.app, code 2, version 2.0.0, minimum SDK 26, target SDK 36. Microphone/overlay/foreground permissions and Android binding-protected services are configured.

| Test suite | Tests |
| --- | ---: |
| ConnectionStateTracker | 4 |
| AutoScrollManager | 16 |
| ReelCompletionDetector / explicit timeline parsing | 13 |
| CommandProcessor | 8 |
| Actual file-backed SettingsRepository | 6 |
| UtteranceCommandGate | 7 |

Covers connection permission/binding/grace/late callbacks; aliases/video-versus-scroll commands; partial confidence/stability/duplicate suppression; timer/manual/smart scheduling; pause/resume/stop; interval validation; manual priority; playback hold/override; genuine end/loop progression; stale/getter/seek/paused/missing-signal rejection; passive completion activation; settings persistence and legacy silent migration.

## Android 14 emulator

Used installed Pixel_6_Pro_API_34 headlessly in read-only mode with no saved userdata/snapshot. V2 and a separate native playback fixture were installed. Permissions were granted through normal Android Settings and consent screens. No accessibility setting was toggled programmatically. The final emulator was stopped after testing.

Verified:

- V2 installation/launch and preserved architecture/UI/settings.
- Accessibility consent and actual binding. Normal Activity close/reopen remained Connected without toggling.
- Reinstall/update recovered the binding after Connecting without toggling; dumpsys showed the live service and no crashed service.
- Force-stop/reopen on this emulator removed Android's enabled accessibility component. V2 accurately reported Permission disabled. Manual re-enablement was necessary because Android removed consent. This is not reported as automatic reconnection success.
- Genuine APPLICATION_OVERLAY window, compact/expanded controls and accurate connection/playback indicators.
- Native Next/Previous accessibility gesture success callbacks and Android Back; these actions were delivered to the fixture.
- Smart: actual decoded MediaPlayer WAV position samples and end callbacks produced one successful automatic swipe for each of two successive completed identities. New fixture content was observed between gestures. Later Play resumed paused media and its actual end produced one further successful automatic swipe.
- Pause video reached MediaSession.onPause. The player remained paused for over 9 seconds (and longer while logs were inspected), Smart remained held, and Resume scrolling did not play media or trigger a swipe. Play video reached MediaSession.onPlay and resumed real playback.
- Stop cancelled automatic work. Later fixture end signals while stopped caused no additional automatic gestures.
- Drag toward bottom-right clamped the expanded overlay to [558,2084][1440,3036] within the usable 1440×3120 display. Hide removed the overlay/foreground service; accessibility and optional media listener remained system-bound.
- No AndroidRuntime crash was recorded in the final run.

The first Smart fixture test revealed that passive observation could consume completion before activation. The production fix gates completion consumption on armed/unheld Smart and resets tracking on a new start. A regression test was added, all tests rebuilt successfully, and the corrected emulator sequence was repeated successfully.

The fixture is a native media/scroll integration test, not a Reel emulator: an actual 8-second silent WAV is decoded by MediaPlayer; published callbacks use measured positions and actual onCompletion. A native ScrollView can fling across multiple visual rows with one gesture. Counts here refer to dispatchGesture success callbacks, not a claim that every generic scroll view advances exactly one row.

## Recorded timings

All measured swipes use configured gesture duration 350ms. Sources are explicitly button/automatic; no spoken command was exercised.

| Source / command | Dispatch after trace receipt | Completion after receipt |
| --- | ---: | ---: |
| Button Previous | 12.46ms | 376.49ms |
| Button Next | 22.86ms | 378.81ms |
| Automatic Next (first end) | 17.21ms | 398.50ms |
| Automatic Next (second end) | 20.25ms | 374.23ms |
| Automatic Next (after Play) | 17.10ms | 373.29ms |
| Button Video Pause | 0.06ms | 28.12ms request accepted |
| Button Video Play | 0.05ms | 15.61ms request accepted |
| Button Back | 0.03ms | 2.62ms global action accepted |

Media/Back request timings are not confirmation of rendering/animation completion. Low sample counts are debugging evidence, not benchmarks or zero-latency claims. Recognition timestamps begin when Android delivers a result; acoustic/provider latency requires live speech tests.

## Limits and unperformed checks

No physical Android device was connected. Live speech/provider cues, partial scores, hands-free microphone behavior and actual speech-to-action latency were not tested with spoken audio. Unit tests verify parsing/duplicate gates and code-level lifecycle constraints. No audible silence measurement was performed in the no-audio emulator: silence is verified by removal of ReelPilot tone paths, disabled overlay click effects and settings tests. Video-app audio is never muted.

No current Instagram/Facebook/YouTube account/version was used for V2 integration testing. Smart duration/position/identity and media Play/Pause are not claimed verified in those apps. Android may publish no usable session or playback nodes; Smart waits safely, with explicit Timer/Manual alternatives. Accessibility timeline fallback and in-flight manual-over-automatic replacement are implemented and unit/code checked; they were not independently exercised against current target apps. OEM force-stop/rebind policy and Android version-specific microphone eligibility require phone acceptance testing.

Approval-review capacity/authentication/rate-limit failures interrupted emulator work; no rejected action was bypassed. Review later recovered, the user requested retry, and the remaining Smart/playback checks were completed. No verification remains blocked by that incident.

Files: ReelPilot-v2-debug.apk, ReelPilot-v2-source.zip, SHA256SUMS.txt, CHANGE_REPORT.md, MODIFIED_FILES.txt and reports/. V1 deliverables remain untouched in the parent directory. Setup and phone acceptance instructions are in the project README.md and TESTING.md.
