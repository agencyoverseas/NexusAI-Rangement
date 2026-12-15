package fr.nexusai.rangement

import android.content.Context
import android.os.Environment
import java.io.File

/** Un fichier (ou dossier) que le nettoyage propose d'enlever. */
class ElemNettoyage(val chemin: String, val taille: Long, val dossier: Boolean = false)

/** Une catégorie du nettoyage (caches, fichiers vides, WhatsApp photos…). */
class CatNettoyage(val id: String, val titre: String, val detail: String, val groupe: String) {
    var elements: List<ElemNettoyage> = emptyList()
    var taille = 0L
    var note = ""
}

object Nettoyage {
    const val TEL = "tel"
    const val MSG = "msg"

    private val racine: File get() = Environment.getExternalStorageDirectory()
    private val media: String get() = "${racine.path}/Android/media"

    /** Catégories proposées (id, titre, détail, groupe). */
    fun categories(): List<CatNettoyage> = listOf(
        CatNettoyage("caches", t("Caches de toutes les applis", "All app caches"), t("Se recréent tout seuls", "Rebuilt automatically"), TEL),
        CatNettoyage("vides", t("Fichiers à 0 octet et dossiers vides", "0-byte files and empty folders"), "", TEL),
        CatNettoyage("restes", t("Restes d'applis désinstallées", "Leftovers of uninstalled apps"), "Android/data, obb, media", TEL),
        CatNettoyage("apk", t("APK déjà installés", "Already installed APKs"), t("Fichiers d'installation", "Installer files"), TEL),
        CatNettoyage("logs", t("Journaux .log et .tmp", ".log and .tmp files"), t("Fichiers temporaires", "Temporary files"), TEL),
        CatNettoyage("miniatures", t("Miniatures (.thumbnails)", "Thumbnails (.thumbnails)"), t("Se recréent toutes seules", "Rebuilt automatically"), TEL),
        CatNettoyage("wa_img", "WhatsApp · " + t("photos reçues", "received photos"), "", MSG),
        CatNettoyage("wa_vid", "WhatsApp · " + t("vidéos", "videos"), "", MSG),
        CatNettoyage("wa_voix", "WhatsApp · " + t("notes vocales", "voice notes"), "", MSG),
        CatNettoyage("wa_stick", "WhatsApp · stickers", "", MSG),
        CatNettoyage("wa_statuts", "WhatsApp · " + t("statuts vus", "viewed statuses"), "", MSG),
        CatNettoyage("wa_docs", "WhatsApp · documents", "", MSG),
        CatNettoyage("telegram", "Telegram · " + t("médias en cache", "cached media"), "", MSG),
        CatNettoyage("snap", "Snapchat · cache", "", MSG)
    )

    /** Coché par défaut (les médias perso ne le sont pas). */
    val PAR_DEFAUT = setOf("caches", "vides", "restes", "apk", "logs", "miniatures", "wa_statuts", "wa_stick", "telegram", "snap")

    private fun dossiersWhatsApp(sous: String): List<File> = listOf(
        File("$media/com.whatsapp/WhatsApp/Media/$sous"), File("$media/com.whatsapp.w4b/WhatsApp Business/Media/${sous.replace("WhatsApp", "WhatsApp Business")}"),
        File(racine, "WhatsApp/Media/$sous")
    ).filter { it.isDirectory }

    private fun fichiersDe(dossiers: List<File>, filtre: (File) -> Boolean = { true }): List<ElemNettoyage> {
        val res = ArrayList<ElemNettoyage>()
        for (d in dossiers) d.walkTopDown().filter { it.isFile && !it.name.startsWith(".nomedia") && filtre(it) }.forEach {
            res.add(ElemNettoyage(it.absolutePath, it.length()))
        }
        return res
    }

    /** Taille d'un dossier protégé (Android/data…) via Shizuku, en octets. */
    private fun duShell(chemin: String): Long =
        Shell.exec("du -sk ${Shell.q(chemin)} 2>/dev/null | cut -f1", 60).sortie.trim().toLongOrNull()?.times(1024) ?: 0L

