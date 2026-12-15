package fr.nexusai.rangement

import android.app.AlertDialog
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EtatFichiers {
    var dossier: File? = null
    val selection = LinkedHashSet<String>()
    var tri = "nom"
    var recherche = ""
    var resultats: List<File>? = null
    var cachesVisibles = false
}

// ====================================================================== EXPLORATEUR

fun MainActivity.ecranFichiers() {
    val col = page()
    entete(col, t("Fichiers", "Files"), t("Range, déplace, supprime, cherche", "Sort, move, delete, search"))
    if (Travail.actif) { blocTravail(col); return }

    // outils
    val outils = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    listOf(
        Triple("◉", t("Ranger", "Sort"), { ouvrir(MainActivity.Onglet.RANGER) }),
        Triple("?", t("À classer", "To sort"), { sous { ecranAClasser() } }),
        Triple("▤", t("Gros fichiers", "Big files"), { sous { ecranGrosFichiers() } }),
        Triple("▣", t("Captures", "Screenshots"), { sous { ecranCaptures() } }),
        Triple("⇲", t("Compresser", "Compress"), { sous { ecranCompresser() } }),
        Triple("◧", t("Carte stockage", "Storage map"), { sous { ecranCarteStockage() } })
    ).chunked(3).forEach { rang ->
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rang.forEachIndexed { i, (ic, nom, clic) ->
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(6), dp(12), dp(6), dp(12)); background = cadre(Couleurs.CARTE, 14, Couleurs.BORD)
                setOnClickListener { clic() }
            }
            b.addView(texte(ic, 18f, Couleurs.ROSE, gras = true).apply { gravity = Gravity.CENTER })
            b.addView(texte(nom, 12f, Couleurs.TEXTE).apply { gravity = Gravity.CENTER; maxLines = 1 })
            l.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(8) })
        }
        outils.addView(l, lp().apply { bottomMargin = dp(8) })
    }
    col.addView(outils, lp().apply { bottomMargin = dp(6) })

    // recherche globale
    val zone = EditText(this).apply {
        hint = t("Chercher un fichier dans tout le téléphone", "Search a file on the whole phone"); setHintTextColor(Couleurs.GRIS)
        setTextColor(Couleurs.TEXTE); textSize = 14f; setSingleLine(); setText(EtatFichiers.recherche)
        background = cadre(Couleurs.CARTE, 14, Couleurs.BORD); setPadding(dp(14), dp(12), dp(14), dp(12))
        setOnEditorActionListener { v, _, _ -> rechercher(v.text.toString()); true }
    }
    col.addView(zone, lp().apply { bottomMargin = dp(10) })
    EtatFichiers.resultats?.let { res ->
        val c = carte(col)
        val h = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        h.addView(texte(t("${res.size} résultats pour « ${EtatFichiers.recherche} »", "${res.size} results for \"${EtatFichiers.recherche}\""), 14f, Couleurs.TEXTE, gras = true), poids())
        h.addView(texte("✕", 16f, Couleurs.GRIS).apply { setOnClickListener { EtatFichiers.resultats = null; EtatFichiers.recherche = ""; ecranFichiers() } })
        c.addView(h)
        res.take(200).forEach { ligneSelectionnable(c, it) }
        barreSelection(col)
        return
    }

    val racine = stockage
    val d = EtatFichiers.dossier?.takeIf { it.isDirectory } ?: racine
    EtatFichiers.dossier = d

    // fil d'Ariane
    val fil = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    if (d != racine) fil.addView(texte("‹", 22f, Couleurs.TEXTE, gras = true).apply {
        setPadding(dp(4), 0, dp(12), 0); contentDescription = t("Dossier parent", "Parent folder")
        setOnClickListener { EtatFichiers.dossier = d.parentFile; EtatFichiers.selection.clear(); ecranFichiers() }
    })
    fil.addView(texte(if (d == racine) t("Mémoire interne", "Internal storage") else d.path.removePrefix(racine.path), 13.5f, Couleurs.LILAS, gras = true).apply {
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START
    }, poids())
    fil.addView(texte("⋯", 18f, Couleurs.TEXTE).apply {
        setPadding(dp(12), 0, dp(4), 0)
        setOnClickListener { menuDossier(d) }
    })
    col.addView(fil, lp().apply { bottomMargin = dp(8) })
    puces(col, listOf("nom" to t("Nom", "Name"), "taille" to t("Taille", "Size"), "date" to t("Date", "Date"), "type" to "Type"), EtatFichiers.tri) { EtatFichiers.tri = it; ecranFichiers() }

    var enfants = (d.listFiles() ?: emptyArray()).filter { EtatFichiers.cachesVisibles || !it.name.startsWith(".") }
    enfants = when (EtatFichiers.tri) {
        "taille" -> enfants.sortedWith(compareBy<File> { !it.isDirectory }.thenByDescending { if (it.isDirectory) 0L else it.length() })
        "date" -> enfants.sortedWith(compareBy<File> { !it.isDirectory }.thenByDescending { it.lastModified() })
        "type" -> enfants.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.extension.lowercase(Locale.ROOT) }.thenBy { it.name.lowercase(Locale.ROOT) })
        else -> enfants.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }
    val c = carte(col)
    if (enfants.isEmpty()) c.addView(texte(t("Dossier vide", "Empty folder"), 14f, Couleurs.GRIS))
    enfants.take(500).forEach { ligneSelectionnable(c, it) }
    if (enfants.size > 500) c.addView(texte(t("… ${enfants.size - 500} autres (trie ou cherche)", "… ${enfants.size - 500} more"), 12f, Couleurs.GRIS))
    barreSelection(col)
}

