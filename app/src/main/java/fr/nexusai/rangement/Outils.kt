package fr.nexusai.rangement

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Les outils de l'onglet Plus. */
object Outils {
    private val racine: File get() = Environment.getExternalStorageDirectory()

    // ------------------------------------------------------------------ captures d'écran

    private val APPS_CAPTURE = linkedMapOf(
        "whatsapp" to "WhatsApp", "instagram" to "Instagram", "facebook" to "Facebook", "snapchat" to "Snapchat",
        "tiktok" to "TikTok", "musically" to "TikTok", "chrome" to "Chrome", "youtube" to "YouTube", "telegram" to "Telegram",
        "twitter" to "X", "messenger" to "Messenger", "maps" to "Maps", "gallery" to "Galerie", "spotify" to "Spotify",
        "launcher" to t("Accueil", "Home"), "home" to t("Accueil", "Home"), "settings" to t("Réglages", "Settings")
    )

    /** Appli d'origine d'une capture (d'après son nom, ex. Screenshot_2026..._com.whatsapp.jpg). */
    fun appDeCapture(f: File): String {
        val n = f.name.lowercase()
        for ((cle, nom) in APPS_CAPTURE) if (n.contains(cle)) return nom
        return t("Autres", "Others")
    }

    fun captures(): List<File> = listOf(File(racine, "Pictures/Screenshots"), File(racine, "DCIM/Screenshots"))
        .filter { it.isDirectory }.flatMap { d -> d.listFiles()?.filter { it.isFile }?.toList() ?: emptyList() }

    /** Range les captures dans Pictures/Screenshots/<Appli>/<AAAA-MM>. Renvoie le nombre rangé. */
    fun rangerCaptures(): Int {
        val l = captures()
        val dest = File(racine, "Pictures/Screenshots")
        val fmt = SimpleDateFormat("yyyy-MM", Locale.ROOT)
        var n = 0
        l.forEachIndexed { i, f ->
            Travail.point(i + 1, l.size, f.name)
            val d = File(File(dest, appDeCapture(f)), fmt.format(Date(f.lastModified())))
            d.mkdirs()
            var cible = File(d, f.name); var k = 2
            while (cible.exists()) { cible = File(d, "${f.nameWithoutExtension} ($k).${f.extension}"); k++ }
            if (f.renameTo(cible)) n++
        }
        return n
    }

    // ------------------------------------------------------------------ compression