    /** Parcourt le téléphone et remplit chaque catégorie demandée. Ne modifie rien. */
    @Suppress("DEPRECATION")
    fun analyser(ctx: Context, ids: Set<String>): List<CatNettoyage> {
        val cats = categories().filter { it.id in ids }
        val pm = ctx.packageManager
        val installes = pm.getInstalledPackages(0).associate { it.packageName to it.longVersionCode }
        cats.forEachIndexed { i, c ->
            Travail.point(i, cats.size, c.titre)
            when (c.id) {
                "caches" -> {
                    val liste = if (Applis.cache.isNotEmpty()) Applis.cache else try { Applis.charger(ctx, avecRam = false) } catch (e: Exception) { emptyList() }
                    c.taille = liste.sumOf { it.tailleCache }
                    c.elements = liste.filter { it.tailleCache > 0 }.sortedByDescending { it.tailleCache }.map { ElemNettoyage(it.nom, it.tailleCache) }
                    c.note = if (Shell.actif()) t("${c.elements.size} applis · en 1 appui", "${c.elements.size} apps · one tap")
                    else t("Shizuku requis pour tout vider d'un coup", "Shizuku needed to clear all at once")
                }
                "vides" -> {
                    val res = ArrayList<ElemNettoyage>()
                    fun parcours(d: File, prof: Int) {
                        val enfants = d.listFiles() ?: return
                        for (e in enfants) {
                            if (e.name == "Android" && prof == 0) continue
                            if (e.name.startsWith(".")) continue
                            if (e.absolutePath.startsWith(Corbeille.dossierNexus.absolutePath)) continue
                            if (e.isDirectory) {
                                if (prof < 14) parcours(e, prof + 1)
                                if (e.listFiles()?.isEmpty() == true) res.add(ElemNettoyage(e.absolutePath, 0, true))
                            } else if (e.length() == 0L && !e.name.startsWith(".")) res.add(ElemNettoyage(e.absolutePath, 0))
                        }
                        Travail.point(i, cats.size, d.path)
                    }
                    parcours(racine, 0)
                    c.elements = res
                    val nf = res.count { !it.dossier }; val nd = res.count { it.dossier }
                    c.note = t("$nf fichiers, $nd dossiers", "$nf files, $nd folders")
                }
                "restes" -> {
                    val res = ArrayList<ElemNettoyage>()
                    // Android/media est lisible directement
                    File(media).listFiles()?.filter { it.isDirectory && it.name !in installes }?.forEach {
                        res.add(ElemNettoyage(it.absolutePath, it.walkTopDown().filter { f -> f.isFile }.sumOf { f -> f.length() }, true))
                    }
                    if (Shell.actif()) {
                        for (zone in listOf("data", "obb")) {
                            val noms = Shell.exec("ls /sdcard/Android/$zone 2>/dev/null").sortie.lines().map { it.trim() }.filter { it.contains('.') }
                            for (n in noms) {
                                if (n in installes || n == ctx.packageName) continue
                                Travail.point(i, cats.size, "Android/$zone/$n")
                                res.add(ElemNettoyage("${racine.path}/Android/$zone/$n", duShell("/sdcard/Android/$zone/$n"), true))
                            }
                        }
                        c.note = t("${res.size} dossiers orphelins", "${res.size} orphan folders")
                    } else c.note = t("Android/data et obb : Shizuku requis", "Android/data and obb: Shizuku needed")
                    c.elements = res
                }
                "apk" -> {
                    val res = ArrayList<ElemNettoyage>()
                    racine.walkTopDown().onEnter { !it.name.startsWith(".") && it.name != "Android" || it == racine }
                        .filter { it.isFile && it.extension.lowercase() in setOf("apk", "apks", "xapk") }
                        .forEach { f ->
                            if (f.absolutePath.startsWith(Corbeille.dossierNexus.absolutePath)) return@forEach
                            val info = if (f.extension.equals("apk", true)) try { pm.getPackageArchiveInfo(f.path, 0) } catch (e: Exception) { null } else null
                            val v = info?.let { installes[it.packageName] }
                            if (info != null && v != null && v >= info.longVersionCode) res.add(ElemNettoyage(f.absolutePath, f.length()))
                        }
                    c.elements = res
                    c.note = t("${res.size} fichiers d'installation", "${res.size} installer files")
                }
                "logs" -> {
                    c.elements = racine.walkTopDown().onEnter { (!it.name.startsWith(".") && it.name != "Android") || it == racine }
                        .filter { it.isFile && it.extension.lowercase() in setOf("log", "tmp", "temp") && !it.absolutePath.startsWith(Corbeille.dossierNexus.absolutePath) }
                        .map { ElemNettoyage(it.absolutePath, it.length()) }.toList()
                    c.note = t("${c.elements.size} fichiers", "${c.elements.size} files")
                }
                "miniatures" -> {
                    c.elements = racine.walkTopDown().maxDepth(4).onEnter { it == racine || it.name != "Android" }
                        .filter { it.isDirectory && it.name == ".thumbnails" }
                        .map { d -> ElemNettoyage(d.absolutePath, d.walkTopDown().filter { it.isFile }.sumOf { it.length() }, true) }.toList()
                }
                "wa_img" -> c.elements = fichiersDe(dossiersWhatsApp("WhatsApp Images"))
                "wa_vid" -> c.elements = fichiersDe(dossiersWhatsApp("WhatsApp Video"))
                "wa_voix" -> c.elements = fichiersDe(dossiersWhatsApp("WhatsApp Voice Notes"))
                "wa_stick" -> c.elements = fichiersDe(dossiersWhatsApp("WhatsApp Stickers"))
                "wa_docs" -> c.elements = fichiersDe(dossiersWhatsApp("WhatsApp Documents"))
                "wa_statuts" -> c.elements = fichiersDe(dossiersWhatsApp(".Statuses"))
                "telegram" -> {
                    val res = ArrayList(fichiersDe(listOf(File(racine, "Telegram"), File(racine, "Pictures/Telegram"), File(racine, "Movies/Telegram")).filter { it.isDirectory }))
                    if (Shell.actif()) {
                        val d = "${racine.path}/Android/data/org.telegram.messenger/cache"
                        val tt = duShell(d); if (tt > 0) res.add(ElemNettoyage(d, tt, true))
                    }
                    c.elements = res
                }
                "snap" -> {
                    val res = ArrayList<ElemNettoyage>()
                    if (Shell.actif()) {
                        val d = "${racine.path}/Android/data/com.snapchat.android/cache"
                        val tt = duShell(d); if (tt > 0) res.add(ElemNettoyage(d, tt, true))
                    } else c.note = t("Shizuku requis", "Shizuku needed")
                    c.elements = res
                }
            }
            if (c.id != "caches") c.taille = c.elements.sumOf { it.taille }
            if (c.note.isEmpty()) c.note = t("${c.elements.size} éléments", "${c.elements.size} items")
        }
        Prefs.dernierNettoyable = cats.sumOf { it.taille }
        return cats
    }

