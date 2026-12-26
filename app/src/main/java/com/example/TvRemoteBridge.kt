/*
 * ============================================================================
 * File: TvRemoteBridge.kt
 * Why it exists: Connects TV Home to your companion Wi-Fi TV Remote mobile app
 *                for real-time local testing without ADB cables or Bluetooth.
 * What it does: Exposes the exact attach(activity) / detach(activity) API,
 *               discovers the device's local LAN IPv4 address, generates a
 *               6-digit pairing PIN, runs a lightweight TCP ServerSocket on a
 *               background daemon thread, and injects incoming D-pad/OK/Back
 *               commands directly into the active Activity.
 *               NOTE: You can overwrite this entire file directly anytime with
 *               the code copied from your Wi-Fi TV Remote app ("Copy Code").
 * ============================================================================
 */
package com.example

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.Collections

object TvRemoteBridge {

    // Pairing metadata displayed on the TV Home top bar badge and Quick Settings panel.
    data class PairingInfo(
        val ip: String,
        val wifiPort: Int,
        val pairCode: String,
        val isListening: Boolean = true
    )

    // Default LAN port tried first; falls back automatically to an open port if busy.
    private const val DEFAULT_WIFI_PORT = 8787

    // Main-thread handler used to deliver pairing updates and dispatch KeyEvents safely.
    private val mainHandler = Handler(Looper.getMainLooper())

    // WeakReference prevents retaining destroyed Activities inside the singleton object.
    private var activityRef: WeakReference<Activity>? = null
    private var infoListener: ((PairingInfo) -> Unit)? = null

    // Background TCP socket server state.
    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    private var serverThread: Thread? = null

    // Current session pairing info kept stable until detach() or port change.
    @Volatile
    var currentInfo: PairingInfo? = null
        private set

    // Starts the local Wi-Fi remote bridge and delivers IP, Port, and 6-digit PIN via callback.
    fun attach(activity: Activity, onInfo: (PairingInfo) -> Unit) {
        activityRef = WeakReference(activity)
        infoListener = onInfo

        val existing = currentInfo
        if (running && existing != null) {
            mainHandler.post { onInfo(existing) }
            return
        }

        val pin = generatePairCode()
        val initialIp = findLocalIpv4Address() ?: "0.0.0.0"
        val initial = PairingInfo(ip = initialIp, wifiPort = DEFAULT_WIFI_PORT, pairCode = pin, isListening = false)
        currentInfo = initial
        mainHandler.post { onInfo(initial) }

        running = true
        serverThread = Thread({ runServerLoop(pin) }, "TvRemoteBridgeServer").apply {
            isDaemon = true
            start()
        }
    }

    // Stops the local TCP server and clears references so the Activity can be garbage collected.
    fun detach(activity: Activity) {
        if (activityRef?.get() === activity) {
            activityRef = null
            infoListener = null
        }
        running = false
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
        serverThread = null
    }

    // Re-scans the LAN IPv4 address (for example after Wi-Fi reconnects) and updates the UI.
    fun refreshNetworkInfo() {
        val prev = currentInfo ?: return
        val ip = findLocalIpv4Address() ?: "0.0.0.0"
        val updated = prev.copy(ip = ip)
        currentInfo = updated
        mainHandler.post { infoListener?.invoke(updated) }
    }

    // Background loop binding a ServerSocket and reading line-based remote commands.
    private fun runServerLoop(pairCode: String) {
        val socket = openServerSocket() ?: run {
            val failed = PairingInfo(
                ip = findLocalIpv4Address() ?: "0.0.0.0",
                wifiPort = DEFAULT_WIFI_PORT,
                pairCode = pairCode,
                isListening = false
            )
            currentInfo = failed
            mainHandler.post { infoListener?.invoke(failed) }
            return
        }

        serverSocket = socket
        val boundPort = socket.localPort
        val info = PairingInfo(
            ip = findLocalIpv4Address() ?: "0.0.0.0",
            wifiPort = boundPort,
            pairCode = pairCode,
            isListening = true
        )
        currentInfo = info
        mainHandler.post { infoListener?.invoke(info) }

        while (running) {
            try {
                val client = socket.accept()
                client.soTimeout = 15_000
                handleClient(client, pairCode)
            } catch (_: Throwable) {
                if (!running) break
            }
        }
    }