    /** Compresse une photo (max 2560 px, JPEG 82). L'original part dans « À supprimer ». Renvoie les octets gagnés. */
    fun compresserPhoto(f: File): Long {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return 0
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 2560) s *= 2
        var b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return 0
        val cote = maxOf(b.width, b.height)
        if (cote > 2560) { val r = 2560f / cote; b = Bitmap.createScaledBitmap(b, (b.width * r).toInt(), (b.height * r).toInt(), true) }
        // respecter l'orientation
        try {
            val rot = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
            }
            if (rot != 0f) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
        } catch (_: Exception) {}
        val tmp = File(f.parentFile, ".nx_${f.nameWithoutExtension}.jpg")
        tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        b.recycle()
        val avant = f.length()
        if (tmp.length() <= 0 || tmp.length() >= avant * 0.9) { tmp.delete(); return 0 }
        val finale = File(f.parentFile, f.nameWithoutExtension + ".jpg")
        if (Corbeille.envoyer(f, t("Original avant compression", "Original before compression"), Corbeille.MANUEL) <= 0) { tmp.delete(); return 0 }
        tmp.renameTo(finale)
        try { finale.setLastModified(System.currentTimeMillis()) } catch (_: Exception) {}
        return avant - finale.length()
    }

    /** Compresse une vidéo (720p, 2,5 Mb/s). Bloque jusqu'à la fin. Renvoie les octets gagnés. */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun compresserVideo(ctx: Context, f: File): Long {
        val sortie = File(f.parentFile, ".nx_${f.nameWithoutExtension}.mp4")
        val fini = CountDownLatch(1)
        var ok = false
        val main = Handler(Looper.getMainLooper())
        main.post {
            try {
                val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f)))
                    .setEffects(Effects(listOf(), listOf(Presentation.createForHeight(720))))
                    .build()
                val tr = Transformer.Builder(ctx)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setEncoderFactory(
                        DefaultEncoderFactory.Builder(ctx)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(2_500_000).build())
                            .build()
                    )
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) { ok = true; fini.countDown() }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { fini.countDown() }
                    })
                    .build()
                tr.start(item, sortie.path)
            } catch (e: Exception) { fini.countDown() }
        }
        while (!fini.await(500, TimeUnit.MILLISECONDS)) { if (Travail.estAnnule) { sortie.delete(); throw Annule() } }
        val avant = f.length()
        if (!ok || sortie.length() <= 0 || sortie.length() >= avant * 0.9) { sortie.delete(); return 0 }
        if (Corbeille.envoyer(f, t("Original avant compression", "Original before compression"), Corbeille.MANUEL) <= 0) { sortie.delete(); return 0 }
        val finale = File(f.parentFile, f.nameWithoutExtension + ".mp4")
        sortie.renameTo(finale)
        return avant - finale.length()
    }

    /** Photos et vidéos de plus de 3 Mo (DCIM, Pictures, Movies) à proposer. */
    fun aCompresser(): List<File> = listOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES)
        .map { File(racine, it) }.filter { it.isDirectory }
        .flatMap { d -> d.walkTopDown().onEnter { !it.name.startsWith(".") }.filter { it.isFile && it.length() > 3L * 1048576 && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "mp4", "mov") }.toList() }
        .sortedByDescending { it.length() }

    // ------------------------------------------------------------------ coffre-fort

    val dossierCoffreFort: File get() = File(Corbeille.dossierNexus, ".coffre-fort")

    fun hacher(pin: String): String = MessageDigest.getInstance("SHA-256").digest(("nexusai:$pin").toByteArray()).joinToString("") { "%02x".format(it) }

    /** Cache un fichier dans le coffre-fort (dossier caché, invisible dans la galerie). */
    fun mettreAuCoffre(f: File): Boolean {
        dossierCoffreFort.mkdirs()
        File(dossierCoffreFort, ".nomedia").let { if (!it.exists()) it.createNewFile() }
        val dest = File(dossierCoffreFort, "${System.currentTimeMillis()}__${f.name}")
        File(dossierCoffreFort, dest.name + ".origine").writeText(f.absolutePath)
        return f.renameTo(dest) || try { f.copyTo(dest); f.delete() } catch (e: Exception) { false }
    }

    fun contenuCoffre(): List<File> = dossierCoffreFort.listFiles()?.filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".origine") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun sortirDuCoffre(f: File): Boolean {
        val orig = File(dossierCoffreFort, f.name + ".origine").takeIf { it.exists() }?.readText()
        val dest = File(orig ?: File(racine, "Download/${f.name.substringAfter("__")}").path)
        dest.parentFile?.mkdirs()
        val ok = f.renameTo(dest)
        if (ok) File(dossierCoffreFort, f.name + ".origine").delete()
        return ok
    }

    // ------------------------------------------------------------------ carte SD / stockage

    /** Volumes amovibles (carte SD, clé USB). */
    fun volumesExternes(ctx: Context): List<File> = ctx.getSystemService(StorageManager::class.java).storageVolumes
        .filter { it.isRemovable }.mapNotNull { it.directory }

    fun deplacerVers(f: File, dossier: File): Boolean {
        dossier.mkdirs()
        var d = File(dossier, f.name); var k = 2
        while (d.exists()) { d = File(dossier, "${f.nameWithoutExtension} ($k).${f.extension}"); k++ }
        return f.renameTo(d) || try { f.copyTo(d); f.delete() } catch (e: Exception) { false }
    }

    fun copierVers(f: File, dossier: File): Boolean = try {
        dossier.mkdirs()
        var d = File(dossier, f.name); var k = 2
        while (d.exists()) { d = File(dossier, "${f.nameWithoutExtension} ($k).${f.extension}"); k++ }
        if (f.isDirectory) f.copyRecursively(d) else { f.copyTo(d); true }
    } catch (e: Exception) { false }

    /** Taille de chaque dossier de premier niveau (carte du stockage). */
    fun carteStockage(): List<Pair<String, Long>> {
        val res = ArrayList<Pair<String, Long>>()
        val l = racine.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: emptyList()
        l.forEachIndexed { i, d ->
            Travail.point(i + 1, l.size, d.name)
            val t = if (d.name == "Android") {
                (File(d, "media").walkTopDown().filter { it.isFile }.sumOf { it.length() }) +
                    (if (Shell.actif()) Shell.exec("du -sk /sdcard/Android/data /sdcard/Android/obb 2>/dev/null | awk '{s+=\$1} END {print s}'").sortie.trim().toLongOrNull()?.times(1024) ?: 0 else 0)
            } else d.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            res.add(d.name to t)
        }
        val st = StatFs(racine.path)
        val utilise = st.totalBytes - st.availableBytes
        val compte = res.sumOf { it.second }
        if (utilise > compte) res.add(t("Système et applis", "System and apps") to (utilise - compte))
        return res.sortedByDescending { it.second }
    }

    // ------------------------------------------------------------------ batterie

    class EtatBatterie(val niveau: Int, val sante: String, val temperature: Float, val enCharge: Boolean, val tension: Int)

    fun batterie(ctx: Context): EtatBatterie {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val niv = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val ech = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val s = when (i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> t("Bonne", "Good")
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> t("Surchauffe", "Overheat")
            BatteryManager.BATTERY_HEALTH_DEAD -> t("Usée", "Dead")
            BatteryManager.BATTERY_HEALTH_COLD -> t("Froide", "Cold")
            else -> t("Inconnue", "Unknown")
        }
        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return EtatBatterie(if (ech > 0) niv * 100 / ech else niv, s, temp,
            st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL, i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0)
    }

    // ------------------------------------------------------------------ animations et mode jeu

    fun animations(reduire: Boolean): Boolean {
        if (!Shell.actif()) return false
        val v = if (reduire) "0.5" else "1.0"
        Prefs.animationsReduites = reduire
        return Shell.exec("settings put global window_animation_scale $v; settings put global transition_animation_scale $v; settings put global animator_duration_scale $v").ok
    }

    fun accesNePasDeranger(ctx: Context): Boolean = ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    /** Mode Jeu : boost, animations à 0, notifications en pause. */
    fun modeJeu(ctx: Context, activer: Boolean): String {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val msg = StringBuilder()
        if (activer) {
            val (n, o) = Applis.boost(ctx, intelligent = false)
            msg.append(t("$n applis arrêtées, ${Donnees.taille(o)} libérés", "$n apps stopped, ${Donnees.taille(o)} freed"))
            if (Shell.actif()) Shell.exec("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")
        } else if (Shell.actif()) {
            val v = if (Prefs.animationsReduites) "0.5" else "1.0"
            Shell.exec("settings put global window_animation_scale $v; settings put global transition_animation_scale $v; settings put global animator_duration_scale $v")
        }
        if (nm.isNotificationPolicyAccessGranted) {
            nm.setInterruptionFilter(if (activer) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        } else if (activer) {
            try { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            msg.append(t(" · autorise « Ne pas déranger » pour couper les notifs", " · allow Do Not Disturb to mute notifications"))
        }
        Prefs.modeJeu = activer
        return msg.toString()
    }
}
