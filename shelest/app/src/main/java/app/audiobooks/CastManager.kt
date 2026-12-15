package app.audiobooks

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit

data class CastDevice(
    val id: String,
    val name: String,
    val model: String,
    val controlUrl: String,
    val locationUrl: String,
    val host: String
)

data class AudioOutputRoute(
    val name: String,
    val typeLabel: String,
    val isExternal: Boolean
)

object CastManager {
    private val castHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private const val AV_TRANSPORT_NS = "urn:schemas-upnp-org:service:AVTransport:1"

    fun listConnectedAudioOutputs(ctx: Context): List<AudioOutputRoute> {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return emptyList()
        val devices = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return emptyList()
        val out = LinkedHashMap<String, AudioOutputRoute>()

        for (d in devices) {
            val (label, ext) = when (d.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth" to true
                AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE" to true
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Проводные наушники" to true
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-аудио" to true
                AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI / ТВ" to true
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Динамик телефона" to false
                else -> continue
            }
            val rawName = d.productName?.toString()?.trim().orEmpty()
            val display = if (rawName.isNotBlank() && !rawName.equals(Build.MODEL, ignoreCase = true)) {
                rawName
            } else {
                label
            }
            val key = "$label:$display"
            if (key !in out) {
                out[key] = AudioOutputRoute(name = display, typeLabel = label, isExternal = ext)
            }
        }
        return out.values.sortedByDescending { it.isExternal }
    }

