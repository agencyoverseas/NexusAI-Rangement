package fr.nexusai.rangement

import android.app.AlertDialog
import android.os.Environment
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** État de l'écran « Ranger » (gardé quand on change d'écran). */
object EtatRanger {
    enum class Categorie { MUSIQUE, PHOTOS, DOCS, VRAC }
    val selection = HashSet<Categorie>()
    var dossierChoisi: File? = null
    var typeDossier = Categorie.MUSIQUE
    var plan: Plan? = null
    var messageFin: String? = null

    fun titre(c: Categorie) = when (c) {
        Categorie.MUSIQUE -> t("Musique", "Music"); Categorie.PHOTOS -> t("Photos & vidéos", "Photos & videos")
        Categorie.DOCS -> t("Téléchargements", "Downloads"); Categorie.VRAC -> t("Fichiers en vrac", "Loose files")
    }
    fun detail(c: Categorie) = when (c) {
        Categorie.MUSIQUE -> t("Par genre — dossier Music", "By genre — Music folder")
        Categorie.PHOTOS -> t("Par année puis mois — DCIM, Pictures", "By year then month — DCIM, Pictures")
        Categorie.DOCS -> t("Par type — dossier Download", "By type — Download folder")
        Categorie.VRAC -> t("Racine du téléphone, par type", "Phone root, by type")
    }
    fun icone(c: Categorie) = when (c) { Categorie.MUSIQUE -> "♫"; Categorie.PHOTOS -> "▣"; Categorie.DOCS -> "⇩"; Categorie.VRAC -> "◫" }
}

// ====================================================================== ACCUEIL

