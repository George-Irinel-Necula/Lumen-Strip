# Lumen Strip

Android app for cheap USB 5V Bluetooth LED strip controllers (ELK-BLEDOM type, the ones that use the "duoCo Strip" app).

## Features
- Color wheel or Hue / Saturation / Lightness sliders (with hex input), brightness, quick colors and favorites
- 22 built-in controller presets (jump, crossfade, pulse, strobe) with speed control
- **Studio**: build your own effects from up to 12 colors with Fade / Jump / Strobe / Breathe / Flicker transitions and custom speed, with live preview on the strip
- Auto-reconnects to the last strip
- Color-order and protocol settings for controllers that are wired differently

## Notes
- The controller only accepts one Bluetooth connection, so close the duoCo Strip app first.
- Custom effects are streamed from the phone, so keep the app open while they run. Built-in presets run on the controller itself.

## Build
`./gradlew assembleRelease`. The APK ends up in `app/build/outputs/apk/release/`.
Pushing to `main` also builds it with GitHub Actions and attaches the APK to a Release.
