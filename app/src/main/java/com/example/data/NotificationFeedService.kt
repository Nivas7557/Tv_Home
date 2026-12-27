/*
 * ============================================================================
 * File: NotificationFeedService.kt
 * Why it exists: Event-driven OS NotificationListenerService feeding the TV
 *                Home bell dot indicator and roll-down notifications panel.
 * What it does: Zero polling, zero bitmap retention, capped at 20 lightweight
 *               items, batches UI updates on main thread cleanly with weak refs.
 * ============================================================================
 */
package com.example.data

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.lang.ref.WeakReference

class NotificationFeedService : NotificationListenerService() {

    data class NotifItem(
        val key: String,
        val packageName: String,
        val appName: String,
        val title: String,
        val text: String,
        val postedAtMs: Long,
        val isClearable: Boolean
    )

    companion object {
        private const val MAX_ITEMS = 20
        private val mainHandler = Handler(Looper.getMainLooper())
        private var serviceRef: WeakReference<NotificationFeedService>? = null
        private var listenerRef: WeakReference<(List<NotifItem>) -> Unit>? = null
        private var cachedItems: List<NotifItem> = emptyList()
        private var pendingEmit = false
        private val appLabelCache = HashMap<String, String>(16)

        fun isAccessGranted(context: Context): Boolean {
            return try {
                val flat = Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ) ?: return false
                val target = ComponentName(context, NotificationFeedService::class.java).flattenToString()
                val shortTarget = "${context.packageName}/${NotificationFeedService::class.java.name}"
                flat.contains(target) || flat.contains(shortTarget)
            } catch (_: Throwable) {
                false
            }
        }

        fun openAccessSettings(context: Context) {
            try {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Throwable) {
                try {
                    val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                } catch (_: Throwable) {
                }
            }
        }

        fun setListener(listener: ((List<NotifItem>) -> Unit)?) {
            listenerRef = listener?.let { WeakReference(it) }
            if (listener != null) {
                listener(cachedItems)
            }
        }

        fun currentItems(): List<NotifItem> = cachedItems

        fun dismiss(key: String) {
            try {
                serviceRef?.get()?.cancelNotification(key)
            } catch (_: Throwable) {
            }
        }

        fun clearAll() {
            try {
                serviceRef?.get()?.cancelAllNotifications()
            } catch (_: Throwable) {
            }
        }

        fun open(context: Context, key: String): Boolean {
            val svc = serviceRef?.get()
            if (svc != null) {
                try {
                    val sbn = svc.activeNotifications?.firstOrNull { it.key == key }
                    val pi: PendingIntent? = sbn?.notification?.contentIntent
                    if (pi != null) {
                        pi.send()
                        return true
                    }
                } catch (_: Throwable) {
                }
            }
            val pkg = cachedItems.firstOrNull { it.key == key }?.packageName ?: return false
            return try {
                val launch = context.packageManager.getLeanbackLaunchIntentForPackage(pkg)
                    ?: context.packageManager.getLaunchIntentForPackage(pkg)
                    ?: return false
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                true
            } catch (_: Throwable) {
                false
            }
        }

        private fun resolveAppLabel(ctx: Context, pkg: String): String {
            appLabelCache[pkg]?.let { return it }
            val resolved = try {
                val info = ctx.packageManager.getApplicationInfo(pkg, 0)
                ctx.packageManager.getApplicationLabel(info)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
            } catch (_: Throwable) {
                pkg
            }
            if (appLabelCache.size > 40) appLabelCache.clear()
            appLabelCache[pkg] = resolved
            return resolved
        }

        private fun scheduleSnapshotRefresh() {
            if (pendingEmit) return
            pendingEmit = true
            mainHandler.post {
                pendingEmit = false
                val svc = serviceRef?.get()
                if (svc == null) {
                    if (cachedItems.isNotEmpty()) {
                        cachedItems = emptyList()
                        listenerRef?.get()?.invoke(cachedItems)
                    }
                    return@post
                }
                val list = try {
                    val raw = svc.activeNotifications ?: emptyArray()
                    val filtered = ArrayList<NotifItem>(minOf(raw.size, MAX_ITEMS))
                    for (sbn in raw.sortedByDescending { it.postTime }) {
                        if (filtered.size >= MAX_ITEMS) break
                        if (shouldSkip(sbn)) continue
                        val extras = sbn.notification.extras
                        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                        val text = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                            ?: extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
                        if (title.isEmpty() && text.isEmpty()) continue
                        val appName = resolveAppLabel(svc, sbn.packageName)
                        filtered.add(
                            NotifItem(
                                key = sbn.key,
                                packageName = sbn.packageName,
                                appName = appName,
                                title = if (title.isNotEmpty()) title else appName,
                                text = text,
                                postedAtMs = sbn.postTime,
                                isClearable = sbn.isClearable
                            )
                        )
                    }
                    filtered
                } catch (_: Throwable) {
                    emptyList()
                }
                if (list != cachedItems) {
                    cachedItems = list
                    listenerRef?.get()?.invoke(list)
                }
            }
        }

        private fun shouldSkip(sbn: StatusBarNotification): Boolean {
            val n = sbn.notification
            if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return true
            if ((n.flags and Notification.FLAG_ONGOING_EVENT) != 0 && !sbn.isClearable) return true
            return false
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        serviceRef = WeakReference(this)
        scheduleSnapshotRefresh()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        serviceRef = null
        cachedItems = emptyList()
        mainHandler.post { listenerRef?.get()?.invoke(emptyList()) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        scheduleSnapshotRefresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        scheduleSnapshotRefresh()
    }

    override fun onDestroy() {
        if (serviceRef?.get() === this) serviceRef = null
        super.onDestroy()
    }
}