fun MainActivity.ligneSelectionnable(parent: LinearLayout, f: File) {
    val sel = EtatFichiers.selection.contains(f.path)
    val l = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(7), dp(4), dp(7)); minimumHeight = dp(54)
        if (sel) background = cadre(0xFF22102A.toInt(), 10)
        setOnClickListener {
            if (EtatFichiers.selection.isNotEmpty()) { basculer(f) }
            else if (f.isDirectory) { EtatFichiers.dossier = f; EtatFichiers.resultats = null; ecranFichiers() }
            else ouvrirFichier(f)
        }
        setOnLongClickListener { basculer(f); true }
    }
    l.addView(texte(if (sel) "✓" else "", 13f, android.graphics.Color.WHITE, gras = true).apply {
        gravity = Gravity.CENTER
        background = if (sel) cadre(Couleurs.MAGENTA, 7) else cadre(android.graphics.Color.TRANSPARENT, 7, 0xFF4A4A54.toInt())
        setOnClickListener { basculer(f) }
    }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(10) })
    l.addView(apercu(f), LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(10) })
    val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    tx.addView(texte(f.name, 13.5f, Couleurs.TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
    val date = SimpleDateFormat("dd/MM/yy", Locale.FRANCE).format(Date(f.lastModified()))
    tx.addView(texte(if (f.isDirectory) t("${f.list()?.size ?: 0} éléments · $date", "${f.list()?.size ?: 0} items · $date") else "${Donnees.taille(f.length())} · $date", 11.5f, Couleurs.GRIS))
    l.addView(tx, poids())
    l.addView(texte("⋮", 18f, Couleurs.GRIS).apply {
        gravity = Gravity.CENTER; contentDescription = t("Actions", "Actions")
        setOnClickListener { actionsFichiers(listOf(f)) }
    }, LinearLayout.LayoutParams(dp(40), dp(44)))
    parent.addView(l)
}

fun MainActivity.basculer(f: File) {
    if (!EtatFichiers.selection.remove(f.path)) EtatFichiers.selection.add(f.path)
    rafraichir()
}

/** Barre d'actions de la sélection multiple. */
fun MainActivity.barreSelection(col: LinearLayout) {
    val sel = EtatFichiers.selection.map { File(it) }.filter { it.exists() }
    if (sel.isEmpty()) return
    val c = carte(col, vedette = true)
    val h = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    h.addView(texte(t("${sel.size} sélectionnés · ${Donnees.taille(sel.sumOf { if (it.isFile) it.length() else 0L })}", "${sel.size} selected"), 14f, Couleurs.TEXTE, gras = true), poids())
    h.addView(texte(t("Tout désélectionner", "Clear"), 12.5f, Couleurs.GRIS).apply { setOnClickListener { EtatFichiers.selection.clear(); rafraichir() } })
    c.addView(h)
    deuxBoutons(c, pilule(t("Actions…", "Actions…")) { actionsFichiers(sel) }, boutonContour(t("À supprimer", "Delete")) { supprimerFichiers(sel) })
}

fun MainActivity.menuDossier(d: File) {
    val opts = arrayOf(t("Nouveau dossier", "New folder"), t("Tout sélectionner", "Select all"),
        if (EtatFichiers.cachesVisibles) t("Masquer les fichiers cachés", "Hide hidden files") else t("Afficher les fichiers cachés", "Show hidden files"),
        t("Exclure ce dossier des analyses", "Exclude this folder from scans"))
    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setItems(opts) { _, i ->
        when (i) {
            0 -> saisir(t("Nom du dossier", "Folder name"), "") { n -> if (n.isNotBlank()) File(d, n.trim()).mkdirs(); rafraichir() }
            1 -> { (d.listFiles() ?: emptyArray()).filter { EtatFichiers.cachesVisibles || !it.name.startsWith(".") }.forEach { EtatFichiers.selection.add(it.path) }; rafraichir() }
            2 -> { EtatFichiers.cachesVisibles = !EtatFichiers.cachesVisibles; rafraichir() }
            3 -> { donnees.ajouterExclu(d.absolutePath); toast(t("Dossier exclu", "Folder excluded")) }
        }
    }.show()
}

fun MainActivity.actionsFichiers(fichiers: List<File>) {
    if (fichiers.isEmpty()) return
    val un = fichiers.size == 1
    val f0 = fichiers[0]
    val opts = ArrayList<Pair<String, () -> Unit>>()
    if (un && f0.isFile) opts.add(t("Ouvrir", "Open") to { ouvrirFichier(f0) })
    if (fichiers.all { it.isFile }) opts.add(t("Partager", "Share") to { partager(fichiers) })
    if (un && f0.isFile && f0.extension.equals("apk", true)) opts.add(t("Installer avec NexusAI", "Install with NexusAI") to {
        if (!packageManager.canRequestPackageInstalls()) {
            toast(t("Autorise « Installer des applis inconnues » pour NexusAI, puis réessaie.", "Allow \"Install unknown apps\" for NexusAI, then try again."))
            startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
        } else {
            toast(t("Préparation de l'installation…", "Preparing install…"))
            Thread { Applis.installerApk(this, f0) }.start()
        }
    })
    opts.add(t("Déplacer vers…", "Move to…") to { choisirDestination(fichiers, deplacer = true) })
    opts.add(t("Copier vers…", "Copy to…") to { choisirDestination(fichiers, deplacer = false) })
    if (un) opts.add(t("Renommer", "Rename") to {
        saisir(t("Nouveau nom", "New name"), f0.name) { n ->
            val nn = n.trim()
            if (nn.isEmpty() || nn.contains('/')) return@saisir
            val dest = File(f0.parentFile, nn)
            if (dest.exists()) toast(t("Ce nom existe déjà", "This name already exists"))
            else if (f0.renameTo(dest)) { scanner(listOf(f0.path, dest.path)); rafraichir() } else toast(t("Renommage impossible", "Rename failed"))
        }
    })
    if (fichiers.all { it.isFile }) opts.add(t("Mettre au coffre-fort (PIN)", "Move to safe (PIN)") to {
        if (Prefs.pinCoffre.isEmpty()) toast(t("Crée d'abord ton code dans Plus › Coffre-fort.", "Set your PIN first in More › Safe."))
        else {
            var n = 0; fichiers.forEach { if (Outils.mettreAuCoffre(it)) n++ }
            scanner(fichiers.map { it.path }); EtatFichiers.selection.clear(); toast(t("$n fichiers au coffre-fort", "$n files in the safe")); rafraichir()
        }
    })
    opts.add(t("Envoyer dans « À supprimer »", "Send to recycle bin") to { supprimerFichiers(fichiers) })
    if (un) opts.add(t("Détails", "Details") to {
        val det = "${f0.path}\n\n" + (if (f0.isFile) Donnees.taille(f0.length()) else t("${f0.list()?.size ?: 0} éléments", "${f0.list()?.size ?: 0} items")) +
            "\n" + SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(f0.lastModified())) + "\n" + mime(f0)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(f0.name).setMessage(det).setPositiveButton("OK", null).show()
    })
    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(if (un) f0.name else t("${fichiers.size} éléments", "${fichiers.size} items"))
        .setItems(opts.map { it.first }.toTypedArray()) { _, i -> opts[i].second() }
        .show()
}

