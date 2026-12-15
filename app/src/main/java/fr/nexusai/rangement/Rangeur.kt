package fr.nexusai.rangement

import android.media.MediaMetadataRetriever
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale

/** Ce que l'appli sait ranger. */
enum class Mode(val libelle: String) {
    MUSIQUE("Musique"),
    PHOTOS("Photos & vidéos"),
    DOCUMENTS("Téléchargements & documents"),
    RACINE("Fichiers en vrac du téléphone")
}

/** Une action prévue : déplacer ou supprimer un fichier. */
data class Action(
    val type: Type,
    val source: File,
    val destination: File?,
    val raison: String
) {
    enum class Type { DEPLACER, SUPPRIMER, A_VERIFIER }
}

/** Résultat d'une analyse : la liste des actions + un résumé lisible. */
class Plan(val actions: List<Action>, val resume: String, val racines: List<File>)

/**
 * Moteur de rangement. Ne touche à rien pendant l'analyse ;
 * seule [appliquer] déplace ou supprime.
 */
/** Un groupe de fichiers identiques ; [garder] = index de la copie conseillée. */
class GroupeDoublons(val fichiers: List<File>, var garder: Int, val raison: String)

class Rangeur(private val artistes: Map<String, String>, private val exclus: List<String> = emptyList()) {

