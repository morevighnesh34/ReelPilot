# Native playback validation fixture

This separate Android app validates ReelPilot's cross-process media-session integration. It is not part of the shipped ReelPilot APK. It decodes an actual silent 8-second WAV with MediaPlayer, publishes measured positions every 200ms, and reports an actual MediaPlayer completion callback. Its native scrolling feed changes media identity. Play/Pause actions are exposed through a standard MediaSession and labelled accessibility buttons.

Build on Windows with the installed SDK 36 / Build Tools 36.1.0 and JDK:

```powershell
.\validation\build.ps1 -Sdk 'C:\path\to\Android\Sdk' -Jdk 'C:\path\to\jdk'
adb install -r validation/build/fixture.apk
```

Enable ReelPilot accessibility and optional media access through Android Settings. Enable Other vertical apps for this fixture. Start ReelPilot's overlay, select Smart, open the fixture and explicitly enable Auto. Restart fixture playback if necessary to observe progression from the beginning. At actual completion, expect one swipe, a new identity and a fresh playback cycle. Pause video must hold scrolling. Resume scrolling alone must not unpause the player. Play video resumes the player without enabling stopped automation. Stop disables further automatic gestures.

Logs: `adb logcat -s ReelPilotFixture ReelPilotLatency`. This validates Android integration only; it does not demonstrate support in Instagram, Facebook or YouTube.
