package fr.nexusai.rangement

import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * « À supprimer » : rien n'est effacé directement. Les fichiers sont déplacés dans
 * NexusAI/.corbeille (caché de la galerie) avec leur emplacement d'origine, pour pouvoir les restaurer.
 */
object Corbeille {

    class Element(
        val id: String, val origine: String, val nom: String, val date: Long,
        val raison: String, val source: String, val taille: Long, val dossier: Boolean
    ) {
        val fichier: File get() = File(dossierCorbeille, id)
    }

    // Origines (onglet « Par origine »)
    const val DOUBLONS = "Doublons"
    const val NETTOYAGE = "Nettoyage"
    const val MANUEL = "Manuel"
    const val APPLIS = "Applis"
    const val RANGEMENT = "Rangement"

    val dossierNexus: File get() = File(Environment.getExternalStorageDirectory(), "NexusAI")
    val dossierCorbeille: File get() = File(dossierNexus, ".corbeille")
    private val index: File get() = File(dossierCorbeille, "index.json")

    private fun preparer() {
        dossierCorbeille.mkdirs()
        val nm = File(dossierCorbeille, ".nomedia")
        if (!nm.exists()) try { nm.createNewFile() } catch (_: Exception) {}
    }

    @Synchronized
    fun liste(): List<Element> {
        if (!index.exists()) return emptyList()
        return try {
            val a = JSONArray(index.readText())
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Element(o.getString("id"), o.getString("origine"), o.getString("nom"), o.getLong("date"),
                    o.optString("raison"), o.optString("source", MANUEL), o.optLong("taille"), o.optBoolean("dossier"))
            }.filter { it.fichier.exists() }.sortedByDescending { it.date }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun ecrire(l: List<Element>) {
        preparer()
        val a = JSONArray()
        l.forEach {
            a.put(JSONObject().put("id", it.id).put("origine", it.origine).put("nom", it.nom).put("date", it.date)
                .put("raison", it.raison).put("source", it.source).put("taille", it.taille).put("dossier", it.dossier))
        }
        index.writeText(a.toString())
    }

    fun taille(): Long = liste().sumOf { it.taille }

    private fun tailleDe(f: File): Long = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()

    private fun deplacer(src: File, dest: File): Boolean {
        dest.parentFile?.mkdirs()
        if (src.renameTo(dest)) return true
        val prot = src.absolutePath.contains("/Android/data/") || src.absolutePath.contains("/Android/obb/")
        if (prot && Shell.actif()) {
            return Shell.exec("mkdir -p ${Shell.q(dest.parent ?: "")} && mv ${Shell.q(src.absolutePath)} ${Shell.q(dest.absolutePath)}").ok
        }
        return try {
            if (src.isDirectory) { src.copyRecursively(dest, overwrite = false); src.deleteRecursively() }
            else { src.copyTo(dest, overwrite = false); src.delete() }
        } catch (e: Exception) { false }
    }

    /** Met un fichier (ou dossier) de côté. Renvoie le nombre d'octets mis de côté (0 si échec). */
    fun envoyer(f: File, raison: String, source: String, tailleConnue: Long = -1, estDossier: Boolean? = null): Long {
        if (!f.exists() && !(Shell.actif() && f.absolutePath.contains("/Android/"))) return 0
        preparer()
        val t = if (tailleConnue >= 0) tailleConnue else tailleDe(f)
        val id = "${System.currentTimeMillis()}_${(1000..9999).random()}_${f.name}"
        val dest = File(dossierCorbeille, id)
        val dossier = estDossier ?: f.isDirectory
        if (!deplacer(f, dest)) return 0
        // les paroles .lrc suivent leur son
        val lrc = File(f.parentFile, f.nameWithoutExtension + ".lrc")
        if (!dossier && lrc.exists() && Rangeur.EXT_AUDIO.contains(f.extension.lowercase())) lrc.renameTo(File(dossierCorbeille, "$id.lrc"))
        synchronized(this) {
            ecrire(liste() + Element(id, f.absolutePath, f.name, System.currentTimeMillis(), raison, source, t, dossier))
        }
        return t
    }

    /** Remet l'élément à sa place (dossier recréé si besoin). */
    fun restaurer(e: Element): Boolean {
        var dest = File(e.origine)
        var i = 2
        while (dest.exists()) { dest = File(File(e.origine).parentFile, "${File(e.origine).nameWithoutExtension} ($i).${File(e.origine).extension}".trimEnd('.')); i++ }
        val ok = deplacer(e.fichier, dest)
        if (ok) {
            val lrc = File(dossierCorbeille, "${e.id}.lrc")
            if (lrc.exists()) lrc.renameTo(File(dest.parentFile, dest.nameWithoutExtension + ".lrc"))
            synchronized(this) { ecrire(liste().filter { it.id != e.id }) }
        }
        return ok
    }

    /** Supprime définitivement. Renvoie les octets libérés. */
    fun supprimer(e: Element): Long {
        val t = e.taille
        val f = e.fichier
        val ok = if (f.isDirectory) f.deleteRecursively() else f.delete() || !f.exists()
        File(dossierCorbeille, "${e.id}.lrc").delete()
        if (ok) synchronized(this) { ecrire(liste().filter { it.id != e.id }) }
        if (ok) Prefs.ajouterLibere(t)
        return if (ok) t else 0
    }

    fun vider(): Long = liste().sumOf { supprimer(it) }

    fun toutRestaurer(): Int = liste().count { restaurer(it) }

    /** Vidage automatique des éléments plus vieux que [jours]. */
    fun purger(jours: Int): Long {
        if (jours <= 0) return 0
        val limite = System.currentTimeMillis() - jours * 86_400_000L
        return liste().filter { it.date < limite }.sumOf { supprimer(it) }
    }

    /** Jours avant le prochain vidage auto (pour l'affichage). */
    fun joursAvantVidage(): Int? {
        val d = Prefs.delaiCorbeille
        if (d <= 0) return null
        val plusVieux = liste().minOfOrNull { it.date } ?: return null
        val reste = d - ((System.currentTimeMillis() - plusVieux) / 86_400_000L).toInt()
        return reste.coerceAtLeast(0)
    }
}
