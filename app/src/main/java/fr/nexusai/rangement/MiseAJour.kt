package fr.nexusai.rangement

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Mises à jour : l'appli lit la dernière version publiée sur GitHub (Releases),
 * la compare à la sienne, télécharge l'APK et lance l'installation (un appui sur « Mettre à jour »).
 */
object MiseAJour {
    class Version(val code: Int, val nom: String, val notes: String, val obligatoire: Boolean, val urlApk: String, val taille: Long)

    @Volatile var disponible: Version? = null

    private fun lireJson(url: String): JSONObject? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "NexusAI-Rangement")
        c.connectTimeout = 15000; c.readTimeout = 15000
        if (c.responseCode == 200) JSONObject(c.inputStream.bufferedReader().readText()) else null
    } catch (e: Exception) { null }

    /** Numéro de version à partir du tag « v3.0.57 » → 1057. */
    fun codeDepuisTag(tag: String): Int {
        val n = tag.trim().removePrefix("v").split(".").lastOrNull()?.toIntOrNull() ?: return 0
        return 1000 + n
    }

    /** Interroge GitHub. Renvoie la version si elle est plus récente que celle installée. */
    fun verifier(ctx: Context): Version? {
        val o = lireJson("https://api.github.com/repos/${BuildConfig.DEPOT_MAJ}/releases/latest")
            ?: lireJson("https://api.github.com/repos/${BuildConfig.DEPOT_SECOURS}/releases/latest")
            ?: return null
        Prefs.derniereVerifMaj = System.currentTimeMillis()
        val tag = o.optString("tag_name")
        val code = codeDepuisTag(tag)
        val assets = o.optJSONArray("assets")
        var url = ""; var taille = 0L
        if (assets != null) for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name") == BuildConfig.APK_NOM) { url = a.optString("browser_download_url"); taille = a.optLong("size"); break }
        }
        val notes = o.optString("body").replace("[obligatoire]", "", ignoreCase = true).trim()
        val v = Version(code, tag.removePrefix("v"), notes, o.optString("body").contains("[obligatoire]", ignoreCase = true), url, taille)
        disponible = if (code > BuildConfig.VERSION_CODE && url.isNotEmpty()) v else null
        return disponible
    }

    fun fichier(ctx: Context) = File(ctx.cacheDir, "NexusAI-Rangement-maj.apk")

    /** Télécharge l'APK (bloquant). [progres] reçoit 0..100. */
    fun telecharger(ctx: Context, v: Version, progres: (Int) -> Unit): File? {
        val f = fichier(ctx)
        return try {
            var url = URL(v.urlApk)
            var c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "NexusAI-Rangement")
            var essais = 0
            while (c.responseCode in 301..308 && essais < 5) {
                url = URL(c.getHeaderField("Location")); c = url.openConnection() as HttpURLConnection; essais++
            }
            val total = c.contentLengthLong.takeIf { it > 0 } ?: v.taille
            c.inputStream.use { inp ->
                f.outputStream().use { out ->
                    val buf = ByteArray(65536); var lu = 0L
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); lu += n
                        if (total > 0) progres((lu * 100 / total).toInt())
                    }
                }
            }
            f
        } catch (e: Exception) { null }
    }

    /** Ouvre l'installeur d'Android (ou l'autorisation « sources inconnues » si besoin). */
    fun installer(ctx: Context, f: File) {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fichiers", f)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
