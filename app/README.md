# TV Home (`shree.tvhome`)

Ultra-lightweight Android TV home launcher written in **100% pure Kotlin + Android Framework Views + XML Vector Drawables** — zero Jetpack Compose, zero Material, zero AndroidX runtime libraries, and zero inbuilt raster wallpapers.

## Highlights
- **Tiny footprint & fast builds**: Pure Kotlin + Android SDK only, R8 full-mode shrinking + resource shrinking enabled.
- **100% XML Vector Art**: Layered vector wallpapers (`wp_aurora.xml`, `wp_ambient.xml`, `wp_dusk.xml`), Leanback TV banner (`tv_banner.xml`), and 30 crisp vector icons.
- **Quick Settings Panel**: Instant toggle tiles (Glass Dock, App Glow, Gear Menu, 24h Clock, VPN Pill, Screensaver preview), Theme swatches, Focus Highlight styles, Dock/Grid steppers, Sky Intensity slider, Default Home, System Settings, and Reset.
- **Companion Mobile Remote Testing (`TvRemoteBridge.kt`)**:
  - Wired into `MainActivity.onCreate()` via `TvRemoteBridge.attach(this)` and `onDestroy()` via `TvRemoteBridge.detach(this)`.
  - Displays live **IP | Port | PIN** on the top bar badge and inside the **Quick Settings Panel → Mobile Remote Pairing** card.
  - To use the exact bridge copied from your Wi-Fi TV Remote app, simply replace `app/src/main/java/com/example/TvRemoteBridge.kt` with the copied code (the `attach` / `detach` API matches directly).

## GitHub Actions CI/CD Workflows
- **Regular build** (`.github/workflows/android-build.yml`): `v0.0.<run_number>` on every push to `main`/`master` (docs ignored, duplicate runs auto-cancelled).
- **Beta release** (`.github/workflows/android-beta.yml`): `<last_stable>.beta.<beta_run>` (manual `workflow_dispatch`).
- **Stable release** (`.github/workflows/android-stable.yml`): `v1.0.<overall_build_no>` (manual `workflow_dispatch`).