fun MainActivity.ecranAccueil() {
    val col = page()
    entete(col, getString(R.string.app_name), t("Analyse. Range. Libère.", "Scan. Sort. Free up."))

    // bannière de mise à jour
    MiseAJour.disponible?.let { v ->
        ligne(col, "⇩", t("Version ${v.nom} disponible", "Version ${v.nom} available"),
            t("Voir les nouveautés et mettre à jour", "See what's new and update"), "›") { sous { ecranMiseAJour() } }
            .apply { background = cadre(0xFF2A0F30.toInt(), 16, Couleurs.ROSE) }
        if (v.obligatoire) { sous { ecranMiseAJour() }; return }
    }
    // état du contrôle total
    if (Shell.actif()) ligne(col, "◆", t("Contrôle total actif · Shizuku", "Full control active · Shizuku"), null, t("Gérer", "Manage"), Couleurs.VERT) { sous { ecranShizuku() } }
        .apply { background = cadre(0xFF0F2A1B.toInt(), 14, 0xFF1E5C38.toInt()) }
    else ligne(col, "◇", t("Mode limité", "Limited mode"), t("Active le contrôle total (sans root) pour la RAM, le démarrage, les caches…", "Turn on full control (no root) for RAM, startup, caches…"), "›", 0xFFE0B13A.toInt()) { sous { ecranShizuku() } }

    val e = etat
    if (e == null) {
        val c = carte(col)
        c.addView(texte(t("Analyse de ton téléphone…", "Scanning your phone…"), 15f, Couleurs.TEXTE))
        c.addView(texte(t("Calcul de l'espace et des plus gros fichiers, quelques secondes.", "Measuring space and biggest files, a few seconds."), 12.5f, Couleurs.GRIS))
        calculerEtat()
        return
    }

    // --- santé
    val (ramU, ramT) = Applis.ram(this)
    val pcRam = if (ramT > 0) (ramU * 100 / ramT).toInt() else 0
    val utilise = e.total - e.libre
    val pcSto = (utilise * 100 / e.total.coerceAtLeast(1)).toInt()
    val batt = Outils.batterie(this)
    val score = (100 - (pcRam - 50).coerceAtLeast(0) / 2 - (pcSto - 60).coerceAtLeast(0) - (if (batt.sante == t("Bonne", "Good")) 0 else 10)).coerceIn(5, 100)
    val v = carte(col, vedette = true)
    val haut = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    haut.addView(AnneauProgression(this).apply { pourcent = score.toFloat() }, LinearLayout.LayoutParams(dp(96), dp(96)))
    val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, 0, 0) }
    tx.addView(texte(t("Santé du téléphone", "Phone health"), 17f, Couleurs.TEXTE, gras = true))
    tx.addView(texte(t("${Donnees.taille(e.libre)} libres · RAM $pcRam %", "${Donnees.taille(e.libre)} free · RAM $pcRam %"), 13f, 0xFFC9C9D1.toInt()))
    haut.addView(tx, poids())
    v.addView(haut)
    jauge(v, "RAM", "${Donnees.taille(ramU)} / ${Donnees.taille(ramT)}", pcRam)
    jauge(v, t("Stockage", "Storage"), "${Donnees.taille(utilise)} / ${Donnees.taille(e.total)}", pcSto, Couleurs.MAGENTA)
    jauge(v, t("Batterie", "Battery"), "${batt.niveau} % · ${batt.sante} · ${batt.temperature} °C", batt.niveau, Couleurs.VERT)

    // 4 gros boutons
    val gros = listOf(
        Triple(Icone.RANGER, t("Ranger", "Sort"), { ouvrir(MainActivity.Onglet.RANGER) }),
        Triple(Icone.ETOILE, t("Nettoyer", "Clean"), { ouvrir(MainActivity.Onglet.NETTOYER) }),
        Triple(Icone.ECLAIR, t("Booster", "Boost"), { sous { ecranBoost() } }),
        Triple(Icone.DOUBLONS, t("Doublons", "Duplicates"), { sous { ecranDoublons() } })
    )
    gros.chunked(2).forEach { paire ->
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        paire.forEachIndexed { i, (ic, nom, clic) ->
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = if (i == 0 && nom == t("Ranger", "Sort")) degradeRond() else cadre(Couleurs.CARTE, 18, Couleurs.MAGENTA)
                setOnClickListener { clic() }
                contentDescription = nom
            }
            b.addView(Icone(this, ic, Couleurs.TEXTE, 34), LinearLayout.LayoutParams(dp(34), dp(34)))
            b.addView(texte(nom, 16f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
            l.addView(b, LinearLayout.LayoutParams(0, dp(110), 1f).apply { if (i == 0) rightMargin = dp(5) else leftMargin = dp(5) })
        }
        col.addView(l, lp().apply { bottomMargin = dp(10) })
    }

    // --- tuiles
    val grille = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val tuiles = listOf(
        Triple(t("Corbeille « À supprimer »", "Recycle bin"), Donnees.taille(Corbeille.taille()), { sous { ecranCorbeille() } }),
        Triple(t("À nettoyer (dernière analyse)", "To clean (last scan)"), Donnees.taille(Prefs.dernierNettoyable), { ouvrir(MainActivity.Onglet.NETTOYER) }),
        Triple(t("Libéré au total", "Freed overall"), Donnees.taille(Prefs.libereTotal + donnees.historique().sumOf { it.octetsLiberes }), { sous { ecranHistorique() } }),
        Triple(t("À classer (musique)", "To sort (music)"), "${e.aClasser}", { sous { ecranAClasser() } })
    )
    tuiles.chunked(2).forEach { paire ->
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        paire.forEachIndexed { i, (nom, val_, clic) ->
            l.addView(mini(nom, val_, Couleurs.TEXTE).apply { setOnClickListener { clic() }; minimumHeight = dp(70) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i == 0) rightMargin = dp(5) else leftMargin = dp(5) })
        }
        grille.addView(l, lp().apply { topMargin = dp(10) })
    }
    col.addView(grille, lp().apply { bottomMargin = dp(12) })

    // --- conseils applis (si déjà chargées)
    val apps = Applis.cache
    if (apps.isNotEmpty()) {
        val susp = apps.count { it.suspecte }
        val cons = Applis.conseils(apps).size
        if (cons > 0) ligne(col, "⚡", t("$cons applis à bloquer", "$cons apps to block"), t("Pas utilisées ou trop gourmandes au démarrage", "Unused or heavy at startup"), "›") { ouvrir(MainActivity.Onglet.APPLIS) }
        if (susp > 0) ligne(col, "⚠", t("$susp applis suspectes", "$susp suspicious apps"), t("Installées hors store, signature non officielle", "Installed outside a store, unofficial signature"), "›", Couleurs.ROUGE) { ouvrir(MainActivity.Onglet.APPLIS) }
    }

    // --- répartition
    val r = carte(col)
    r.addView(titre(t("Répartition de l'espace", "Storage breakdown")))
    val ligneR = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    ligneR.addView(Anneau(this).apply { valeurs = e.parCategorie.values.toList() })
    val legende = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, 0, 0) }
    val totalCat = e.parCategorie.values.sum().coerceAtLeast(1)
    e.parCategorie.entries.forEachIndexed { i, (nom, o) ->
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(3), 0, dp(3)) }
        l.addView(View(this).apply { background = rond(Couleurs.SERIE[i % Couleurs.SERIE.size]) }, LinearLayout.LayoutParams(dp(9), dp(9)).apply { rightMargin = dp(8) })
        l.addView(texte(nom, 13f, Couleurs.TEXTE), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        l.addView(texte("${o * 100 / totalCat}%", 13f, Couleurs.TEXTE, gras = true))
        legende.addView(l)
    }
    ligneR.addView(legende, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    r.addView(ligneR)

    if (e.parGenre.isNotEmpty()) {
        val g = carte(col)
        g.addView(titre(t("Ta musique par genre", "Your music by genre")))
        g.addView(Barres(this).apply { donnees = e.parGenre.entries.map { it.key to it.value } }, lp().apply { topMargin = dp(8) })
    }

    val gf = carte(col)
    gf.addView(titre(t("Les plus gros fichiers", "Biggest files")))
    e.grosFichiers.take(6).forEach { f -> ligneFichier(gf, f) }
    gf.addView(texte(t("Voir plus ›", "See more ›"), 14f, Couleurs.ROSE, gras = true).apply {
        setPadding(0, dp(10), 0, 0); setOnClickListener { sous { ecranGrosFichiers() } }
    })
    col.addView(texte(t("Actualiser ↻", "Refresh ↻"), 13f, Couleurs.GRIS).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0); setOnClickListener { etat = null; ecranAccueil() }
    })
}