fun MainActivity.supprimerFichiers(fichiers: List<File>) {
    confirmer(t("Envoyer dans « À supprimer » ?", "Send to recycle bin?"),
        t("${fichiers.size} éléments. Tu pourras les restaurer à leur place tant que la corbeille n'est pas vidée.", "${fichiers.size} items. You can restore them until the bin is emptied.")) {
        Travail.lancer(this, t("Envoi dans « À supprimer »", "Moving to recycle bin"), {
            var n = 0
            fichiers.forEachIndexed { i, f -> Travail.point(i + 1, fichiers.size, f.name); Corbeille.envoyer(f, t("Supprimé à la main", "Deleted manually"), Corbeille.MANUEL); if (!f.exists()) n++ }
            scanner(fichiers.map { it.path })
            n
        }, { n -> EtatFichiers.selection.clear(); toast(t("$n éléments dans « À supprimer »", "$n items in the recycle bin")); etat = null; rafraichir() })
        rafraichir()
    }
}

/** Destination : raccourcis + carte SD + « autre dossier ». */
fun MainActivity.choisirDestination(fichiers: List<File>, deplacer: Boolean) {
    val raccourcis = ArrayList<Pair<String, File>>()
    listOf("Download", "Documents", "Music", "Pictures", "Movies", "DCIM").forEach { raccourcis.add(it to File(stockage, it)) }
    Outils.volumesExternes(this).forEach { raccourcis.add(t("Carte SD / clé : ", "SD card / USB: ") + it.name to it) }
    val noms = raccourcis.map { it.first } + t("Autre dossier…", "Other folder…")
    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(if (deplacer) t("Déplacer vers", "Move to") else t("Copier vers", "Copy to"))
        .setItems(noms.toTypedArray()) { _, i ->
            if (i < raccourcis.size) transferer(fichiers, raccourcis[i].second, deplacer)
            else { surDestination = { d -> transferer(fichiers, d, deplacer) }; choisirDossier(MainActivity.CODE_DEST) }
        }.show()
}

