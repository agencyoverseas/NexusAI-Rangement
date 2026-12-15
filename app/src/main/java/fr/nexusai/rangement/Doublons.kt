package fr.nexusai.rangement

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Recherche avancée : copies exactes sur tout le téléphone, photos qui se ressemblent,
 * musiques en double, photos floues et captures d'écran.
 */
object Doublons {
    const val EXACT = "exact"
    const val SIMILAIRES = "similaires"
    const val MUSIQUE = "musique"
    const val FLOUES = "floues"

    /** Résultat de la dernière recherche, par onglet. */
    val resultats = LinkedHashMap<String, List<GroupeDoublons>>()

    private val racine: File get() = Environment.getExternalStorageDirectory()

    private fun ignorer(d: File) = d.name.startsWith(".") || (d.name == "Android" && d.parentFile == racine) ||
        d.absolutePath.startsWith(Corbeille.dossierNexus.absolutePath)

    private fun tousLesFichiers(exclus: List<String>): List<File> {
        val res = ArrayList<File>()
        fun parcours(d: File, prof: Int) {
            val enfants = d.listFiles() ?: return
            for (e in enfants) {
                if (e.isDirectory) {
                    if (ignorer(e) || exclus.any { x -> e.absolutePath.startsWith(x) }) continue
                    if (prof < 16) parcours(e, prof + 1)
                } else if (e.length() > 0 && !e.name.startsWith(".")) res.add(e)
            }
        }
        parcours(racine, 0)
        // médias WhatsApp (Android/media est lisible)
        File(racine, "Android/media").listFiles()?.forEach { if (it.isDirectory) parcours(it, 1) }
        return res
    }

