package de.chatty.app

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Lädt das kleine Offline-Sprachmodell (Vosk, ca. 40 MB) einmalig herunter.
 * Es erkennt das Aktivierungswort komplett auf dem Gerät, ohne Internet.
 */
object WakeModel {
    const val URL_MODEL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"

    fun dir(ctx: Context) = File(ctx.filesDir, "wake-model")

    fun isReady(ctx: Context): Boolean {
        val d = dir(ctx)
        return File(d, "am").isDirectory && File(d, "conf").isDirectory
    }

    @Volatile
    var downloading = false
        private set

    /** Blockierend, im Hintergrund-Thread aufrufen. progress: 0..100 */
    fun download(ctx: Context, progress: (Int) -> Unit) {
        if (downloading) return
        downloading = true
        val tmpZip = File(ctx.cacheDir, "wake-model.zip")
        val tmpDir = File(ctx.filesDir, "wake-model-tmp")
        try {
            var c = URL(URL_MODEL).openConnection() as HttpURLConnection
            c.connectTimeout = 20000
            c.readTimeout = 60000
            c.instanceFollowRedirects = true
            // Weiterleitung http->https manuell folgen
            var redirects = 0
            while (c.responseCode in 301..308 && redirects < 5) {
                val loc = c.getHeaderField("Location") ?: break
                c.disconnect()
                c = URL(loc).openConnection() as HttpURLConnection
                redirects++
            }
            if (c.responseCode >= 400) throw Exception("Download fehlgeschlagen (${c.responseCode})")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: 41_000_000L
            c.inputStream.use { input ->
                FileOutputStream(tmpZip).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = (done * 90 / total).toInt().coerceAtMost(90)
                        if (pct != lastPct) {
                            lastPct = pct; progress(pct)
                        }
                    }
                }
            }
            c.disconnect()

            tmpDir.deleteRecursively()
            tmpDir.mkdirs()
            ZipInputStream(tmpZip.inputStream().buffered()).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    // Oberster Ordner im ZIP wird entfernt
                    val name = e.name.substringAfter('/', "")
                    if (name.isEmpty()) continue
                    val f = File(tmpDir, name)
                    if (!f.canonicalPath.startsWith(tmpDir.canonicalPath)) continue
                    if (e.isDirectory) f.mkdirs() else {
                        f.parentFile?.mkdirs()
                        FileOutputStream(f).use { zis.copyTo(it) }
                    }
                }
            }
            progress(98)
            val target = dir(ctx)
            target.deleteRecursively()
            if (!tmpDir.renameTo(target)) throw Exception("Entpacken fehlgeschlagen")
            progress(100)
        } finally {
            tmpZip.delete()
            tmpDir.deleteRecursively()
            downloading = false
        }
    }
}