fun MainActivity.transferer(fichiers: List<File>, dest: File, deplacer: Boolean) {
    Travail.lancer(this, if (deplacer) t("Déplacement", "Moving") else t("Copie", "Copying"), {
        dest.mkdirs()
        var n = 0
        val chemins = ArrayList<String>()
        fichiers.forEachIndexed { i, f ->
            Travail.point(i + 1, fichiers.size, f.name)
            val ok = if (deplacer) Outils.deplacerVers(f, dest) else Outils.copierVers(f, dest)
            if (ok) { n++; chemins.add(f.path); chemins.add(File(dest, f.name).path) }
        }
        scanner(chemins)
        n
    }, { n ->
        EtatFichiers.selection.clear()
        toast(t("$n éléments ${if (deplacer) "déplacés" else "copiés"} vers ${dest.name}", "$n items ${if (deplacer) "moved" else "copied"} to ${dest.name}"))
        rafraichir()
    }, { ex -> toast(t("Erreur : ", "Error: ") + ex.message); rafraichir() })
    rafraichir()
}

fun MainActivity.rechercher(q: String) {
    val mot = q.trim()
    EtatFichiers.recherche = mot
    if (mot.length < 2) { EtatFichiers.resultats = null; rafraichir(); return }
    Travail.lancer(this, t("Recherche", "Search"), {
        val res = ArrayList<File>()
        var vus = 0
        fun parcours(d: File, prof: Int) {
            for (e in d.listFiles() ?: return) {
                if (e.name.startsWith(".") || (e.name == "Android" && prof == 0)) continue
                if (++vus % 300 == 0) Travail.point(vus, 0, e.parentFile?.name ?: "")
                if (e.name.contains(mot, true)) res.add(e)
                if (e.isDirectory && prof < 14) parcours(e, prof + 1)
                if (res.size >= 1000) return
            }
        }
        parcours(stockage, 0)
        res.sortedByDescending { it.lastModified() }
    }, { r -> EtatFichiers.resultats = r ?: emptyList(); rafraichir() })
    rafraichir()
}

// ====================================================================== OUTILS FICHIERS

