// ============================================================================
// File: AppDiscoveryRepository.kt
// Why it exists: Connects the launcher to Android's PackageManager and system
//                intents so real installed apps appear on Home and launch properly.
// What it does: Queries LEANBACK_LAUNCHER and LAUNCHER activities (without using
//               the restricted QUERY_ALL_PACKAGES permission), listens for live
//               install/uninstall broadcasts, samples dominant ambient colors from
//               banners/icons, and opens apps, App Info, Wi-Fi, Inputs, and Settings.
// ============================================================================
package com.example.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import com.example.model.TvAppInfo
import com.example.ui.theme.AuroraTeal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

class AppDiscoveryRepository(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    // Emits a signal on startup and whenever an app is installed, updated, or removed
    fun observePackageChanges(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                // Notify collectors to reload the installed app list
                trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        // Android 13+ requires explicit exported/not-exported receiver registration flags
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        // Trigger initial load immediately after subscribing
        trySend(Unit)
        awaitClose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // Discovers all launchable TV and mobile apps on a background IO dispatcher
    suspend fun loadInstalledApps(): List<TvAppInfo> = withContext(Dispatchers.IO) {
        val selfPkg = context.packageName
        val discovered = linkedMapOf<String, TvAppInfo>()

        // Pass 1: Prioritize Leanback TV apps because they carry native 16:9 widescreen banners
        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val leanbackMatches = queryActivitiesCompat(leanbackIntent)
        for (info in leanbackMatches) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName
            // Skip this launcher itself and prevent duplicate entries per package
            if (pkg == selfPkg || discovered.containsKey(pkg)) continue

            val label = info.loadLabel(packageManager)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
            val bannerDrawable = activityInfo.loadBanner(packageManager)
                ?: activityInfo.applicationInfo.loadBanner(packageManager)
            val iconDrawable = info.loadIcon(packageManager)
            val bannerBmp = bannerDrawable?.toScaledBitmap(width = 320, height = 180)
            val iconBmp = iconDrawable?.toScaledBitmap(width = 160, height = 160)
            val isSystem = (activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

            discovered[pkg] = TvAppInfo(
                packageName = pkg,
                activityName = activityInfo.name,
                label = label,
                isLeanback = true,
                isSystemApp = isSystem,
                bannerBitmap = bannerBmp,
                iconBitmap = iconBmp,
                ambientColor = extractAmbientColor(bannerBmp ?: iconBmp),
            )
        }

        // Pass 2: Include standard mobile/sideloaded apps that only declare CATEGORY_LAUNCHER
        val mobileIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val mobileMatches = queryActivitiesCompat(mobileIntent)
        for (info in mobileMatches) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName
            if (pkg == selfPkg || discovered.containsKey(pkg)) continue

            val label = info.loadLabel(packageManager)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
            val iconDrawable = info.loadIcon(packageManager)
            val iconBmp = iconDrawable?.toScaledBitmap(width = 160, height = 160)
            val isSystem = (activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

            discovered[pkg] = TvAppInfo(
                packageName = pkg,
                activityName = activityInfo.name,
                label = label,
                isLeanback = false,
                isSystemApp = isSystem,
                bannerBitmap = null,
                iconBitmap = iconBmp,
                ambientColor = extractAmbientColor(iconBmp),
            )
        }

        // Sort native TV apps ahead of mobile apps, then alphabetically by display label
        discovered.values.sortedWith(
            compareByDescending<TvAppInfo> { it.isLeanback }
                .thenBy { it.label.lowercase() },
        )
    }

    // Launches the selected app using an explicit ComponentName, falling back to package launch intents
    fun launchApp(app: TvAppInfo): Boolean {
        return runCatching {
            val explicit = Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(app.packageName, app.activityName)
                addCategory(
                    if (app.isLeanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER,
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            if (explicit.resolveActivity(packageManager) != null) {
                context.startActivity(explicit)
                true
            } else {
                // Fallback handles apps whose entry activity changed after an update
                val fallback = packageManager.getLeanbackLaunchIntentForPackage(app.packageName)
                    ?: packageManager.getLaunchIntentForPackage(app.packageName)
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(fallback)
                    true
                } else {
                    false
                }
            }
        }.getOrDefault(false)
    }

    // Opens the Android system App Info page (force stop, clear cache, uninstall) for a package
    fun openAppInfo(packageName: String): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    // Opens Wi-Fi or wireless network settings with graceful fallback to main Settings
    fun openWifiSettings(): Boolean = startFirstResolvable(
        Intent(Settings.ACTION_WIFI_SETTINGS),
        Intent(Settings.ACTION_WIRELESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    // Opens main Android / TV system settings
    fun openSystemSettings(): Boolean = startFirstResolvable(
        Intent(Settings.ACTION_SETTINGS),
    )

    // Opens Default Home App picker so the user can set TV Home as the system launcher
    fun openHomeSettings(): Boolean = startFirstResolvable(
        Intent(Settings.ACTION_HOME_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    // Opens hardware TV HDMI/Input picker, falling back to Display settings on non-TV devices
    fun openTvInputs(): Boolean = startFirstResolvable(
        Intent("android.media.tv.action.VIEW_INPUTS"),
        Intent(Settings.ACTION_DISPLAY_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    // Tries candidate system intents in priority order until one resolves cleanly on the device
    private fun startFirstResolvable(vararg intents: Intent): Boolean {
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching {
                if (intent.resolveActivity(packageManager) != null) {
                    context.startActivity(intent)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (resolved) return true
        }
        return false
    }

    // Handles API 33+ ResolveInfoFlags overload while keeping backward compatibility down to API 24
    private fun queryActivitiesCompat(intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(0L),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }

    // Safely renders any Drawable (including AdaptiveIconDrawable/VectorDrawable) into a bounded Bitmap
    private fun Drawable.toScaledBitmap(width: Int, height: Int): Bitmap? {
        return runCatching {
            if (this is BitmapDrawable && bitmap != null && !bitmap.isRecycled) {
                return Bitmap.createScaledBitmap(bitmap, width, height, true)
            }
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            setBounds(0, 0, canvas.width, canvas.height)
            draw(canvas)
            bmp
        }.getOrNull()
    }

    // Samples the dominant vibrant color from an app banner or icon for the ambient shelf glow.
    // Ignores near-black, near-white, and desaturated pixels so monochrome banners do not turn grey.
    private fun extractAmbientColor(bitmap: Bitmap?): Color {
        if (bitmap == null || bitmap.isRecycled) return AuroraTeal
        // Downscale to 16x16 to sample quickly without slowing down initial launcher load
        val tiny = runCatching { Bitmap.createScaledBitmap(bitmap, 16, 16, true) }.getOrNull()
            ?: return AuroraTeal
        val hsl = FloatArray(3)
        var bestScore = -1f
        var bestColor: Int? = null
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var validCount = 0

        for (y in 0 until tiny.height) {
            for (x in 0 until tiny.width) {
                val pixel = tiny.getPixel(x, y)
                val alpha = (pixel ushr 24) and 0xFF
                // Skip transparent border pixels
                if (alpha < 180) continue

                ColorUtils.colorToHSL(pixel, hsl)
                val sat = hsl[1]
                val light = hsl[2]
                // Skip dark shadows and pure white highlights
                if (light < 0.14f || light > 0.90f) continue

                sumR += (pixel shr 16) and 0xFF
                sumG += (pixel shr 8) and 0xFF
                sumB += pixel and 0xFF
                validCount++

                // Score saturated mid-tone pixels highest for a clean atmospheric glow
                if (sat >= 0.25f) {
                    val lightnessWeight = 1f - kotlin.math.abs(light - 0.50f)
                    val score = sat * 2.2f + lightnessWeight
                    if (score > bestScore) {
                        bestScore = score
                        bestColor = pixel
                    }
                }
            }
        }
        if (tiny !== bitmap) {
            tiny.recycle()
        }

        // Fall back to average visible color, or AuroraTeal if the image is completely neutral
        val chosen = bestColor ?: if (validCount > 0) {
            android.graphics.Color.rgb(
                (sumR / validCount).toInt(),
                (sumG / validCount).toInt(),
                (sumB / validCount).toInt(),
            )
        } else {
            return AuroraTeal
        }

        ColorUtils.colorToHSL(chosen, hsl)
        if (hsl[1] < 0.18f) {
            return AuroraTeal
        }
        // Clamp saturation and lightness so the radial glow stays tasteful behind white UI text
        hsl[1] = hsl[1].coerceIn(0.45f, 0.85f)
        hsl[2] = hsl[2].coerceIn(0.38f, 0.56f)
        return Color(ColorUtils.HSLToColor(hsl))
    }
}
