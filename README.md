# TV Home (`shree.tvhome`)

Clean, ad-free Apple TV-style Android TV home launcher built with **Kotlin & Jetpack Compose**, inspired by [CleanYourTV](https://github.com/gathin23/cleanyourtv).

## Features
- **R8 Full Shrinkage**: Release builds enable `isMinifyEnabled`, `isShrinkResources`, and `android.enableR8.fullMode=true` with unused dependencies stripped for minimal APK size.
- **Real App Discovery**: Automatically lists installed `LEANBACK_LAUNCHER` (TV banners) and `LAUNCHER` apps without requiring `QUERY_ALL_PACKAGES`.
- **Quick Settings Panel**: Instant 2-column Quick Toggle tiles for Glass Dock, App Glow, Compact Gear Menu, 24h Clock, VPN Pill, and Clock Screensaver preview.
- **Themes**: `Aurora`, `Ambient Glass`, `Dock Glass`, `Retro Dusk`, and `Onyx OLED` with custom wallpapers and clock-synced sky gradients.
- **App Management**: Long-press (or Menu key) any tile to Move/Reorder (D-pad or touch controls), Pin/Unpin to Dock, Hide from Home, or open App Info.
- **App Library**: Search all apps and restore hidden apps anytime.
- **Multilingual**: English and Telugu (`values-te/strings.xml`).
- **OLED Clock Screensaver**: Gently drifting thin clock over pure black to reduce burn-in risk.

## Building on GitHub Actions
1. Push this repository to GitHub.
2. Open the **Actions** tab and run **Build TV Home Debug APK** (also runs automatically on every push/PR to `main`).
3. Download `TV-Home-shree-tvhome-debug-apk` from the workflow run's **Artifacts** section.
4. For signed **Release APK / AAB** builds, add these **Repository Secrets** (`Settings → Secrets and variables → Actions`):
   - `KEYSTORE_BASE64`: base64 contents of your `.jks` upload keystore (key alias: `upload`)
   - `STORE_PASSWORD`: keystore password
   - `KEY_PASSWORD`: key password
   Then run **Build TV Home Release** or push a tag like `v1.0.0`.

## Installing on Android TV
1. Transfer and install the APK via ADB (`adb install -r app-debug.apk`) or a file manager.
2. Open **TV Home 🏠** → **Quick Settings** → **Set as Default Home**.