    // Reads commands from a connected companion remote client and replies with simple status lines.
    private fun handleClient(client: java.net.Socket, expectedPin: String) {
        Thread({
            try {
                client.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                    val writer = PrintWriter(s.getOutputStream(), true)
                    var paired = false

                    while (running) {
                        val line = reader.readLine()?.trim() ?: break
                        if (line.isEmpty()) continue

                        // Accept pairing handshake: "PIN:123456" or plain "123456".
                        if (line.startsWith("PIN:", ignoreCase = true) || (!paired && line == expectedPin)) {
                            val code = line.removePrefix("PIN:").removePrefix("pin:").trim()
                            if (code == expectedPin) {
                                paired = true
                                writer.println("OK:PAIRED")
                            } else {
                                writer.println("ERR:BAD_PIN")
                            }
                            continue
                        }

                        if (!paired) {
                            writer.println("ERR:PIN_REQUIRED")
                            continue
                        }

                        // Map incoming remote button command to an Android KeyEvent.
                        val cmd = line.removePrefix("KEY:").removePrefix("key:").trim().uppercase()
                        val keyCode = mapCommandToKeyCode(cmd)
                        if (keyCode != null) {
                            dispatchKey(keyCode)
                            writer.println("OK:$cmd")
                        } else if (cmd == "PING") {
                            writer.println("PONG")
                        } else {
                            writer.println("ERR:UNKNOWN_CMD")
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }, "TvRemoteBridgeClient").apply {
            isDaemon = true
            start()
        }
    }

    // Converts common TV remote command tokens into standard Android KeyEvent constants.
    private fun mapCommandToKeyCode(cmd: String): Int? = when (cmd) {
        "UP", "DPAD_UP" -> KeyEvent.KEYCODE_DPAD_UP
        "DOWN", "DPAD_DOWN" -> KeyEvent.KEYCODE_DPAD_DOWN
        "LEFT", "DPAD_LEFT" -> KeyEvent.KEYCODE_DPAD_LEFT
        "RIGHT", "DPAD_RIGHT" -> KeyEvent.KEYCODE_DPAD_RIGHT
        "OK", "ENTER", "SELECT", "DPAD_CENTER" -> KeyEvent.KEYCODE_DPAD_CENTER
        "BACK" -> KeyEvent.KEYCODE_BACK
        "HOME" -> KeyEvent.KEYCODE_HOME
        "MENU", "SETTINGS" -> KeyEvent.KEYCODE_MENU
        else -> null
    }

    // Injects ACTION_DOWN and ACTION_UP KeyEvents directly into the attached Activity UI thread.
    private fun dispatchKey(keyCode: Int) {
        mainHandler.post {
            val activity = activityRef?.get() ?: return@post
            val now = SystemClock.uptimeMillis()
            activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            activity.dispatchKeyEvent(KeyEvent(now, now + 40L, KeyEvent.ACTION_UP, keyCode, 0))
        }
    }

    // Attempts to bind DEFAULT_WIFI_PORT first, falling back to an OS-assigned port if occupied.
    private fun openServerSocket(): ServerSocket? {
        return try {
            ServerSocket(DEFAULT_WIFI_PORT).apply { reuseAddress = true }
        } catch (_: Throwable) {
            try {
                ServerSocket(0).apply { reuseAddress = true }
            } catch (_: Throwable) {
                null
            }
        }
    }

    // Generates a cryptographically random 6-digit pairing PIN shown on the TV screen.
    private fun generatePairCode(): String {
        val number = SecureRandom().nextInt(900_000) + 100_000
        return number.toString()
    }

    // Finds the most likely LAN IPv4 address (preferring Wi-Fi wlan* or Ethernet eth*).
    private fun findLocalIpv4Address(): String? {
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            var fallback: String? = null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = Collections.list(intf.inetAddresses)
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        val name = intf.name.lowercase()
                        if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap")) {
                            return host
                        }
                        if (fallback == null) fallback = host
                    }
                }
            }
            fallback
        } catch (_: Throwable) {
            null
        }
    }
}
