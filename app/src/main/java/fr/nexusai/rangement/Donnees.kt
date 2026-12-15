package fr.nexusai.rangement

import android.content.Context
import android.os.Environment
import android.os.StatFs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.PriorityQueue

/** Un rangement passé (onglet Historique, courbe, chiffres clés). */
data class Passage(
    val date: Long, val ranges: Int, val supprimes: Int, val octetsLiberes: Long,
    val aClasser: Int, val details: List<String>
)

/** Photo de l'espace du téléphone, calculée à l'ouverture. */
class Etat(
    val total: Long, val libre: Long,
    val parCategorie: LinkedHashMap<String, Long>,
    val parGenre: LinkedHashMap<String, Int>,
    val grosFichiers: List<File>,
    val aClasser: Int
)

/** Tout ce que l'appli garde en mémoire : réglages, liste d'artistes, historique. */
class Donnees(private val ctx: Context) {

    private val dossier = ctx.filesDir
    private val fArtistes = File(dossier, "artistes.txt")
    private val fExclus = File(dossier, "exclus.txt")
    private val fHisto = File(dossier, "historique.json")
    private val prefs = ctx.getSharedPreferences("nexusai", Context.MODE_PRIVATE)

    val stockage: File get() = Environment.getExternalStorageDirectory()

    var bienvenueVue: Boolean
        get() = prefs.getBoolean("bienvenue", false)
        set(v) { prefs.edit().putBoolean("bienvenue", v).apply() }

    // ---------------------------------------------------------------- artistes

    fun texteArtistes(): String =
        if (fArtistes.exists()) fArtistes.readText()
        else ctx.resources.openRawResource(R.raw.artistes).bufferedReader().use { it.readText() }

    fun enregistrerArtistes(t: String) = fArtistes.writeText(t)

    fun artistes(): Map<String, String> {
        val map = HashMap<String, String>()
        for (ligne in texteArtistes().lines()) {
            val i = ligne.indexOf('=')
            if (i <= 0) continue
            val a = ligne.substring(0, i).trim()
            val g = ligne.substring(i + 1).trim()
            if (a.isNotEmpty() && g.isNotEmpty()) map[a.lowercase(Locale.ROOT)] = g
        }
        return map
    }

    /** Ajoute ou remplace « Artiste = Genre ». */
    fun definirArtiste(artiste: String, genre: String) {
        val lignes = texteArtistes().lines().filter {
            val i = it.indexOf('=')
            i <= 0 || !it.substring(0, i).trim().equals(artiste.trim(), ignoreCase = true)
        }.toMutableList()
        lignes.add("${artiste.trim()} = $genre")
        enregistrerArtistes(lignes.joinToString("\n"))
    }

    // ---------------------------------------------------------------- dossiers protégés

    fun exclus(): List<String> =
        if (fExclus.exists()) fExclus.readLines().map { it.trim() }.filter { it.isNotEmpty() } else emptyList()

    fun ajouterExclu(chemin: String) {
        val l = exclus().toMutableList()
        if (!l.contains(chemin)) l.add(chemin)
        fExclus.writeText(l.joinToString("\n"))
    }

    fun retirerExclu(chemin: String) = fExclus.writeText(exclus().filter { it != chemin }.joinToString("\n"))

    // ---------------------------------------------------------------- historique

    fun historique(): List<Passage> {
        if (!fHisto.exists()) return emptyList()
        return try {
            val arr = JSONArray(fHisto.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val d = o.optJSONArray("details") ?: JSONArray()
                Passage(
                    o.getLong("date"), o.getInt("ranges"), o.getInt("supprimes"),
                    o.getLong("octets"), o.optInt("aClasser", 0),
                    (0 until d.length()).map { d.getString(it) }
                )
            }.sortedByDescending { it.date }
        } catch (e: Exception) { emptyList() }
    }

    fun ajouterPassage(p: Passage) {
        val arr = try { if (fHisto.exists()) JSONArray(fHisto.readText()) else JSONArray() } catch (e: Exception) { JSONArray() }
        val o = JSONObject()
        o.put("date", p.date); o.put("ranges", p.ranges); o.put("supprimes", p.supprimes)
        o.put("octets", p.octetsLiberes); o.put("aClasser", p.aClasser)
        o.put("details", JSONArray(p.details.take(2000)))
        arr.put(o)
        fHisto.writeText(arr.toString())
    }

    fun viderHistorique() { fHisto.delete() }

    // ---------------------------------------------------------------- état du téléphone

    /** Parcourt la mémoire : répartition, genres, plus gros fichiers. Quelques secondes. */
    fun calculerEtat(nbGros: Int = 50): Etat {
        val st = StatFs(stockage.path)
        val total = st.totalBytes
        val libre = st.availableBytes
        val cat = linkedMapOf("Musique" to 0L, "Photos" to 0L, "Vidéos" to 0L, "Documents" to 0L, "Autres" to 0L)
        val gros = PriorityQueue<File>(nbGros + 1, compareBy { it.length() })
        fun parcours(d: File, prof: Int) {
            val enfants = d.listFiles() ?: return
            for (e in enfants) {
                if (e.name.startsWith(".")) continue
                if (e.isDirectory) {
                    if (prof < 14) parcours(e, prof + 1)
                } else {
                    val t = e.length()
                    val x = e.extension.lowercase(Locale.ROOT)
                    val c = when {
                        Rangeur.EXT_AUDIO.contains(x) -> "Musique"
                        Rangeur.EXT_PHOTO.contains(x) -> "Photos"
                        Rangeur.EXT_VIDEO.contains(x) -> "Vidéos"
                        Rangeur.TYPES_DOCS.take(6).any { it.second.contains(x) } -> "Documents"
                        else -> "Autres"
                    }
                    cat[c] = (cat[c] ?: 0L) + t
                    gros.add(e)
                    if (gros.size > nbGros) gros.poll()
                }
            }
        }
        // Android/ (données des applis) est compté dans « Autres » via l'espace utilisé, pas parcouru
        (stockage.listFiles() ?: emptyArray()).forEach { e ->
            if (e.name == "Android" || e.name.startsWith(".")) return@forEach
            if (e.isDirectory) parcours(e, 0) else {
                cat["Autres"] = (cat["Autres"] ?: 0L) + e.length(); gros.add(e); if (gros.size > nbGros) gros.poll()
            }
        }
        val utilise = total - libre
        val compte = cat.values.sum()
        if (utilise > compte) cat["Autres"] = (cat["Autres"] ?: 0L) + (utilise - compte) // système, applis

        val musique = File(stockage, Environment.DIRECTORY_MUSIC)
        val genres = LinkedHashMap<String, Int>()
        for (g in Rangeur.GENRES) {
            if (g == "_A_VERIFIER") continue
            val n = File(musique, g).listFiles()?.count { it.isFile && Rangeur.EXT_AUDIO.contains(it.extension.lowercase(Locale.ROOT)) } ?: 0
            if (n > 0) genres[g] = n
        }
        return Etat(total, libre, cat, genres, gros.sortedByDescending { it.length() }, genres["A classer"] ?: 0)
    }

    companion object {
        fun taille(o: Long): String {
            val ko = 1024.0; val mo = ko * 1024; val go = mo * 1024
            return when {
                o >= go -> String.format(Locale.FRANCE, "%.1f Go", o / go)
                o >= mo -> String.format(Locale.FRANCE, "%.1f Mo", o / mo)
                o >= ko -> String.format(Locale.FRANCE, "%.0f Ko", o / ko)
                else -> "$o o"
            }
        }
    }
}
