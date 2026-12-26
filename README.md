# TV Home (`shree.tvhome`)

Clean, lightweight, ad-free Apple TV-style Android TV home launcher built with **Kotlin & Jetpack Compose** and zero extra third-party runtime libraries.

## Lightweight Optimizations
- **Zero Extra Dependencies**: No `material-icons-extended`, no `coil-compose`, no `datastore-preferences`, no `okhttp`, no `room`, no `firebase`.
  - Only the 29 needed icons are compiled inside `TvIcons.kt`.
  - Wallpapers are compact WebP assets (~35 KB total across all themes + banner, down from 2 MB JPGs) decoded asynchronously via `BitmapFactory`.
  - Preferences use Android's native `SharedPreferences` (<4 KB even after years of daily use).
- **R8 Full Shrinkage**: Release builds enable `isMinifyEnabled = true`, `isShrinkResources = true`, and `android.enableR8.fullMode = true`.

## GitHub Actions Workflows & Incremental Versioning
Every build passes a strictly increasing `versionCode` and `versionName` via `-PappVersionCode` and `-PappVersionName` so updates install cleanly over previous builds (`adb install -r`) without losing user layout or settings.

| Workflow | Trigger | Version Format | `versionCode` |
|---|---|---|---|
| **Regular Build** (`android-build.yml`) | Push to `main`/`master` (docs ignored) or manual | `v0.0.<run_number>` | `<run_number>` |
| **Beta Release** (`android-beta.yml`) | Manual only (`workflow_dispatch`) | `<last_stable>.beta.<beta_run>` | `100000 + stable_patch*100 + beta_run` |
| **Stable Release** (`android-stable.yml`) | Manual only (`workflow_dispatch`) | `v1.0.<overall_build_no>` | `100000 + overall_build_no*100` |

### Release Secrets Setup
For signed **Release APK / AAB** builds, add these **Repository Secrets** (`Settings → Secrets and variables → Actions`):
- `KEYSTORE_BASE64`: base64 contents of your `.jks` upload keystore (key alias: `upload`)
- `STORE_PASSWORD`: keystore password
- `KEY_PASSWORD`: key password

## Installing Incrementally on Android TV
```bash
adb install -r TV-Home-v1.0.12.apk
```
Open **TV Home** → **Quick Settings** → **Set as Default Home**.
