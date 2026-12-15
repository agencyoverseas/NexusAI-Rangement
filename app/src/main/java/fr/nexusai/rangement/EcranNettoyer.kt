package fr.nexusai.rangement

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** État des écrans Nettoyer / Doublons / Corbeille. */
object EtatNettoyer {
    val choisis = HashSet(Nettoyage.PAR_DEFAUT)
    var resultat: List<CatNettoyage>? = null
    val cochees = HashSet<String>()
    var fin: String? = null

    var ongletDoublons = Doublons.EXACT
    var finDoublons: String? = null

    var ongletCorbeille = 0
}

// ====================================================================== NETTOYER

fun MainActivity.ecranNettoyer() {
    val col = page()
    entete(col, t("Nettoyer", "Clean"), t("Caches, fichiers inutiles, doublons", "Caches, junk files, duplicates"))
    if (Travail.actif) { blocTravail(col); return }

    EtatNettoyer.fin?.let { fin ->
        val c = carte(col, vedette = true)
        c.addView(texte(t("✓ Nettoyage terminé", "✓ Cleaning done"), 18f, Couleurs.VERT, gras = true))
        c.addView(texte(fin, 13.5f, Couleurs.TEXTE).apply { setPadding(0, dp(6), 0, 0) })
        deuxBoutons(c, pilule(t("Voir « À supprimer »", "Open recycle bin")) { EtatNettoyer.fin = null; sous { ecranCorbeille() } },
            boutonContour("OK") { EtatNettoyer.fin = null; ecranNettoyer() })
    }

    val r = EtatNettoyer.resultat
    if (r != null) { resultatNettoyage(col, r); return }

    if (!Shell.actif()) ligne(col, "◇", t("Mode limité", "Limited mode"),
        t("Sans le contrôle total, les caches des autres applis et Android/data ne sont pas accessibles.", "Without full control, other apps' caches and Android/data can't be reached."), "›", 0xFFE0B13A.toInt()) { sous { ecranShizuku() } }

    section(col, t("Téléphone", "Phone"))
    val cats = Nettoyage.categories()
    cats.filter { it.groupe == Nettoyage.TEL }.forEach { c ->
        caseACocher(col, c.titre, c.detail, null, EtatNettoyer.choisis.contains(c.id)) {
            if (it) EtatNettoyer.choisis.add(c.id) else EtatNettoyer.choisis.remove(c.id); rafraichir()
        }
    }
    section(col, t("Messageries (tes médias : décoche ce que tu veux garder)", "Messaging (your media: untick what you keep)"))
    cats.filter { it.groupe == Nettoyage.MSG }.forEach { c ->
        caseACocher(col, c.titre, c.detail, null, EtatNettoyer.choisis.contains(c.id)) {
            if (it) EtatNettoyer.choisis.add(c.id) else EtatNettoyer.choisis.remove(c.id); rafraichir()
        }
    }
    boutonPlein(col, t("Analyser", "Scan")) { analyserNettoyage() }
    col.addView(texte(t("Rien n'est effacé tant que tu ne valides pas. Les fichiers passent d'abord par « À supprimer ».", "Nothing is erased until you confirm. Files go to the recycle bin first."), 12f, Couleurs.GRIS).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(12))
    })

    section(col, t("Autres nettoyages", "More cleaning"))
    ligne(col, "⧉", t("Doublons", "Duplicates"), t("Copies exactes, photos similaires, musique, photos floues", "Exact copies, similar photos, music, blurry photos"), "›") { sous { ecranDoublons() } }
    ligne(col, "🗑", t("« À supprimer »", "Recycle bin"), Donnees.taille(Corbeille.taille()) + " · " + t("à vérifier avant de vider", "check before emptying"), "›") { sous { ecranCorbeille() } }
    ligne(col, "▤", t("Gros fichiers", "Big files"), t("Les fichiers qui prennent le plus de place", "Files taking the most space"), "›") { sous { ecranGrosFichiers() } }
    ligne(col, "⚙", t("Stockage Android", "Android storage"), t("Ouvre l'écran de stockage du téléphone", "Opens the phone's storage screen"), "›") { Nettoyage.ouvrirStockageAndroid(this) }
}