    /**
     * Opens Android's native Media Output Switcher (Chromecast / Cast / Bluetooth / Wi-Fi speakers) on Android 11+,
     * falling back cleanly to system Cast Settings or Bluetooth Settings.
     */
    fun openSystemOutputSwitcher(ctx: Context): Boolean {
        val intents = listOf(
            Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").apply {
                setPackage("com.android.systemui")
                putExtra("package_name", ctx.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        for (it in intents) {
            val ok = runCatching {
                ctx.startActivity(it)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    fun openCastSettings(ctx: Context) {
        val ok = runCatching {
            ctx.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (!ok) {
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun shareStreamToExternalCastApp(ctx: Context, streamUrl: String, title: String): Boolean {
        if (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://")) return false
        return runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(streamUrl), "audio/*")
                putExtra("title", title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, "Передать аудио на Cast / DLNA плеер").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    /**
     * Discovers UPnP / DLNA MediaRenderer devices (Smart TVs, Android TV, Kodi, DLNA speakers) on the local Wi-Fi.
     */
    suspend fun discoverDlnaDevices(ctx: Context, timeoutMs: Long = 2600L): List<CastDevice> =
        withContext(Dispatchers.IO) {
            val locations = LinkedHashSet<String>()
            var lock: WifiManager.MulticastLock? = null
            var socket: DatagramSocket? = null

            try {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                lock = runCatching {
                    wm?.createMulticastLock("shelest_ssdp")?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }.getOrNull()

                socket = DatagramSocket().apply {
                    soTimeout = 600
                    reuseAddress = true
                }
                val group = InetAddress.getByName("239.255.255.250")
                val targets = listOf(
                    "urn:schemas-upnp-org:device:MediaRenderer:1",
                    "urn:schemas-upnp-org:service:AVTransport:1"
                )
                for (st in targets) {
                    val req = buildString {
                        append("M-SEARCH * HTTP/1.1\r\n")
                        append("HOST: 239.255.255.250:1900\r\n")
                        append("MAN: \"ssdp:discover\"\r\n")
                        append("MX: 2\r\n")
                        append("ST: $st\r\n\r\n")
                    }
                    val bytes = req.toByteArray(Charsets.UTF_8)
                    socket.send(DatagramPacket(bytes, bytes.size, group, 1900))
                }

                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(pkt)
                        val resp = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val loc = Regex("""(?im)^LOCATION\s*:\s*(\S+)""").find(resp)?.groupValues?.get(1)?.trim()
                        if (!loc.isNullOrBlank() && loc.startsWith("http")) {
                            locations.add(loc)
                        }
                    } catch (_: SocketTimeoutException) {
                        // continue until overall deadline
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { socket?.close() }
                runCatching { if (lock?.isHeld == true) lock.release() }
            }

            val found = ArrayList<CastDevice>()
            for (loc in locations.take(12)) {
                parseDlnaDescription(loc)?.let { found.add(it) }
            }
            found.distinctBy { it.controlUrl }
        }

    private fun parseDlnaDescription(locationUrl: String): CastDevice? {
        return try {
            val xml = castHttp.newCall(Request.Builder().url(locationUrl).build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null
            } ?: return null

            val doc = Jsoup.parse(xml, locationUrl, Parser.xmlParser())
            val friendlyName = doc.selectFirst("friendlyName")?.text()?.trim().orEmpty()
            val modelName = doc.selectFirst("modelName")?.text()?.trim().orEmpty()

            var controlPath = ""
            for (srv in doc.select("service")) {
                val sType = srv.selectFirst("serviceType")?.text()?.trim().orEmpty()
                if (sType.contains("AVTransport", ignoreCase = true)) {
                    controlPath = srv.selectFirst("controlURL")?.text()?.trim().orEmpty()
                    if (controlPath.isNotBlank()) break
                }
            }
            if (controlPath.isBlank()) return null

            val resolvedControl = runCatching { URI(locationUrl).resolve(controlPath).toString() }.getOrNull()
                ?: return null
            val devHost = runCatching { URI(locationUrl).host }.getOrNull().orEmpty()

            CastDevice(
                id = resolvedControl,
                name = friendlyName.ifBlank { modelName.ifBlank { devHost.ifBlank { "Устройство DLNA" } } },
                model = modelName.ifBlank { "DLNA / Smart TV" },
                controlUrl = resolvedControl,
                locationUrl = locationUrl,
                host = devHost
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun soapPost(controlUrl: String, action: String, innerBody: String): Boolean {
        val envelope = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:$action xmlns:u="$AV_TRANSPORT_NS">
      $innerBody
    </u:$action>
  </s:Body>
</s:Envelope>"""

        val req = Request.Builder()
            .url(controlUrl)
            .header("SOAPACTION", "\"$AV_TRANSPORT_NS#$action\"")
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .post(envelope.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()

        return castHttp.newCall(req).execute().use { it.isSuccessful }
    }

    suspend fun castStream(
        device: CastDevice,
        streamUrl: String,
        title: String,
        author: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://")) {
                throw IllegalArgumentException("Локальные файлы нельзя передать напрямую по DLNA — используйте «Системный вывод / Cast»")
            }
            val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>${xmlEscape(title.ifBlank { "Шелест" })}</dc:title><dc:creator>${xmlEscape(author)}</dc:creator><upnp:class>object.item.audioItem.audioBook</upnp:class><res protocolInfo="http-get:*:audio/mpeg:*">${xmlEscape(streamUrl)}</res></item></DIDL-Lite>"""

            runCatching { soapPost(device.controlUrl, "Stop", "<InstanceID>0</InstanceID>") }
            val setOk = soapPost(
                device.controlUrl,
                "SetAVTransportURI",
                "<InstanceID>0</InstanceID><CurrentURI>${xmlEscape(streamUrl)}</CurrentURI><CurrentURIMetaData>${xmlEscape(didl)}</CurrentURIMetaData>"
            )
            if (!setOk) throw IllegalStateException("Устройство ${device.name} отклонило ссылку потока")

            val playOk = soapPost(
                device.controlUrl,
                "Play",
                "<InstanceID>0</InstanceID><Speed>1</Speed>"
            )
            if (!playOk) throw IllegalStateException("Не удалось запустить воспроизведение на ${device.name}")
        }
    }

    suspend fun sendTransportAction(device: CastDevice, action: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = if (action == "Play") "<InstanceID>0</InstanceID><Speed>1</Speed>" else "<InstanceID>0</InstanceID>"
            soapPost(device.controlUrl, action, body)
        }.getOrDefault(false)
    }

    suspend fun seekDlna(device: CastDevice, positionMs: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
            val target = "%02d:%02d:%02d".format(totalSec / 3600, (totalSec % 3600) / 60, totalSec % 60)
            soapPost(
                device.controlUrl,
                "Seek",
                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$target</Target>"
            )
        }.getOrDefault(false)
    }
}