    companion object {
        val EXT_AUDIO = setOf("mp3", "m4a", "flac", "wav", "ogg", "opus", "aac")
        val EXT_PHOTO = setOf("jpg", "jpeg", "png", "heic", "heif", "webp", "gif", "dng")
        val EXT_VIDEO = setOf("mp4", "mov", "3gp", "mkv", "webm", "avi")

        val GENRES = listOf(
            "Bouyon", "Dancehall", "Kompa", "Zouk", "Rap FR", "Rap US", "Soca",
            "Latino - Funk", "Afro", "Variété FR", "Divers", "A classer", "_A_VERIFIER"
        )

        /** Si l'artiste est inconnu, le nom du dossier (playlist) peut décider du genre. */
        private val DOSSIERS_GENRE = listOf(
            "trinibad" to "Dancehall", "trinidad chill" to "Dancehall",
            "shatta bouyon mix" to "Dancehall", "various artists" to "Dancehall",
            "kompa zouk" to "Zouk", "wetty beatz" to "Soca", "audio media converter" to "Divers",
            "mp3cutter" to "Divers", "/bouyon" to "Bouyon", "/kompa" to "Kompa", "/zouk" to "Zouk",
            "/dancehall" to "Dancehall"
        )

        private val MOIS = listOf(
            "01-Janvier", "02-Février", "03-Mars", "04-Avril", "05-Mai", "06-Juin",
            "07-Juillet", "08-Août", "09-Septembre", "10-Octobre", "11-Novembre", "12-Décembre"
        )

        val TYPES_DOCS: List<Pair<String, Set<String>>> = listOf(
            "PDF" to setOf("pdf"),
            "Word" to setOf("doc", "docx", "odt", "rtf", "txt"),
            "Excel" to setOf("xls", "xlsx", "ods", "csv"),
            "PowerPoint" to setOf("ppt", "pptx", "odp"),
            "APK" to setOf("apk", "apks", "xapk"),
            "Zip" to setOf("zip", "rar", "7z", "tar", "gz"),
            "Images" to EXT_PHOTO,
            "Audio" to EXT_AUDIO,
            "Vidéos" to EXT_VIDEO
        )

        /** Fichiers d'Android à ne jamais toucher. */
        private fun ignorer(f: File): Boolean {
            val n = f.name
            return n.startsWith(".") || n == "Android" || n.startsWith(".trashed")
        }

        fun normaliser(s: String): String {
            var t = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
            t = t.replace(Regex("\\(feat[^)]*\\)|\\[feat[^\\]]*\\]|feat\\..*$"), "")
            t = t.replace(Regex("[^a-z0-9()]+"), " ")
            return t.trim().replace(Regex("\\s+"), " ")
        }

        fun md5(f: File): String {
            val md = MessageDigest.getInstance("MD5")
            FileInputStream(f).use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }

    /** Appelé pendant le travail : (fait, total, message). */
    var progression: (Int, Int, String) -> Unit = { _, _, _ -> }

    private fun ext(f: File) = f.extension.lowercase(Locale.ROOT)

    /** Dossiers que l'utilisateur ne veut jamais voir touchés (Réglages). */
    private fun exclu(d: File): Boolean {
        val p = d.absolutePath.trimEnd('/') + "/"
        return exclus.any { x -> p.startsWith(x.trimEnd('/') + "/") }
    }

    private fun lister(racine: File, accepte: (File) -> Boolean, sauterGenres: Boolean = false): List<File> {
        val res = ArrayList<File>()
        fun parcours(d: File, profondeur: Int) {
            val enfants = d.listFiles() ?: return
            for (e in enfants) {
                if (ignorer(e)) continue
                if (e.isDirectory) {
                    if (exclu(e)) continue
                    if (profondeur < 12) parcours(e, profondeur + 1)
                } else if (accepte(e)) {
                    res.add(e)
                }
            }
        }
        if (racine.isDirectory) parcours(racine, 0)
        return res
    }

    /** Nom de destination libre (ajoute « (2) », « (3) »… si besoin). */
    private fun libre(dest: File, pris: MutableSet<String>, source: File): File {
        var d = dest
        var i = 2
        while (pris.contains(d.absolutePath.lowercase(Locale.ROOT)) ||
            (d.exists() && d.absolutePath != source.absolutePath)
        ) {
            d = File(dest.parentFile, "${dest.nameWithoutExtension} ($i).${dest.extension}")
            i++
        }
        pris.add(d.absolutePath.lowercase(Locale.ROOT))
        return d
    }

    // ------------------------------------------------------------------ MUSIQUE

    private class Son(
        val fichier: File, val artiste: String, val titre: String, val duree: Long,
        val genre: String, val qualite: Int
    ) {
        val cle get() = normaliser(artiste) + "|" + normaliser(titre)
    }

    private fun genreDe(artiste: String, nomComplet: String, chemin: String): String? {
        artistes[artiste.lowercase(Locale.ROOT)]?.let { return it }
        artistes[nomComplet.trim().lowercase(Locale.ROOT)]?.let { return it }
        val bas = chemin.lowercase(Locale.ROOT)
        for ((motif, g) in DOSSIERS_GENRE) if (bas.contains(motif)) return g
        return null
    }

    private fun premierArtiste(a: String): String =
        a.split(Regex(",| feat\\.?| & |;| x | X ")).first().trim()

    fun analyserMusique(racine: File, actions: MutableList<Action>, resume: StringBuilder) {
        val fichiers = lister(racine, { EXT_AUDIO.contains(ext(it)) })
        val sons = ArrayList<Son>()
        val abimes = ArrayList<File>()
        val vides = ArrayList<File>()

        fichiers.forEachIndexed { i, f ->
            progression(i + 1, fichiers.size, "Musique : ${f.name}")
            if (f.length() == 0L) { vides.add(f); return@forEachIndexed }
            var artiste = ""
            var titre = ""
            var duree = 0L
            var debit = 0L
            val mmr = MediaMetadataRetriever()
            val lisible = try {
                mmr.setDataSource(f.absolutePath)
                artiste = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: ""
                titre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: ""
                duree = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                debit = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                duree > 0
            } catch (e: Exception) {
                false
            } finally {
                try { mmr.release() } catch (_: Exception) {}
            }
            if (!lisible) { abimes.add(f); return@forEachIndexed }
            // Fichier coupé : beaucoup plus petit que ce que la durée et le débit annoncent.
            if (debit > 0) {
                val attendu = debit / 8.0 * duree / 1000.0
                if (f.length() < attendu * 0.7) { abimes.add(f); return@forEachIndexed }
            }
            val base = f.nameWithoutExtension
            if (artiste.isBlank()) {
                if (base.contains(" - ")) {
                    val a1 = base.substringBefore(" - ")
                    val t1 = base.substringAfter(" - ")
                    val a2 = base.substringAfterLast(" - ")
                    val t2 = base.substringBeforeLast(" - ")
                    if (!artistes.containsKey(premierArtiste(a1).lowercase(Locale.ROOT)) &&
                        artistes.containsKey(premierArtiste(a2).lowercase(Locale.ROOT))
                    ) { artiste = a2; titre = t2 } else { artiste = a1; titre = t1 }
                } else {
                    artiste = "?"; titre = base
                }
            }
            if (titre.isBlank()) titre = base
            val prim = premierArtiste(artiste)
            // Artiste inconnu mais déjà rangé à la main dans un dossier de genre : on respecte ce choix
            val dossierActuel = f.parentFile?.takeIf { it.parentFile?.absolutePath == racine.absolutePath }?.name
            val genreActuel = dossierActuel?.takeIf { it in GENRES && it != "A classer" && it != "_A_VERIFIER" }
            val genre = artistes[prim.lowercase(Locale.ROOT)] ?: artistes[artiste.trim().lowercase(Locale.ROOT)]
                ?: genreActuel ?: genreDe(prim, artiste, f.parent ?: "") ?: "A classer"
            val q = when (ext(f)) { "flac" -> 3; "m4a" -> 2; "mp3" -> 1; else -> 0 }
            sons.add(Son(f, prim, titre, duree, genre, q))
        }

        // Doublons 1 : contenu identique (même taille puis même empreinte)
        val supprimes = HashSet<String>()
        val parTaille = sons.groupBy { it.fichier.length() }.filter { it.value.size > 1 }
        var k = 0
        for ((_, groupe) in parTaille) {
            k++
            progression(k, parTaille.size, "Comparaison des fichiers identiques…")
            val parEmpreinte = groupe.groupBy { try { md5(it.fichier) } catch (e: Exception) { it.fichier.path } }
            for ((_, g) in parEmpreinte) {
                if (g.size < 2) continue
                val tries = g.sortedBy { it.fichier.path.length }
                for (o in tries.drop(1)) {
                    supprimes.add(o.fichier.path)
                    actions.add(Action(Action.Type.SUPPRIMER, o.fichier, null, "Doublon identique de ${tries[0].fichier.name}"))
                }
            }
        }
        // Doublons 2 : même artiste + même titre + même durée (à 4 s) -> on garde la meilleure qualité
        val restants = sons.filter { !supprimes.contains(it.fichier.path) }
        val gardes = ArrayList<Son>()
        for ((_, g) in restants.groupBy { it.cle }) {
            val tries = g.sortedWith(compareByDescending<Son> { it.qualite }.thenByDescending { it.fichier.length() })
            val meilleur = tries[0]
            gardes.add(meilleur)
            for (o in tries.drop(1)) {
                if (kotlin.math.abs(o.duree - meilleur.duree) <= 4000) {
                    actions.add(Action(Action.Type.SUPPRIMER, o.fichier, null, "Doublon de ${meilleur.fichier.name}"))
                } else {
                    gardes.add(o)
                }
            }
        }

        // Rangement par genre
        val pris = HashSet<String>()
        val compte = sortedMapOf<String, Int>()
        for (s in gardes) {
            val dest = libre(File(File(racine, s.genre), s.fichier.name), pris, s.fichier)
            compte[s.genre] = (compte[s.genre] ?: 0) + 1
            if (dest.absolutePath != s.fichier.absolutePath) {
                actions.add(Action(Action.Type.DEPLACER, s.fichier, dest, s.genre))
            }
        }

        ajouterAbimes(abimes, fichiers.size, racine, actions)
        for (v in vides) actions.add(Action(Action.Type.SUPPRIMER, v, null, "Fichier vide (0 octet)"))

        resume.append("🎵 MUSIQUE — ${racine.path}\n")
        resume.append("  ${gardes.size} sons : ")
        resume.append(compte.entries.joinToString(", ") { "${it.key} ${it.value}" }).append('\n')
        val nbDoublons = actions.count { it.type == Action.Type.SUPPRIMER && it.raison.startsWith("Doublon") && it.source.path.startsWith(racine.path) }
        resume.append("  Doublons : $nbDoublons · Abîmés : ${abimes.size} · Vides : ${vides.size}\n")
        val aClasser = gardes.filter { it.genre == "A classer" }
        if (aClasser.isNotEmpty()) {
            resume.append("  A classer (ajoute ces artistes dans « Artistes & genres ») :\n")
            aClasser.map { it.artiste }.distinct().sorted().forEach { resume.append("    • $it\n") }
        }
        resume.append('\n')
    }

    // ------------------------------------------------------------------ PHOTOS / VIDÉOS

    fun analyserPhotos(racines: List<File>, actions: MutableList<Action>, resume: StringBuilder) {
        val regexDate = Regex("(20\\d{2})[-_]?(\\d{2})[-_]?(\\d{2})")
        var total = 0
        var nbDoublons = 0
        var nbVides = 0
        for (racine in racines) {
            val fichiers = lister(racine, { EXT_PHOTO.contains(ext(it)) || EXT_VIDEO.contains(ext(it)) })
            total += fichiers.size
            val pris = HashSet<String>()
            val supprimes = HashSet<String>()
            // doublons : contenu identique
            val parTaille = fichiers.filter { it.length() > 0 }.groupBy { it.length() }.filter { it.value.size > 1 }
            var k = 0
            for ((_, groupe) in parTaille) {
                k++
                progression(k, parTaille.size, "Photos : recherche des doublons…")
                for ((_, g) in groupe.groupBy { try { md5(it) } catch (e: Exception) { it.path } }) {
                    if (g.size < 2) continue
                    // on garde de préférence la copie dont le nom contient la date (IMG_20240316…)
                    val tries = g.sortedWith(compareBy<File>({ if (regexDate.containsMatchIn(it.name)) 0 else 1 }, { it.path.length }))
                    for (o in tries.drop(1)) {
                        supprimes.add(o.path); nbDoublons++
                        actions.add(Action(Action.Type.SUPPRIMER, o, null, "Photo/vidéo en double de ${tries[0].name}"))
                    }
                }
            }
            fichiers.forEachIndexed { i, f ->
                progression(i + 1, fichiers.size, "Photos : ${f.name}")
                if (supprimes.contains(f.path)) return@forEachIndexed
                if (f.length() == 0L) {
                    nbVides++
                    actions.add(Action(Action.Type.SUPPRIMER, f, null, "Fichier vide (0 octet)"))
                    return@forEachIndexed
                }
                val m = regexDate.find(f.name)
                val (annee, mois) = if (m != null && m.groupValues[2].toInt() in 1..12) {
                    m.groupValues[1] to m.groupValues[2].toInt()
                } else {
                    val c = Calendar.getInstance().apply { timeInMillis = f.lastModified() }
                    c.get(Calendar.YEAR).toString() to (c.get(Calendar.MONTH) + 1)
                }
                val dest = libre(File(File(File(racine, annee), MOIS[mois - 1]), f.name), pris, f)
                if (dest.absolutePath != f.absolutePath) {
                    actions.add(Action(Action.Type.DEPLACER, f, dest, "$annee/${MOIS[mois - 1]}"))
                }
            }
        }
        resume.append("📷 PHOTOS & VIDÉOS — ${racines.joinToString { it.path }}\n")
        resume.append("  $total fichiers, rangés par année puis mois\n")
        resume.append("  Doublons : $nbDoublons · Vides : $nbVides\n\n")
    }

    // ------------------------------------------------------------------ DOCUMENTS

    /**
     * Range par type les fichiers posés directement dans [racine].
     * [cible] : où créer les dossiers PDF, Word… (par défaut dans [racine] elle-même).
     */
    fun analyserDocuments(
        racine: File, actions: MutableList<Action>, resume: StringBuilder,
        cible: File = racine, titre: String = "📄 DOCUMENTS"
    ) {
        val nomsTypes = TYPES_DOCS.map { it.first } + "Autres"
        // Fichiers posés à la racine + ceux déjà rangés (pour repérer les doublons)
        val aRanger = (racine.listFiles() ?: emptyArray()).filter { it.isFile && !ignorer(it) }
        val dejaRanges = nomsTypes.flatMap { lister(File(cible, it), { true }) }
        val tous = aRanger + dejaRanges
        val supprimes = HashSet<String>()
        var nbDoublons = 0
        val parTaille = tous.filter { it.length() > 0 }.groupBy { it.length() }.filter { it.value.size > 1 }
        var k = 0
        for ((_, groupe) in parTaille) {
            k++
            progression(k, parTaille.size, "Documents : recherche des doublons…")
            for ((_, g) in groupe.groupBy { try { md5(it) } catch (e: Exception) { it.path } }) {
                if (g.size < 2) continue
                // on garde de préférence celui déjà rangé
                val tries = g.sortedBy { if (dejaRanges.contains(it)) 0 else 1 }
                for (o in tries.drop(1)) {
                    supprimes.add(o.path); nbDoublons++
                    actions.add(Action(Action.Type.SUPPRIMER, o, null, "Document en double de ${tries[0].name}"))
                }
            }
        }
        val pris = HashSet<String>()
        val compte = sortedMapOf<String, Int>()
        aRanger.forEachIndexed { i, f ->
            progression(i + 1, aRanger.size, "Documents : ${f.name}")
            if (supprimes.contains(f.path)) return@forEachIndexed
            if (f.length() == 0L) {
                actions.add(Action(Action.Type.SUPPRIMER, f, null, "Fichier vide (0 octet)"))
                return@forEachIndexed
            }
            val e = ext(f)
            val type = TYPES_DOCS.firstOrNull { it.second.contains(e) }?.first ?: "Autres"
            compte[type] = (compte[type] ?: 0) + 1
            val dest = libre(File(File(cible, type), f.name), pris, f)
            actions.add(Action(Action.Type.DEPLACER, f, dest, type))
        }
        resume.append("$titre — ${racine.path}\n")
        resume.append("  ${aRanger.size} fichiers à ranger : ")
        resume.append(if (compte.isEmpty()) "rien" else compte.entries.joinToString(", ") { "${it.key} ${it.value}" })
        resume.append("\n  Doublons : $nbDoublons\n\n")
    }

    // ------------------------------------------------------------------ COMMUN

    /** Garde-fou : si beaucoup trop de fichiers paraissent abîmés, on ne les supprime pas. */
    private fun ajouterAbimes(abimes: List<File>, total: Int, racine: File, actions: MutableList<Action>) {
        val trop = abimes.size > maxOf(10, (total * 0.05).toInt())
        for (f in abimes) {
            if (trop) {
                actions.add(Action(Action.Type.A_VERIFIER, f, File(File(racine, "_A_VERIFIER"), f.name), "Peut-être abîmé (à vérifier)"))
            } else {
                actions.add(Action(Action.Type.SUPPRIMER, f, null, "Fichier abîmé ou incomplet"))
            }
        }
    }

    /** Exécute le plan. Renvoie la liste des chemins touchés (pour mettre à jour la galerie). */
    fun appliquer(plan: Plan): Pair<List<String>, List<String>> {
        val touches = ArrayList<String>()
        val erreurs = ArrayList<String>()
        plan.actions.forEachIndexed { i, a ->
            progression(i + 1, plan.actions.size, "Application : ${a.source.name}")
            try {
                when (a.type) {
                    Action.Type.SUPPRIMER -> {
                        if (a.source.delete()) touches.add(a.source.path)
                        val lrc = File(a.source.parentFile, a.source.nameWithoutExtension + ".lrc")
                        if (lrc.exists() && EXT_AUDIO.contains(ext(a.source))) lrc.delete()
                    }
                    Action.Type.DEPLACER, Action.Type.A_VERIFIER -> {
                        val d = a.destination ?: return@forEachIndexed
                        d.parentFile?.mkdirs()
                        if (!a.source.renameTo(d)) {
                            a.source.copyTo(d, overwrite = false)
                            a.source.delete()
                        }
                        touches.add(a.source.path); touches.add(d.path)
                        val lrc = File(a.source.parentFile, a.source.nameWithoutExtension + ".lrc")
                        if (lrc.exists()) lrc.renameTo(File(d.parentFile, d.nameWithoutExtension + ".lrc"))
                    }
                }
            } catch (e: Exception) {
                erreurs.add("${a.source.name} : ${e.message}")
            }
        }
        // Ménage : miniatures, paroles orphelines, dossiers vides
        for (r in plan.racines) {
            File(r, ".thumbnails").let { if (it.isDirectory) it.deleteRecursively() }
            nettoyer(r, r)
        }
        return touches to erreurs
    }

    private fun nettoyer(d: File, racine: File) {
        val enfants = d.listFiles() ?: return
        for (e in enfants) {
            if (e.isDirectory && !e.name.startsWith(".") && e.name != "Android") nettoyer(e, racine)
        }
        // paroles .lrc sans chanson à côté
        (d.listFiles() ?: emptyArray()).filter { it.isFile && it.extension.equals("lrc", true) }.forEach { lrc ->
            val soeurs = d.listFiles()?.any { it != lrc && it.nameWithoutExtension == lrc.nameWithoutExtension } ?: false
            if (!soeurs) lrc.delete()
        }
        if (d != racine && (d.listFiles()?.isEmpty() == true)) d.delete()
    }

    // ------------------------------------------------------------------ DOUBLONS (onglet dédié)

    /**
     * Cherche les doublons dans [racines] sans rien modifier.
     * 1) contenu identique (taille puis empreinte) pour tous les fichiers ;
     * 2) pour les sons : même artiste + même titre + même durée (à 4 s), qualités différentes.
     */
    fun chercherDoublons(racines: List<File>): List<GroupeDoublons> {
        val regexDate = Regex("(20\\d{2})[-_]?(\\d{2})[-_]?(\\d{2})")
        val tous = racines.filter { it.isDirectory }.flatMap { r -> lister(r, { it.length() > 0 }) }.distinctBy { it.absolutePath }
        val groupes = ArrayList<GroupeDoublons>()
        val dejaPris = HashSet<String>()
        val parTaille = tous.groupBy { it.length() }.filter { it.value.size > 1 }
        var k = 0
        for ((_, g) in parTaille) {
            k++
            progression(k, parTaille.size, "Comparaison des fichiers…")
            for ((_, memes) in g.groupBy { try { md5(it) } catch (e: Exception) { it.path } }) {
                if (memes.size < 2) continue
                val tries = memes.sortedWith(compareBy<File>(
                    { if (GENRES.contains(it.parentFile?.name) || TYPES_DOCS.any { t -> t.first == it.parentFile?.name } || it.parentFile?.name?.matches(Regex("\\d{2}-.*")) == true) 0 else 1 },
                    { if (regexDate.containsMatchIn(it.name)) 0 else 1 },
                    { it.path.length }))
                tries.drop(1).forEach { dejaPris.add(it.absolutePath) } // la copie gardée reste comparable en qualité
                groupes.add(GroupeDoublons(tries, 0, "Contenu identique"))
            }
        }
        // sons de qualités différentes
        val sons = tous.filter { EXT_AUDIO.contains(ext(it)) && !dejaPris.contains(it.absolutePath) }
        data class Info(val f: File, val cle: String, val duree: Long, val q: Int)
        val infos = ArrayList<Info>()
        sons.forEachIndexed { i, f ->
            progression(i + 1, sons.size, "Lecture des sons : ${f.name}")
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(f.absolutePath)
                var a = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: ""
                var t = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: ""
                val d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val b = f.nameWithoutExtension
                if (a.isBlank() && b.contains(" - ")) {
                    a = b.substringBefore(" - "); t = b.substringAfter(" - ")
                    val a2 = b.substringAfterLast(" - ")
                    if (!artistes.containsKey(premierArtiste(a).lowercase(Locale.ROOT)) && artistes.containsKey(premierArtiste(a2).lowercase(Locale.ROOT))) {
                        a = a2; t = b.substringBeforeLast(" - ")
                    }
                }
                if (t.isBlank()) t = b
                val q = when (ext(f)) { "flac" -> 3; "m4a" -> 2; "mp3" -> 1; else -> 0 }
                if (d > 0) infos.add(Info(f, normaliser(premierArtiste(a)) + "|" + normaliser(t), d, q))
            } catch (_: Exception) {
            } finally {
                try { mmr.release() } catch (_: Exception) {}
            }
        }
        for ((_, g) in infos.groupBy { it.cle }) {
            if (g.size < 2) continue
            val tries = g.sortedWith(compareByDescending<Info> { it.q }.thenByDescending { it.f.length() })
            val proches = tries.filter { kotlin.math.abs(it.duree - tries[0].duree) <= 4000 }
            if (proches.size < 2) continue
            // si l'une de ces copies est déjà dans un groupe « identique », on fusionne les deux groupes
            val existant = groupes.indexOfFirst { gr -> gr.fichiers.any { x -> proches.any { it.f.absolutePath == x.absolutePath } } }
            if (existant >= 0) {
                val tous2 = (proches.map { it.f } + groupes[existant].fichiers).distinctBy { it.absolutePath }
                val q = { f: File -> when (ext(f)) { "flac" -> 3; "m4a" -> 2; "mp3" -> 1; else -> 0 } }
                val tries2 = tous2.sortedWith(compareByDescending<File> { q(it) }.thenBy { if (GENRES.contains(it.parentFile?.name)) 0 else 1 }.thenByDescending { it.length() })
                groupes[existant] = GroupeDoublons(tries2, 0, "Même son, qualité différente")
            } else {
                groupes.add(GroupeDoublons(proches.map { it.f }, 0, "Même son, qualité différente"))
            }
        }
        return groupes
    }
}