fun MainActivity.ecranCaptures() {
    val col = page()
    entete(col, t("Captures d'écran", "Screenshots"), t("Classées par appli et par mois", "Sorted by app and month"), retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val l = Outils.captures().filter { it.isDirectory }.flatMap { d -> d.walkTopDown().filter { it.isFile && Rangeur.EXT_PHOTO.contains(it.extension.lowercase(Locale.ROOT)) }.toList() }
    val parApp = l.groupBy { Outils.appDeCapture(it) }.toList().sortedByDescending { it.second.size }
    val v = carte(col, vedette = true)
    v.addView(texte(t("${l.size} captures · ${Donnees.taille(l.sumOf { it.length() })}", "${l.size} screenshots · ${Donnees.taille(l.sumOf { it.length() })}"), 16f, Couleurs.TEXTE, gras = true))
    parApp.take(12).forEach { (app, f) -> v.addView(texte("$app : ${f.size}", 13f, 0xFFC9C9D1.toInt())) }
    boutonPlein(col, t("Ranger par appli (Screenshots/Appli/Mois)", "Sort by app (Screenshots/App/Month)")) {
        Travail.lancer(this, t("Rangement des captures", "Sorting screenshots"), { Outils.rangerCaptures() }, { n -> toast(t("${n ?: 0} captures rangées", "${n ?: 0} screenshots sorted")); rafraichir() })
        rafraichir()
    }
    col.addView(boutonContour(t("Voir les captures floues / en double", "See blurry / duplicate screenshots")) { EtatNettoyer.ongletDoublons = Doublons.FLOUES; sous { ecranDoublons() } })
}

fun MainActivity.ecranCompresser() {
    val col = page()
    entete(col, pro(t("Compresser", "Compress")), t("Photos et vidéos lourdes, sans perte visible", "Heavy photos and videos, no visible loss"), retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val l = Outils.aCompresser()
    if (l.isEmpty()) { carte(col).addView(texte(t("Rien de lourd à compresser.", "Nothing heavy to compress."), 14f, Couleurs.TEXTE)); return }
    val photos = l.filter { Rangeur.EXT_PHOTO.contains(it.extension.lowercase(Locale.ROOT)) }
    val videos = l.filter { Rangeur.EXT_VIDEO.contains(it.extension.lowercase(Locale.ROOT)) }
    val v = carte(col, vedette = true)
    v.addView(texte(t("${photos.size} photos > 3 Mo · ${videos.size} vidéos > 50 Mo", "${photos.size} photos > 3 MB · ${videos.size} videos > 50 MB"), 15f, Couleurs.TEXTE, gras = true))
    v.addView(texte(t("Photos : 2560 px max, JPEG 82 %. Vidéos : 720p. Les originaux vont dans « À supprimer ».", "Photos: 2560 px max, JPEG 82%. Videos: 720p. Originals go to the recycle bin."), 12.5f, Couleurs.GRIS))
    fun lancer(liste: List<File>) {
        Travail.lancer(this, t("Compression", "Compressing"), {
            var gain = 0L
            liste.forEachIndexed { i, f ->
                Travail.point(i + 1, liste.size, f.name)
                gain += if (Rangeur.EXT_VIDEO.contains(f.extension.lowercase(Locale.ROOT))) Outils.compresserVideo(this, f) else Outils.compresserPhoto(f)
                Travail.trouve = Donnees.taille(gain)
            }
            gain
        }, { g -> toast(t("${Donnees.taille(g ?: 0)} gagnés", "${Donnees.taille(g ?: 0)} saved")); etat = null; rafraichir() })
        rafraichir()
    }
    if (photos.isNotEmpty()) boutonPlein(col, t("Compresser les ${photos.size} photos", "Compress ${photos.size} photos")) { lancer(photos) }
    if (videos.isNotEmpty()) col.addView(boutonContour(t("Compresser les ${videos.size} vidéos (long)", "Compress ${videos.size} videos (slow)")) { lancer(videos) })
    val c = carte(col)
    c.addView(titre(t("Les plus lourds", "The heaviest")))
    l.take(30).forEach { ligneFichier(c, it) }
}

fun MainActivity.ecranCarteStockage() {
    val col = page()
    entete(col, t("Carte du stockage", "Storage map"), t("Les dossiers qui prennent le plus de place", "The folders taking the most space"), retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val r = CarteCache.donnees
    if (r == null) {
        Travail.lancer(this, t("Mesure des dossiers", "Measuring folders"), { Outils.carteStockage() }, { d -> CarteCache.donnees = d; rafraichir() })
        rafraichir(); return
    }
    val max = (r.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
    val c = carte(col)
    r.forEach { (nom, o) ->
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(4)); setOnClickListener { EtatFichiers.dossier = File(stockage, nom); ouvrir(MainActivity.Onglet.FICHIERS) } }
        jauge(l, nom, Donnees.taille(o), (o * 100 / max).toInt())
        c.addView(l)
    }
    col.addView(texte(t("Actualiser ↻", "Refresh ↻"), 13f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0); setOnClickListener { CarteCache.donnees = null; ecranCarteStockage() } })
}

object CarteCache { var donnees: List<Pair<String, Long>>? = null }
