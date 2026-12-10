# NeoLumen

Android app for cheap USB 5V Bluetooth LED strip controllers (ELK-BLEDOM / ELK-BLEDOB type, the ones that use the "duoCo Strip" app). Dark "Violet Night" design.

## Features
- **Color**: wheel or Hue / Saturation / Lightness sliders with hex input, brightness, favorites, Now Playing card with live speed
- **Studio**: custom effects (Fade / Jump / Strobe / Breathe / Flicker) with per-color lengths, plus 60+ built-ins (general, games and anime packs), filters by category / series and sorting by date or name
- **Presets**: the controller's 22 built-in animations, with speed and strip sync
- **Multiple strips**: linked (in sync) or separate, rename, RGBIC-style flow offset between linked strips
- **Calibration** per strip (shareable between strips): wiring, white balance, curve, per-color matching, dim levels, even brightness, tap-along fade timing with 24 points, section fine-tune and section time; copy / paste as text
- **Auto**: 24h schedule with fades between slots and per-slot brightness and speed, presence auto-off by signal strength, background mode, screen-off battery saver
- **Bluetooth-off color**: an optional accessibility helper catches the Bluetooth tile tap and sets the color before Android shuts Bluetooth down; also a "Lights & BT off" Quick Settings tile and app shortcut
- Debug log you can copy, no internet permission

## Notes
- The controller only accepts one Bluetooth connection, so close the duoCo Strip app first.
- Custom effects are streamed from the phone; built-in presets run on the controller itself.

## Build
`./gradlew assembleRelease`. The APK ends up in `app/build/outputs/apk/release/`.
Pushing to `main` also builds it with GitHub Actions and attaches the APK to a Release.

Inter font: SIL Open Font License (app/src/main/assets/licenses/Inter-OFL.txt).
