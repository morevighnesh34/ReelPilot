# Changelog

All notable changes to ReelPilot are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project uses [Semantic Versioning](https://semver.org/).

## [2.0.0] - 2026-11-17

### Added

- Accessibility connection monitoring with Connected, Connecting, Disconnected, and Permission disabled states.
- Voice command parsing with aliases, partial/final deduplication, push-to-talk, and hands-free sessions.
- Smart, Timer, and Manual automation modes with playback holds and manual-over-automatic priority.
- Floating `WindowManager` overlay with compact and expanded controls, drag, edge clamping, opacity, and size settings.
- Media-session bridge and an isolated native `MediaPlayer` validation fixture.
- 54 unit tests covering command parsing, connection state, automation scheduling, completion detection, speech gating, and settings persistence.

### Changed

- Upgraded the existing V1 application in place to version `2.0.0` (version code 2).
- Migrated legacy sound preferences to silent scrolling by default.
- Added GitHub Actions CI, Dependabot configuration, MIT license, and cleaned repository documentation/assets.

### Fixed

- Prevented passive media observation from consuming Smart completion before automation is armed.
- Fixed overlay startup by creating the window with an explicit display context.

### Verification

- `:app:assembleDebug`, `:app:testDebugUnitTest`, and `:app:lintDebug` passed in the recorded V2 verification run.
- Android 14 emulator checks covered accessibility binding, overlay controls, media-session playback, Smart completion, pause/resume holds, and silence behavior.
- No physical-device testing or current Instagram/Facebook/YouTube integration testing is claimed. See `docs/verification/v2.md` for details and limits.