/** Ligne fichier avec actions (ouvrir, partager, déplacer, supprimer). */
fun MainActivity.ligneFichier(parent: LinearLayout, f: File) {
    val l = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        setOnClickListener { actionsFichiers(listOf(f)) }
    }
    l.addView(apercu(f), LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) })
    val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    tx.addView(texte(f.name, 13.5f, Couleurs.TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
    tx.addView(texte(f.parentFile?.path?.removePrefix(stockage.path)?.ifEmpty { "/" } ?: "", 11.5f, Couleurs.GRIS).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START })
    l.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    l.addView(texte(Donnees.taille(f.length()), 13f, Couleurs.TEXTE, gras = true).apply { setPadding(dp(8), 0, 0, 0) })
    parent.addView(l)
}

fun MainActivity.ecranGrosFichiers() {
    val col = page()
    entete(col, t("Plus gros fichiers", "Biggest files"), t("Touche un fichier pour agir dessus", "Tap a file to act on it"), retour = true)
    val c = carte(col)
    (etat?.grosFichiers ?: emptyList()).filter { it.exists() }.forEach { ligneFichier(c, it) }
}

// ====================================================================== RANGER (Fichiers › Ranger)

fun MainActivity.ecranRanger() {
    val col = page()
    entete(col, t("Ranger", "Sort"), t("Choisis quoi ranger, analyse, puis applique.", "Pick what to sort, scan, then apply."), retour = sousEcran)
    if (Travail.actif) { blocTravail(col); return }

    EtatRanger.messageFin?.let { fin ->
        val c = carte(col, vedette = true)
        c.addView(texte(t("✓ Rangement terminé", "✓ Sorting done"), 18f, Couleurs.VERT, gras = true))
        c.addView(texte(fin, 13.5f, Couleurs.TEXTE).apply { setPadding(0, dp(6), 0, 0) })
        c.addView(pilule("OK") { EtatRanger.messageFin = null; ecranRanger() }, lp().apply { topMargin = dp(12) })
    }

    val p = EtatRanger.plan
    if (p != null) { blocResultat(col, p); return }

    val sel = EtatRanger.selection
    val toutes = EtatRanger.Categorie.values()
    carteChoix(col, "◉", t("Tout le téléphone", "Whole phone"), t("Musique, photos, téléchargements et fichiers en vrac", "Music, photos, downloads and loose files"), sel.size == toutes.size) {
        if (sel.size == toutes.size) sel.clear() else { sel.addAll(toutes); EtatRanger.dossierChoisi = null }
        ecranRanger()
    }
    for (cat in toutes) {
        carteChoix(col, EtatRanger.icone(cat), EtatRanger.titre(cat), EtatRanger.detail(cat), sel.contains(cat)) {
            if (!sel.remove(cat)) { sel.add(cat); EtatRanger.dossierChoisi = null }
            ecranRanger()
        }
    }

    val cd = carte(col)
    cd.addView(titre(t("Ou un dossier précis", "Or a specific folder")))
    val d = EtatRanger.dossierChoisi
    if (d == null) {
        cd.addView(boutonContour(t("Choisir un dossier", "Pick a folder")) { choisirDossier(MainActivity.CODE_DOSSIER) })
    } else {
        cd.addView(texte("▰ ${d.path.removePrefix(stockage.path).ifEmpty { "/" }}", 14f, Couleurs.TEXTE))
        cd.addView(texte(t("Le ranger comme :", "Sort it as:"), 12.5f, Couleurs.GRIS).apply { setPadding(0, dp(8), 0, dp(4)) })
        puces(cd, listOf(EtatRanger.Categorie.MUSIQUE, EtatRanger.Categorie.PHOTOS, EtatRanger.Categorie.DOCS).map { it.name to EtatRanger.titre(it) }, EtatRanger.typeDossier.name) {
            EtatRanger.typeDossier = EtatRanger.Categorie.valueOf(it); ecranRanger()
        }
        cd.addView(texte(t("Annuler ce dossier", "Remove this folder"), 13f, Couleurs.GRIS).apply { setPadding(0, dp(6), 0, 0); setOnClickListener { EtatRanger.dossierChoisi = null; ecranRanger() } })
    }

    val aClasser = etat?.aClasser ?: 0
    if (aClasser > 0) carteChoix(col, "?", t("$aClasser sons à classer", "$aClasser songs to sort"), t("Choisis le genre des artistes inconnus", "Pick a genre for unknown artists"), false) { sous { ecranAClasser() } }

    boutonPlein(col, t("Analyser", "Scan")) { analyserRangement() }
    col.addView(texte(t("Rien n'est modifié tant que tu n'appuies pas sur « Appliquer ».", "Nothing changes until you tap \"Apply\"."), 12f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
}

fun MainActivity.analyserRangement() {
    if (Travail.actif) return
    if (!aLaPermission()) { demanderPermission(); return }
    val d = EtatRanger.dossierChoisi
    val cats = HashSet(EtatRanger.selection)
    if (d == null && cats.isEmpty()) { toast(t("Choisis au moins une catégorie ou un dossier.", "Pick at least one category or a folder.")); return }
    val type = EtatRanger.typeDossier
    EtatRanger.plan = null; EtatRanger.messageFin = null
    Travail.lancer(this, t("Analyse du rangement", "Sorting scan"), {
        val rangeur = Rangeur(donnees.artistes(), donnees.exclus())
        rangeur.progression = { fait, total, msg -> Travail.point(fait, total, msg) }
        val actions = ArrayList<Action>()
        val resume = StringBuilder()
        val nettoyage = ArrayList<File>()
        if (d != null) {
            when (type) {
                EtatRanger.Categorie.MUSIQUE -> rangeur.analyserMusique(d, actions, resume)
                EtatRanger.Categorie.PHOTOS -> rangeur.analyserPhotos(listOf(d), actions, resume)
                else -> rangeur.analyserDocuments(d, actions, resume)
            }
            nettoyage.add(d)
        } else {
            if (cats.contains(EtatRanger.Categorie.MUSIQUE)) { val m = File(stockage, Environment.DIRECTORY_MUSIC); rangeur.analyserMusique(m, actions, resume); nettoyage.add(m) }
            if (cats.contains(EtatRanger.Categorie.PHOTOS)) {
                val r = listOf(File(stockage, Environment.DIRECTORY_DCIM), File(stockage, Environment.DIRECTORY_PICTURES)).filter { it.isDirectory }
                rangeur.analyserPhotos(r, actions, resume); nettoyage.addAll(r)
            }
            if (cats.contains(EtatRanger.Categorie.DOCS)) { val dl = File(stockage, Environment.DIRECTORY_DOWNLOADS); rangeur.analyserDocuments(dl, actions, resume, titre = "⇩ TÉLÉCHARGEMENTS"); nettoyage.add(dl) }
            if (cats.contains(EtatRanger.Categorie.VRAC)) { val cible = File(stockage, "Documents rangés"); rangeur.analyserDocuments(stockage, actions, resume, cible = cible, titre = "◫ FICHIERS EN VRAC"); nettoyage.add(cible) }
        }
        Plan(actions, resume.toString(), nettoyage)
    }, { p ->
        if (p == null) toast(t("Analyse annulée. Rien n'a été modifié.", "Scan cancelled. Nothing was changed."))
        EtatRanger.plan = p
        rafraichir()
    }, { ex -> toast(t("Erreur pendant l'analyse : ", "Error during the scan: ") + ex.message); rafraichir() })
    rafraichir()
}

fun MainActivity.blocResultat(col: LinearLayout, p: Plan) {
    val dep = p.actions.filter { it.type == Action.Type.DEPLACER }
    val sup = p.actions.filter { it.type == Action.Type.SUPPRIMER }
    val ver = p.actions.filter { it.type == Action.Type.A_VERIFIER }
    val libere = sup.sumOf { it.source.length() }
    if (p.actions.isEmpty()) {
        val c = carte(col, vedette = true)
        c.addView(texte(t("Tout est déjà rangé", "Everything is already sorted"), 18f, Couleurs.TEXTE, gras = true))
        c.addView(texte(p.resume, 12.5f, Couleurs.GRIS).apply { setPadding(0, dp(8), 0, 0) })
        c.addView(pilule(t("Retour", "Back")) { EtatRanger.plan = null; ecranRanger() }, lp().apply { topMargin = dp(12) })
        return
    }
    val l1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    l1.addView(mini(t("À ranger", "To sort"), dep.size.toString(), Couleurs.ROSE), poids())
    l1.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
    l1.addView(mini(t("Vers « À supprimer »", "To recycle bin"), sup.size.toString(), Couleurs.ROUGE), poids())
    val l2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    l2.addView(mini(t("Espace libérable", "Space to free"), Donnees.taille(libere), Couleurs.VERT), poids())
    l2.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
    l2.addView(mini(t("À vérifier", "To check"), ver.size.toString(), Couleurs.LILAS), poids())
    col.addView(l1, lp().apply { bottomMargin = dp(10) })
    col.addView(l2, lp().apply { bottomMargin = dp(12) })
    val r = carte(col)
    r.addView(titre(t("Résumé", "Summary")))
    r.addView(texte(p.resume.trim(), 12.5f, Couleurs.TEXTE))
    val parDossier = dep.groupBy { it.raison }.toSortedMap()
    if (parDossier.isNotEmpty()) {
        val c = carte(col)
        c.addView(titre(t("Ce qui sera rangé", "What will be sorted")))
        parDossier.forEach { (nom, liste) -> depliable(c, "$nom  ·  ${liste.size}", liste.map { it.source.name }) }
    }
    if (sup.isNotEmpty()) {
        val c = carte(col)
        c.addView(titre(t("Ce qui partira dans « À supprimer »", "What goes to the recycle bin")))
        sup.groupBy { it.raison.substringBefore(" de ") }.forEach { (nom, liste) ->
            depliable(c, "$nom  ·  ${liste.size}", liste.map { "${it.source.name} — ${Donnees.taille(it.source.length())}" })
        }
    }
    if (ver.isNotEmpty()) {
        val c = carte(col)
        c.addView(titre(t("Mis de côté dans _A_VERIFIER", "Set aside in _A_VERIFIER")))
        depliable(c, t("Fichiers", "Files") + "  ·  ${ver.size}", ver.map { it.source.name })
    }
    boutonPlein(col, t("Appliquer le rangement", "Apply")) {
        confirmer(t("Appliquer ?", "Apply?"), t("${dep.size + ver.size} fichiers rangés et ${sup.size} mis dans « À supprimer » (restaurables).", "${dep.size + ver.size} files sorted and ${sup.size} moved to the recycle bin (restorable).")) { appliquerRangement(p) }
    }
    col.addView(texte(t("Annuler", "Cancel"), 14f, Couleurs.GRIS).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
        setOnClickListener { EtatRanger.plan = null; ecranRanger() }
    })
}

fun MainActivity.appliquerRangement(p: Plan) {
    val supprimes = p.actions.filter { it.type == Action.Type.SUPPRIMER }
    val libere = supprimes.sumOf { it.source.length() }
    val ranges = p.actions.size - supprimes.size
    EtatRanger.plan = null
    Travail.lancer(this, t("Application du rangement", "Applying"), {
        val rangeur = Rangeur(emptyMap())
        rangeur.progression = { fait, total, msg -> Travail.point(fait, total, msg) }
        val (touches, erreurs) = rangeur.appliquer(p)
        scanner(touches)
        val details = p.actions.map {
            if (it.type == Action.Type.SUPPRIMER) "À SUPPRIMER  ${it.source.path}  (${it.raison})"
            else "RANGÉ     ${it.source.path}  ->  ${it.destination?.path}"
        } + erreurs.map { "ERREUR    $it" }
        val aClasser = p.actions.count { it.destination?.parentFile?.name == "A classer" }
        donnees.ajouterPassage(Passage(System.currentTimeMillis(), ranges, supprimes.size, 0, aClasser, details))
        ecrireJournal(details)
        erreurs.size
    }, { nbErreurs ->
        etat = null; calculerEtat()
        EtatRanger.messageFin = t("$ranges fichiers rangés, ${supprimes.size} dans « À supprimer » (${Donnees.taille(libere)} à libérer en vidant la corbeille).",
            "$ranges files sorted, ${supprimes.size} in the recycle bin (${Donnees.taille(libere)} to free by emptying it).") +
            (if ((nbErreurs ?: 0) > 0) t("\n⚠ $nbErreurs fichiers n'ont pas pu être traités (voir Historique).", "\n⚠ $nbErreurs files couldn't be processed (see History).") else "")
        rafraichir()
    })
    rafraichir()
}

// ====================================================================== À CLASSER

fun MainActivity.ecranAClasser() {
    arreterLecture()
    val col = page()
    entete(col, t("À classer", "To sort"), t("Touche un artiste pour lui donner un genre", "Tap an artist to give it a genre"), retour = true)
    val dossier = File(File(stockage, Environment.DIRECTORY_MUSIC), "A classer")
    val fichiers = dossier.listFiles()?.filter { it.isFile && Rangeur.EXT_AUDIO.contains(it.extension.lowercase(Locale.ROOT)) } ?: emptyList()
    if (fichiers.isEmpty()) { carte(col).addView(texte(t("Aucun son à classer.", "No songs to sort."), 15f, Couleurs.TEXTE)); return }
    val parArtiste = fichiers.groupBy { artisteDe(it) }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
    parArtiste.forEach { (artiste, liste) ->
        ligne(col, "♫", artiste, t("${liste.size} son(s)", "${liste.size} song(s)"), t("Choisir ›", "Pick ›")) { choisirGenre(artiste, liste) }
    }
}

fun MainActivity.artisteDe(f: File): String {
    val mmr = android.media.MediaMetadataRetriever()
    try {
        mmr.setDataSource(f.absolutePath)
        val a = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
        if (!a.isNullOrBlank()) return a.split(Regex(",| feat\\.?| & |;")).first().trim()
    } catch (_: Exception) {
    } finally { try { mmr.release() } catch (_: Exception) {} }
    val b = f.nameWithoutExtension
    return if (b.contains(" - ")) b.substringBefore(" - ").split(",").first().trim() else t("Inconnu", "Unknown")
}

fun MainActivity.choisirGenre(artiste: String, fichiers: List<File>) {
    val genres = Rangeur.GENRES.filter { it != "A classer" && it != "_A_VERIFIER" }.toTypedArray()
    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(t("Genre de $artiste", "Genre of $artiste"))
        .setItems(genres) { _, i ->
            val g = genres[i]
            donnees.definirArtiste(artiste, g)
            val musique = File(stockage, Environment.DIRECTORY_MUSIC)
            val chemins = ArrayList<String>()
            var deplaces = 0
            fichiers.forEach { f ->
                val dest = File(File(musique, g), f.name)
                dest.parentFile?.mkdirs()
                if (!dest.exists() && f.renameTo(dest)) {
                    deplaces++; chemins.add(f.path); chemins.add(dest.path)
                    val lrc = File(f.parentFile, f.nameWithoutExtension + ".lrc")
                    if (lrc.exists()) lrc.renameTo(File(dest.parentFile, dest.nameWithoutExtension + ".lrc"))
                }
            }
            scanner(chemins)
            donnees.ajouterPassage(Passage(System.currentTimeMillis(), deplaces, 0, 0, 0, chemins.chunked(2).map { "RANGÉ     ${it[0]}  ->  ${it.getOrElse(1) { "" }}" }))
            toast("$artiste → $g ($deplaces)")
            etat = null; calculerEtat()
            ecranAClasser()
        }
        .setNegativeButton(t("Annuler", "Cancel"), null)
        .show()
}

// ====================================================================== HISTORIQUE

fun MainActivity.ecranHistorique() {
    val col = page()
    entete(col, t("Historique", "History"), t("Chaque passage, ce qu'il a fait", "Each run and what it did"), retour = true)
    val h = donnees.historique()
    if (h.isEmpty()) { carte(col).addView(texte(t("Aucun rangement pour l'instant.", "No runs yet."), 14f, Couleurs.TEXTE)); return }
    val fmt = SimpleDateFormat("EEEE d MMMM yyyy 'à' HH:mm", if (L.en) Locale.ENGLISH else Locale.FRANCE)
    h.forEach { p ->
        val c = carte(col)
        c.setOnClickListener { detailPassage(p) }
        c.addView(texte(fmt.format(Date(p.date)).replaceFirstChar { it.uppercase() }, 14f, Couleurs.TEXTE, gras = true))
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        l.addView(stat("${p.ranges}", t("rangés", "sorted"), Couleurs.ROSE), poids())
        l.addView(stat("${p.supprimes}", t("mis de côté", "set aside"), Couleurs.ROUGE), poids())
        l.addView(stat(Donnees.taille(p.octetsLiberes), t("libérés", "freed"), Couleurs.VERT), poids())
        c.addView(l)
    }
    boutonContour(t("Vider l'historique", "Clear history")) {
        confirmer(t("Vider l'historique ?", "Clear history?"), t("Tes fichiers ne sont pas touchés.", "Your files are not touched.")) { donnees.viderHistorique(); ecranHistorique() }
    }.also { col.addView(it) }
}

fun MainActivity.stat(v: String, nom: String, couleur: Int): LinearLayout {
    val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    l.addView(texte(v, 17f, couleur, gras = true))
    l.addView(texte(nom, 11.5f, Couleurs.GRIS))
    return l
}

fun MainActivity.detailPassage(p: Passage) {
    val tv = TextView(this).apply {
        text = if (p.details.isEmpty()) "—" else p.details.take(400).joinToString("\n") +
            (if (p.details.size > 400) "\n… (Download/NexusAI_Rangement_journal.txt)" else "")
        setTextColor(Couleurs.TEXTE); textSize = 11.5f; setPadding(dp(18), dp(12), dp(18), dp(12)); setTextIsSelectable(true)
    }
    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(t("Détail", "Details")).setView(ScrollView(this).apply { addView(tv) })
        .setPositiveButton(t("Fermer", "Close"), null).show()
}

fun MainActivity.editerArtistes() {
    val zone = EditText(this).apply {
        setText(donnees.texteArtistes()); setTextColor(Couleurs.TEXTE); textSize = 13f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        minLines = 12; gravity = Gravity.TOP
        setBackgroundColor(Couleurs.CARTE); setPadding(dp(12), dp(12), dp(12), dp(12))
    }
    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(t("Artistes & genres", "Artists & genres")).setView(zone)
        .setPositiveButton(t("Enregistrer", "Save")) { _, _ -> donnees.enregistrerArtistes(zone.text.toString()); toast(t("Liste enregistrée", "List saved")); rafraichir() }
        .setNegativeButton(t("Annuler", "Cancel"), null).show()
}