    /** Applique : caches vidés, le reste part dans « À supprimer ». Renvoie (octets, éléments). */
    fun appliquer(ctx: Context, cats: List<CatNettoyage>): Pair<Long, Int> {
        var octets = 0L
        var n = 0
        val tous = cats.sumOf { if (it.id == "caches") 1 else it.elements.size }
        var k = 0
        for (c in cats) {
            if (c.id == "caches") {
                Travail.point(k++, tous, c.titre)
                if (Applis.viderTousLesCaches()) { octets += c.taille; n += c.elements.size; Prefs.ajouterLibere(c.taille) }
                continue
            }
            // les dossiers vides les plus profonds d'abord
            val elems = if (c.id == "vides") c.elements.sortedByDescending { it.chemin.length } else c.elements
            for (e in elems) {
                Travail.point(k++, tous, File(e.chemin).name)
                val f = File(e.chemin)
                if (c.id == "vides" && e.dossier) { if (f.delete()) n++; continue }
                val t = Corbeille.envoyer(f, c.titre, Corbeille.NETTOYAGE, e.taille, e.dossier)
                if (t > 0 || (e.taille == 0L && !f.exists())) { octets += t; n++ }
            }
        }
        return octets to n
    }

    /** Estimation rapide pour l'accueil et le rappel hebdo (sans parcours complet). */
    fun estimationRapide(ctx: Context): Long {
        var o = 0L
        try { o += Applis.cache.sumOf { it.tailleCache } } catch (_: Exception) {}
        for (s in listOf(".Statuses", "WhatsApp Stickers")) dossiersWhatsApp(s).forEach { d -> o += d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
        return o
    }

    fun ouvrirStockageAndroid(ctx: Context) {
        try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

}