    /** Empreinte rapide : début + fin du fichier (avant l'empreinte complète). */
    private fun empreinteRapide(f: File): String = try {
        val md = MessageDigest.getInstance("MD5")
        RandomAccessFile(f, "r").use { r ->
            val buf = ByteArray(65536)
            val n1 = r.read(buf); if (n1 > 0) md.update(buf, 0, n1)
            if (r.length() > 131072) { r.seek(r.length() - 65536); val n2 = r.read(buf); if (n2 > 0) md.update(buf, 0, n2) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { f.path }

    private fun dansDossierRange(f: File): Boolean {
        val p = f.parentFile?.name ?: return false
        return Rangeur.GENRES.contains(p) || Rangeur.TYPES_DOCS.any { it.first == p } || p.matches(Regex("\\d{2}-.*")) ||
            f.absolutePath.contains("/DCIM/Camera/")
    }

    fun chercherExacts(exclus: List<String>): List<GroupeDoublons> {
        Travail.point(0, 1, t("Inventaire du téléphone…", "Listing the phone…"))
        val tous = tousLesFichiers(exclus)
        val parTaille = tous.groupBy { it.length() }.filter { it.value.size > 1 }
        val groupes = ArrayList<GroupeDoublons>()
        var k = 0
        for ((_, g) in parTaille) {
            Travail.point(++k, parTaille.size, g.first().name)
            for ((_, g2) in g.groupBy { empreinteRapide(it) }) {
                if (g2.size < 2) continue
                for ((_, memes) in g2.groupBy { try { Rangeur.md5(it) } catch (e: Exception) { it.path } }) {
                    if (memes.size < 2) continue
                    val tries = memes.sortedWith(compareBy<File>({ if (dansDossierRange(it)) 0 else 1 }, { it.lastModified() }, { it.path.length }))
                    groupes.add(GroupeDoublons(tries, 0, t("Contenu identique", "Identical content")))
                }
            }
        }
        return groupes.sortedByDescending { it.fichiers.drop(1).sumOf { f -> f.length() } }
    }

    // ------------------------------------------------------------------ photos

    private class InfoPhoto(val f: File, val hash: Long, val pixels: Long, val nettete: Double)

    private fun lirePhoto(f: File): InfoPhoto? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) null else {
            var s = 1
            while (o.outWidth / (s * 2) >= 256 && o.outHeight / (s * 2) >= 256) s *= 2
            val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s; inPreferredConfig = Bitmap.Config.RGB_565 })
            if (b == null) null else {
                val petit = Bitmap.createScaledBitmap(b, 9, 8, true)
                var h = 0L
                for (y in 0 until 8) for (x in 0 until 8) {
                    if (gris(petit.getPixel(x, y)) > gris(petit.getPixel(x + 1, y))) h = h or (1L shl (y * 8 + x))
                }
                val n = nettete(b)
                petit.recycle(); b.recycle()
                InfoPhoto(f, h, o.outWidth.toLong() * o.outHeight, n)
            }
        }
    } catch (e: Throwable) { null }

    private fun gris(c: Int): Int = ((c shr 16 and 0xFF) * 3 + (c shr 8 and 0xFF) * 6 + (c and 0xFF)) / 10

    /** Netteté : variance du Laplacien (petit = flou). */
    private fun nettete(b: Bitmap): Double {
        val w = minOf(b.width, 256); val h = minOf(b.height, 256)
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val g = IntArray(px.size) { gris(px[it]) }
        var somme = 0.0; var somme2 = 0.0; var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val l = (4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]).toDouble()
            somme += l; somme2 += l * l; n++
        }
        if (n == 0) return 0.0
        val m = somme / n
        return somme2 / n - m * m
    }

    private fun photos(): List<File> {
        val dossiers = listOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DOWNLOADS)
            .map { File(racine, it) }.filter { it.isDirectory } +
            listOf(File(racine, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images")).filter { it.isDirectory }
        return dossiers.flatMap { d ->
            d.walkTopDown().onEnter { !it.name.startsWith(".") }.filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic") }.toList()
        }.distinctBy { it.absolutePath }
    }

    /** Photos qui se ressemblent (rafales, captures quasi identiques) + photos floues + captures d'écran. */
    fun chercherPhotos(): Pair<List<GroupeDoublons>, List<GroupeDoublons>> {
        val liste = photos()
        val infos = ArrayList<InfoPhoto>()
        liste.forEachIndexed { i, f ->
            Travail.point(i + 1, liste.size, f.name)
            lirePhoto(f)?.let { infos.add(it) }
        }
        // regroupement : empreintes à moins de 6 bits d'écart
        val parent = IntArray(infos.size) { it }
        fun racineDe(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        for (i in infos.indices) {
            if (i % 200 == 0) Travail.point(i, infos.size, t("Comparaison des photos…", "Comparing photos…"))
            for (j in i + 1 until infos.size) {
                if (java.lang.Long.bitCount(infos[i].hash xor infos[j].hash) <= 6) {
                    val a = racineDe(i); val b = racineDe(j); if (a != b) parent[b] = a
                }
            }
        }
        val similaires = infos.indices.groupBy { racineDe(it) }.values.filter { it.size > 1 }.map { idx ->
            val g = idx.map { infos[it] }.sortedWith(compareByDescending<InfoPhoto> { it.pixels }.thenByDescending { it.nettete }.thenByDescending { it.f.length() })
            GroupeDoublons(g.map { it.f }, 0, t("Photos qui se ressemblent", "Similar photos"))
        }.sortedByDescending { it.fichiers.size }
        // floues : netteté très faible ; captures : dossiers Screenshots
        val floues = infos.filter { it.nettete in 0.01..45.0 }.map { it.f }
        val captures = infos.map { it.f }.filter { it.path.contains("Screenshot", true) || it.path.contains("Capture", true) }
        val tri = ArrayList<GroupeDoublons>()
        if (floues.isNotEmpty()) tri.add(GroupeDoublons(floues, -1, t("Photos floues", "Blurry photos")))
        captures.groupBy { Outils.appDeCapture(it) }.forEach { (app, l) ->
            tri.add(GroupeDoublons(l.sortedByDescending { it.lastModified() }, -1, t("Captures d'écran · $app", "Screenshots · $app")))
        }
        return similaires to tri
    }

    fun chercherMusique(artistes: Map<String, String>, exclus: List<String>): List<GroupeDoublons> {
        val r = Rangeur(artistes, exclus)
        r.progression = { f, tt, m -> Travail.point(f, tt, m) }
        val dossiers = listOf(Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DOWNLOADS).map { File(racine, it) }
        return r.chercherDoublons(dossiers).filter { g -> g.fichiers.all { Rangeur.EXT_AUDIO.contains(it.extension.lowercase()) } }
    }
}