fun MainActivity.analyserNettoyage() {
    if (Travail.actif) return
    if (EtatNettoyer.choisis.isEmpty()) { toast(t("Coche au moins une catégorie.", "Tick at least one category.")); return }
    val ids = HashSet(EtatNettoyer.choisis)
    EtatNettoyer.fin = null
    Travail.lancer(this, t("Analyse du nettoyage", "Cleaning scan"), { Nettoyage.analyser(this, ids) }, { r ->
        if (r == null) toast(t("Analyse annulée.", "Scan cancelled."))
        EtatNettoyer.resultat = r
        EtatNettoyer.cochees.clear()
        r?.filter { it.taille > 0 || it.elements.isNotEmpty() }?.forEach { EtatNettoyer.cochees.add(it.id) }
        rafraichir()
    }, { ex -> toast(t("Erreur : ", "Error: ") + ex.message); rafraichir() })
    rafraichir()
}

fun MainActivity.resultatNettoyage(col: LinearLayout, r: List<CatNettoyage>) {
    val total = r.filter { EtatNettoyer.cochees.contains(it.id) }.sumOf { it.taille }
    val v = carte(col, vedette = true)
    v.addView(texte(t("Tu peux libérer", "You can free"), 13f, Couleurs.GRIS))
    v.addView(texte(Donnees.taille(total), 30f, Couleurs.TEXTE, gras = true))
    v.addView(texte(t("${r.sumOf { it.elements.size }} éléments trouvés", "${r.sumOf { it.elements.size }} items found"), 12.5f, Couleurs.LILAS))
    r.forEach { c ->
        val vide = c.elements.isEmpty() && c.taille == 0L
        caseACocher(col, c.titre, if (vide) t("Rien à nettoyer", "Nothing to clean") else (c.note.ifEmpty { t("${c.elements.size} éléments", "${c.elements.size} items") }),
            Donnees.taille(c.taille), EtatNettoyer.cochees.contains(c.id) && !vide) {
            if (vide) return@caseACocher
            if (it) EtatNettoyer.cochees.add(c.id) else EtatNettoyer.cochees.remove(c.id); rafraichir()
        }
        if (c.elements.isNotEmpty() && c.id != "caches") {
            val d = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, dp(4)) }
            depliable(d, t("Voir le détail", "See details"), c.elements.sortedByDescending { it.taille }.map { "${it.chemin.removePrefix(stockage.path)} — ${Donnees.taille(it.taille)}" })
            col.addView(d)
        }
    }
    boutonPlein(col, t("Nettoyer ${Donnees.taille(total)}", "Clean ${Donnees.taille(total)}")) {
        val cats = r.filter { EtatNettoyer.cochees.contains(it.id) }
        if (cats.isEmpty()) { toast(t("Rien de coché.", "Nothing ticked.")); return@boutonPlein }
        confirmer(t("Nettoyer ?", "Clean?"), t("Les caches sont vidés, le reste part dans « À supprimer » (restaurable).", "Caches are emptied, the rest goes to the recycle bin (restorable).")) { appliquerNettoyage(cats) }
    }
    col.addView(texte(t("Annuler", "Cancel"), 14f, Couleurs.GRIS).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0); setOnClickListener { EtatNettoyer.resultat = null; ecranNettoyer() }
    })
}

fun MainActivity.appliquerNettoyage(cats: List<CatNettoyage>) {
    EtatNettoyer.resultat = null
    Travail.lancer(this, t("Nettoyage", "Cleaning"), { Nettoyage.appliquer(this, cats) }, { res ->
        val (o, n) = res ?: (0L to 0)
        EtatNettoyer.fin = t("$n éléments traités · ${Donnees.taille(o)}. Les caches sont libérés tout de suite, le reste en vidant « À supprimer ».",
            "$n items processed · ${Donnees.taille(o)}. Caches are freed now, the rest when you empty the recycle bin.")
        Prefs.dernierNettoyable = 0
        etat = null
        WidgetNexus.majTous(this)
        rafraichir()
    }, { ex -> toast(t("Erreur : ", "Error: ") + ex.message); rafraichir() })
    rafraichir()
}

// ====================================================================== DOUBLONS

