package com.example

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.data.NotificationFeedService
import com.example.model.LauncherPreferences
import com.example.model.NetworkStatus
import com.example.ui.KiteWifiView
import com.example.ui.NotificationBellView
import com.example.ui.NotificationPanelBuilder
import com.example.ui.SettingsPanelBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `kite wifi updates connected ssid and offline label`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val view = KiteWifiView(context, 48, 22, 14f) {}
    view.updateStatus(NetworkStatus(isConnected = true, isWifi = true, ssid = "HomeFiber"), colorize = true)
    assertEquals("WI-FI, HomeFiber", view.contentDescription)
    view.updateStatus(NetworkStatus(isConnected = false), colorize = true)
    assertEquals(context.getString(R.string.label_offline), view.contentDescription)
  }

  @Test
  fun `wifi roll down panel renders live status and actions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val handle = com.example.ui.WifiPanelBuilder.build(
      context,
      networkStatus = NetworkStatus(isConnected = true, isWifi = true, ssid = "HomeFiber"),
      pairingInfo = null,
      accentColor = 0xFF2DD4BF.toInt(),
      topAnchorOffsetPx = 120,
      onDismiss = {},
      onRefresh = {},
      onOpenInternetPanel = {},
      onOpenWifiSettings = {}
    )
    assertNotNull(handle.panel)
    assertNotNull(handle.root.findViewWithTag<View>("wifi_panel_toggle"))
    handle.updateState(NetworkStatus(isConnected = false), null)
  }

  @Test
  fun `notification bell and roll down panel update safely`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val bell = NotificationBellView(context, 48) {}
    bell.setNotificationCount(2)
    assertTrue(bell.contentDescription.toString().contains("2"))
    bell.setNotificationCount(0)
    assertEquals(context.getString(R.string.cd_notifications), bell.contentDescription)

    val item = NotificationFeedService.NotifItem(
      key = "k1",
      packageName = "com.demo",
      appName = "Demo",
      title = "Hello",
      text = "Test alert",
      postedAtMs = System.currentTimeMillis(),
      isClearable = true
    )
    val handle = NotificationPanelBuilder.build(
      context,
      items = listOf(item),
      accessGranted = true,
      accentColor = 0xFF2DD4BF.toInt(),
      topAnchorOffsetPx = 120,
      onDismiss = {},
      onOpenItem = {},
      onDismissItem = {},
      onClearAll = {},
      onOpenAccessSettings = {}
    )
    assertNotNull(handle.panel)
    handle.updateItems(emptyList(), accessGranted = true)
    handle.updateItems(emptyList(), accessGranted = false)
  }

  @Test
  fun `quick settings has system settings and no duplicate wifi card`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val handle = SettingsPanelBuilder.build(
      context,
      prefs = LauncherPreferences(),
      networkStatus = NetworkStatus(isConnected = true, isWifi = true, ssid = "LivingRoom"),
      pairingInfo = null,
      sleepRemainingMins = 30,
      initialTab = SettingsPanelBuilder.TAB_LAUNCHER,
      initialSubMenu = SettingsPanelBuilder.SUBMENU_INPUTS,
      animateEnter = false,
      callbacks = SettingsPanelBuilder.Callbacks(
        onClose = {},
        onUpdatePrefs = {},
        onPreviewSkyIntensity = {},
        onPreviewScreensaver = {},
        onOpenDefaultHome = {},
        onOpenSystemSettings = {},
        onOpenAppLibrary = {},
        onResetDefaults = {},
        onOpenInternetPanel = {},
        onOpenWifiSettings = {},
        onRefreshNetwork = {},
        onGetTvInputs = { emptyList() },
        onOpenTvInput = { false },
        onOpenInputsPicker = {},
        onSetSleepTimer = {},
        onBoostRam = { "OK" }
      )
    )
    assertEquals(View.VISIBLE, handle.root.findViewWithTag<View>("qs_btn_system_settings").visibility)
    assertEquals(null, handle.root.findViewWithTag<View>("qs_card_wifi"))
    assertNotNull(handle.root.findViewWithTag<View>("qs_btn_display"))
    assertNotNull(handle.root.findViewWithTag<View>("qs_btn_sound"))
    assertEquals(SettingsPanelBuilder.TAB_LAUNCHER, handle.activeTab())
    assertTrue("First back should collapse inline sub-menu", handle.handleBack())
    assertFalse("Second back should let panel close", handle.handleBack())
  }

  @Test
  fun `wallpaper adjuster and customize panel work without system settings duplicate`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val wpHandle = SettingsPanelBuilder.build(
      context,
      prefs = LauncherPreferences(wallpaperMode = LauncherPreferences.WALLPAPER_SLIDES, wallpaperPaths = listOf("a.jpg", "b.jpg")),
      networkStatus = NetworkStatus(),
      pairingInfo = null,
      sleepRemainingMins = 0,
      initialTab = SettingsPanelBuilder.TAB_CUSTOMIZE,
      initialSubMenu = SettingsPanelBuilder.SUBMENU_WALLPAPER,
      animateEnter = false,
      callbacks = SettingsPanelBuilder.Callbacks(
        onClose = {},
        onUpdatePrefs = {},
        onPreviewSkyIntensity = {},
        onPreviewScreensaver = {},
        onOpenDefaultHome = {},
        onOpenSystemSettings = {},
        onOpenAppLibrary = {},
        onResetDefaults = {},
        onOpenInternetPanel = {},
        onOpenWifiSettings = {},
        onRefreshNetwork = {},
        onGetTvInputs = { emptyList() },
        onOpenTvInput = { false },
        onOpenInputsPicker = {},
        onSetSleepTimer = {},
        onBoostRam = { "OK" }
      )
    )
    assertEquals(SettingsPanelBuilder.TAB_CUSTOMIZE, wpHandle.activeTab())
    assertEquals(View.GONE, wpHandle.root.findViewWithTag<View>("qs_btn_system_settings").visibility)
    assertEquals(null, wpHandle.root.findViewWithTag<View>("qs_switch_wifi_color"))
    assertEquals(null, wpHandle.root.findViewWithTag<View>("qs_switch_compact_menu"))
    val glassSeek = wpHandle.root.findViewWithTag<android.widget.SeekBar>("qs_seek_glass_transparency")
    assertNotNull(glassSeek)
    assertEquals(49, glassSeek.max)
    assertTrue(wpHandle.handleBack())

    var lastZoom = 1.0f
    var lastOx = 0f
    val adj = com.example.ui.WallpaperAdjusterBuilder.build(
      context,
      initialZoom = 1.2f,
      initialOffsetX = 0f,
      initialOffsetY = 0f,
      initialDim = 0.2f,
      accentColor = 0xFF2DD4BF.toInt(),
      onLiveChange = { z, ox, _, _ -> lastZoom = z; lastOx = ox },
      onSave = { _, _, _, _ -> },
      onCancel = {}
    )
    assertTrue(adj.handleDpadPan(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
    assertTrue(lastOx > 0f)
    assertEquals(1.2f, lastZoom, 0.01f)
  }

  @Test
  fun `rolling clock show toggles and rainbow wallpaper studio work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val clock = com.example.ui.RollingClockView(context)
    clock.setTextSizeSp(72f)
    clock.setTime("6:15", "PM", showAmPm = true, animate = false)
    clock.setTime("6:16", "PM", showAmPm = true, animate = true)
    assertNotNull(clock)

    val wpHandle = SettingsPanelBuilder.build(
      context,
      prefs = LauncherPreferences(theme = com.example.model.LauncherTheme.RAINBOW),
      networkStatus = NetworkStatus(),
      pairingInfo = null,
      sleepRemainingMins = 0,
      initialTab = SettingsPanelBuilder.TAB_CUSTOMIZE,
      initialSubMenu = SettingsPanelBuilder.SUBMENU_WALLPAPER,
      animateEnter = false,
      callbacks = SettingsPanelBuilder.Callbacks(
        onClose = {},
        onUpdatePrefs = {},
        onPreviewSkyIntensity = {},
        onPreviewScreensaver = {},
        onOpenDefaultHome = {},
        onOpenSystemSettings = {},
        onOpenAppLibrary = {},
        onResetDefaults = {},
        onOpenInternetPanel = {},
        onOpenWifiSettings = {},
        onRefreshNetwork = {},
        onGetTvInputs = { emptyList() },
        onOpenTvInput = { false },
        onOpenInputsPicker = {},
        onSetSleepTimer = {},
        onBoostRam = { "OK" }
      )
    )
    assertNotNull(wpHandle.root.findViewWithTag<View>("qs_switch_ampm"))
    assertNotNull(wpHandle.root.findViewWithTag<View>("qs_switch_date"))
    assertNotNull(wpHandle.root.findViewWithTag<View>("qs_wp_theme_rainbow"))
    assertNotNull(wpHandle.root.findViewWithTag<View>("qs_theme_rainbow"))
    assertNotNull(wpHandle.root.findViewWithTag<View>("qs_wp_shuffle_mix"))
    assertTrue(com.example.model.LauncherTheme.RAINBOW.gradientColors.size >= 5)
    assertTrue(com.example.model.LauncherTheme.AURORA.gradientColors.size >= 5)
  }

  @Test
  fun `auto ram clear defaults to enabled and ram summary uses free over total MB`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val defaults = LauncherPreferences()
    assertTrue("Auto RAM Clear should default to ON", defaults.autoRamClear)
    val summary = SettingsPanelBuilder.ramSummary(context)
    assertTrue("RAM summary '$summary' should match '<free>/<total> MB'", summary.matches(Regex("\\d+/\\d+ MB")))
  }
}