fun MainActivity.ecranDoublons() {
    val col = page()
    entete(col, t("Doublons", "Duplicates"), t("Le meilleur est gardé, le reste va dans « À supprimer »", "The best is kept, the rest goes to the recycle bin"), retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val ongl = listOf(Doublons.EXACT to t("Copies exactes", "Exact copies"), Doublons.SIMILAIRES to t("Photos similaires", "Similar photos"),
        Doublons.MUSIQUE to t("Musique", "Music"), Doublons.FLOUES to t("Floues & captures", "Blurry & screenshots"))
    puces(col, ongl, EtatNettoyer.ongletDoublons) { EtatNettoyer.ongletDoublons = it; ecranDoublons() }

    EtatNettoyer.finDoublons?.let { f ->
        val c = carte(col, vedette = true)
        c.addView(texte("✓ $f", 14f, Couleurs.VERT, gras = true))
        c.setOnClickListener { EtatNettoyer.finDoublons = null; ecranDoublons() }
    }

    val cle = EtatNettoyer.ongletDoublons
    val groupes = Doublons.resultats[cle]
    if (groupes == null) {
        val c = carte(col)
        c.addView(texte(when (cle) {
            Doublons.EXACT -> t("Cherche les fichiers identiques au bit près, partout sur le téléphone (photos, vidéos, documents, sons).", "Finds byte-identical files anywhere on the phone.")
            Doublons.SIMILAIRES -> t("Repère les photos presque identiques (rafales, retouches, envois WhatsApp). Garde la plus nette et la plus grande.", "Finds near-identical photos. Keeps the sharpest, largest one.")
            Doublons.MUSIQUE -> t("Même artiste + même titre : garde la meilleure qualité (FLAC > 320 kb/s…).", "Same artist + title: keeps the best quality.")
            else -> t("Photos floues, et captures d'écran classées par appli.", "Blurry photos, and screenshots grouped by app.")
        }, 13.5f, Couleurs.TEXTE))
        if (!BuildConfig.PRO && (cle == Doublons.SIMILAIRES || cle == Doublons.FLOUES)) c.addView(texte("PRO", 11f, Couleurs.ROSE, gras = true).apply { setPadding(0, dp(6), 0, 0) })
        boutonPlein(col, t("Lancer la recherche", "Start search")) { chercherDoublons(cle) }
        return
    }
    if (groupes.isEmpty()) {
        carte(col).addView(texte(t("Aucun doublon trouvé ici.", "No duplicates found here."), 15f, Couleurs.TEXTE))
        col.addView(boutonContour(t("Relancer", "Search again")) { chercherDoublons(cle) })
        return
    }
    val aEnlever = groupes.flatMap { g -> g.fichiers.filterIndexed { i, _ -> i != g.garder } }
    val gain = aEnlever.sumOf { it.length() }
    val v = carte(col, vedette = true)
    v.addView(texte(t("${groupes.size} groupes · ${aEnlever.size} fichiers en trop", "${groupes.size} groups · ${aEnlever.size} extra files"), 15f, Couleurs.TEXTE, gras = true))
    v.addView(texte(t("Espace à récupérer : ${Donnees.taille(gain)}", "Space to recover: ${Donnees.taille(gain)}"), 13f, Couleurs.VERT))
    v.addView(texte(t("Touche un fichier pour choisir celui à garder.", "Tap a file to choose which one to keep."), 12f, Couleurs.GRIS).apply { setPadding(0, dp(4), 0, 0) })
    boutonPlein(col, t("Tout envoyer dans « À supprimer »", "Send all to recycle bin")) {
        confirmer(t("Confirmer ?", "Confirm?"), t("${aEnlever.size} fichiers (${Donnees.taille(gain)}) iront dans « À supprimer ». Le fichier gardé de chaque groupe ne bouge pas.",
            "${aEnlever.size} files (${Donnees.taille(gain)}) go to the recycle bin. The kept file of each group stays.")) { appliquerDoublons(cle, groupes) }
    }

    groupes.take(150).forEachIndexed { gi, g ->
        val c = carte(col)
        c.addView(texte(g.raison, 12.5f, Couleurs.LILAS, gras = true))
        g.fichiers.forEachIndexed { i, f ->
            val garde = i == g.garder
            val l = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { g.garder = if (g.garder == i) -1 else i; rafraichir() }
            }
            l.addView(apercu(f), LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(texte(f.name, 13f, Couleurs.TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            tx.addView(texte((f.parentFile?.path?.removePrefix(stockage.path) ?: "") + " · " + Donnees.taille(f.length()), 11.5f, Couleurs.GRIS).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START })
            l.addView(tx, poids())
            l.addView(texte(if (garde) t("GARDÉ", "KEPT") else t("à enlever", "remove"), 11f, if (garde) Couleurs.VERT else 0xFFFF8A8E.toInt(), gras = true).apply {
                setPadding(dp(8), dp(4), dp(8), dp(4)); background = cadre(if (garde) 0xFF0F2A1B.toInt() else 0xFF2A1215.toInt(), 8)
            })
            c.addView(l)
        }
        c.addView(texte(t("Enlever ce groupe", "Remove this group"), 13f, Couleurs.ROSE, gras = true).apply {
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { appliquerDoublons(cle, listOf(g)) }
        })
    }
    if (groupes.size > 150) col.addView(texte(t("… et ${groupes.size - 150} autres groupes (inclus dans « Tout envoyer »)", "… and ${groupes.size - 150} more groups"), 12f, Couleurs.GRIS))
    col.addView(boutonContour(t("Relancer la recherche", "Search again")) { chercherDoublons(cle) })
}

fun MainActivity.chercherDoublons(cle: String) {
    if (Travail.actif) return
    EtatNettoyer.finDoublons = null
    val exclus = donnees.exclus()
    val artistes = donnees.artistes()
    Travail.lancer(this, t("Recherche des doublons", "Searching duplicates"), {
        when (cle) {
            Doublons.EXACT -> Doublons.resultats[Doublons.EXACT] = Doublons.chercherExacts(exclus)
            Doublons.MUSIQUE -> Doublons.resultats[Doublons.MUSIQUE] = Doublons.chercherMusique(artistes, exclus)
            else -> {
                val (sim, flou) = Doublons.chercherPhotos()
                Doublons.resultats[Doublons.SIMILAIRES] = sim
                Doublons.resultats[Doublons.FLOUES] = flou
            }
        }
        true
    }, { ok ->
        if (ok == null) toast(t("Recherche annulée.", "Search cancelled."))
        rafraichir()
    }, { ex -> toast(t("Erreur : ", "Error: ") + ex.message); rafraichir() })
    rafraichir()
}

fun MainActivity.appliquerDoublons(cle: String, groupes: List<GroupeDoublons>) {
    val fichiers = groupes.flatMap { g -> g.fichiers.filterIndexed { i, _ -> i != g.garder }.map { it to g.raison } }
    if (fichiers.isEmpty()) { toast(t("Rien à enlever.", "Nothing to remove.")); return }
    Travail.lancer(this, t("Envoi dans « À supprimer »", "Moving to recycle bin"), {
        var o = 0L; var n = 0
        fichiers.forEachIndexed { i, (f, raison) ->
            Travail.point(i + 1, fichiers.size, f.name)
            val tt = Corbeille.envoyer(f, raison, Corbeille.DOUBLONS)
            if (tt >= 0 && !f.exists()) { o += tt; n++ }
        }
        scanner(fichiers.map { it.first.path })
        n to o
    }, { res ->
        val (n, o) = res ?: (0 to 0L)
        val restants = (Doublons.resultats[cle] ?: emptyList()).filter { it !in groupes }
        Doublons.resultats[cle] = restants
        EtatNettoyer.finDoublons = t("$n fichiers dans « À supprimer » (${Donnees.taille(o)}).", "$n files in the recycle bin (${Donnees.taille(o)}).")
        etat = null
        rafraichir()
    }, { ex -> toast(t("Erreur : ", "Error: ") + ex.message); rafraichir() })
    rafraichir()
}

// ====================================================================== CORBEILLE « À SUPPRIMER »

fun MainActivity.ecranCorbeille() {
    val col = page()
    entete(col, t("À supprimer", "Recycle bin"), t("Vérifie avant de vider · NexusAI/.corbeille", "Check before emptying · NexusAI/.corbeille"), retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val liste = Corbeille.liste()
    val v = carte(col, vedette = true)
    v.addView(texte(Donnees.taille(liste.sumOf { it.taille }), 28f, Couleurs.TEXTE, gras = true))
    v.addView(texte(t("${liste.size} éléments en attente", "${liste.size} items waiting"), 13f, Couleurs.GRIS))
    val j = Corbeille.joursAvantVidage()
    v.addView(texte(if (Prefs.delaiCorbeille <= 0) t("Vidage automatique : jamais", "Auto-empty: never")
        else if (j != null) t("Le plus ancien part dans $j j (vidage auto ${Prefs.delaiCorbeille} j)", "Oldest goes in $j d (auto-empty ${Prefs.delaiCorbeille} d)")
        else t("Vidage automatique après ${Prefs.delaiCorbeille} jours", "Auto-empty after ${Prefs.delaiCorbeille} days"), 12.5f, Couleurs.LILAS).apply { setPadding(0, dp(4), 0, 0) })
    if (liste.isEmpty()) { col.addView(texte(t("Rien en attente.", "Nothing waiting."), 14f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(20), 0, 0) }); return }

    deuxBoutons(col, pilule(t("Vider", "Empty")) {
        confirmer(t("Vider « À supprimer » ?", "Empty the recycle bin?"), t("${liste.size} éléments (${Donnees.taille(liste.sumOf { it.taille })}) seront effacés définitivement. Impossible à annuler.",
            "${liste.size} items (${Donnees.taille(liste.sumOf { it.taille })}) will be erased for good. Can't be undone.")) {
            Travail.lancer(this, t("Vidage", "Emptying"), {
                var o = 0L
                liste.forEachIndexed { i, e -> Travail.point(i + 1, liste.size, e.nom); o += Corbeille.supprimer(e) }
                o
            }, { o -> toast(t("${Donnees.taille(o ?: 0)} libérés", "${Donnees.taille(o ?: 0)} freed")); etat = null; WidgetNexus.majTous(this); rafraichir() })
            rafraichir()
        }
    }, boutonContour(t("Tout restaurer", "Restore all")) {
        confirmer(t("Tout restaurer ?", "Restore all?"), t("Chaque fichier retourne à son emplacement d'origine.", "Each file goes back where it was.")) {
            Travail.lancer(this, t("Restauration", "Restoring"), {
                var n = 0
                liste.forEachIndexed { i, e -> Travail.point(i + 1, liste.size, e.nom); if (Corbeille.restaurer(e)) n++ }
                scanner(liste.map { it.origine })
                n
            }, { n -> toast(t("$n restaurés", "$n restored")); etat = null; rafraichir() })
            rafraichir()
        }
    })

    puces(col, listOf("0" to t("Liste", "List"), "1" to t("Par origine", "By source")), EtatNettoyer.ongletCorbeille.toString()) {
        EtatNettoyer.ongletCorbeille = it.toInt(); ecranCorbeille()
    }
    val fmt = SimpleDateFormat("d MMM", if (L.en) Locale.ENGLISH else Locale.FRANCE)
    fun ligneElem(parent: LinearLayout, e: Corbeille.Element) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(7), 0, dp(7)) }
        val f = File(Corbeille.dossierCorbeille, e.id)
        l.addView(if (e.dossier) texte("▰", 16f, Couleurs.LILAS).apply { gravity = Gravity.CENTER; background = cadre(Couleurs.BORD, 10) } else apercu(f),
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(10) })
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(texte(e.nom, 13f, Couleurs.TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
        tx.addView(texte("${e.raison} · ${fmt.format(Date(e.date))} · ${Donnees.taille(e.taille)}", 11.5f, Couleurs.GRIS).apply { maxLines = 1 })
        tx.addView(texte(e.origine.removePrefix(stockage.path), 11f, 0xFF6A6A74.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START })
        l.addView(tx, poids())
        l.addView(texte("↺", 18f, Couleurs.VERT, gras = true).apply {
            gravity = Gravity.CENTER; contentDescription = t("Restaurer", "Restore")
            setOnClickListener { if (Corbeille.restaurer(e)) { scanner(listOf(e.origine)); toast(t("Restauré", "Restored")); etat = null } else toast(t("Impossible de restaurer", "Can't restore")); rafraichir() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        l.addView(texte("✕", 16f, 0xFFFF8A8E.toInt(), gras = true).apply {
            gravity = Gravity.CENTER; contentDescription = t("Supprimer", "Delete")
            setOnClickListener {
                confirmer(t("Supprimer définitivement ?", "Delete for good?"), e.nom) { Corbeille.supprimer(e); rafraichir() }
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        if (!e.dossier) l.setOnClickListener { ouvrirFichier(f) }
        parent.addView(l)
    }
    if (EtatNettoyer.ongletCorbeille == 0) {
        val c = carte(col)
        liste.take(400).forEach { ligneElem(c, it) }
        if (liste.size > 400) c.addView(texte(t("… et ${liste.size - 400} autres", "… and ${liste.size - 400} more"), 12f, Couleurs.GRIS))
    } else {
        liste.groupBy { it.source }.forEach { (src, l) ->
            val c = carte(col)
            val h = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            h.addView(texte(src, 15f, Couleurs.TEXTE, gras = true), poids())
            h.addView(texte("${l.size} · ${Donnees.taille(l.sumOf { it.taille })}", 13f, Couleurs.LILAS, gras = true))
            c.addView(h)
            l.take(100).forEach { ligneElem(c, it) }
            c.addView(texte(t("Restaurer ce groupe", "Restore this group"), 13f, Couleurs.VERT, gras = true).apply {
                setPadding(0, dp(8), 0, 0)
                setOnClickListener { var n = 0; l.forEach { if (Corbeille.restaurer(it)) n++ }; scanner(l.map { it.origine }); toast(t("$n restaurés", "$n restored")); rafraichir() }
            })
        }
    }
}

