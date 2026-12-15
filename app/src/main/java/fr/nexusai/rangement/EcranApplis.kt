package fr.nexusai.rangement

import android.graphics.drawable.Drawable
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EtatApplis {
    @Volatile var chargement = false
    var filtre = "toutes"
    var tri = "taille"
    var recherche = ""
    var finBoost: String? = null
}

fun MainActivity.chargerApplis(avecRam: Boolean = true) {
    if (EtatApplis.chargement) return
    EtatApplis.chargement = true
    Thread {
        try { Applis.charger(this, avecRam) } catch (_: Exception) {}
        EtatApplis.chargement = false
        runOnUiThread { if (!Travail.actif) rafraichir() }
    }.start()
}

fun MainActivity.iconeAppli(pkg: String): Drawable? = try { packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null }

fun dureeTexte(ms: Long): String {
    val min = ms / 60_000
    return if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
}

fun depuisTexte(date: Long): String {
    if (date <= 0L) return t("jamais (ou inconnu)", "never (or unknown)")
    val j = (System.currentTimeMillis() - date) / 86_400_000L
    return when {
        j <= 0L -> t("aujourd'hui", "today")
        j == 1L -> t("hier", "yesterday")
        else -> t("il y a $j j", "$j d ago")
    }
}

// ====================================================================== LISTE DES APPLIS

fun MainActivity.ecranApplis() {
    val col = page()
    entete(col, t("Applis", "Apps"), t("Démarrage, RAM, applis inutiles ou suspectes", "Startup, RAM, unused or suspicious apps"))
    if (Travail.actif) { blocTravail(col); return }

    deuxBoutons(col, pilule(t("⚡ Boost RAM", "⚡ RAM boost")) { sous { ecranBoost() } },
        boutonContour(t("Coffre des applis", "App vault")) { sous { ecranCoffreApplis() } })

    if (!Applis.accesStats(this)) ligne(col, "◷", t("Autoriser « Accès à l'utilisation »", "Allow \"Usage access\""),
        t("Pour savoir quelles applis tu n'ouvres jamais", "To know which apps you never open"), "›", 0xFFE0B13A.toInt()) { Applis.demanderAccesStats(this) }

    val apps = Applis.cache
    if (apps.isEmpty()) {
        val c = carte(col)
        c.addView(texte(t("Chargement des applis…", "Loading apps…"), 15f, Couleurs.TEXTE))
        c.addView(texte(t("Tailles, dernière utilisation, RAM, permissions, sécurité.", "Sizes, last use, RAM, permissions, security."), 12.5f, Couleurs.GRIS))
        chargerApplis()
        return
    }

    if (Applis.patcheurPresent) ligne(col, "⚠", t("Outil de crack détecté", "Cracking tool detected"),
        t("Un outil de modification d'applis (type Lucky Patcher) est installé. Voir le rapport sécurité.", "An app-patching tool is installed. See security report."), "›", Couleurs.ROUGE) { sous { ecranRapportSecurite() } }

    val conseils = Applis.conseils(apps)
    if (conseils.isNotEmpty() && EtatApplis.filtre == "toutes") {
        val c = carte(col, vedette = true)
        c.addView(texte(t("${conseils.size} applis à bloquer", "${conseils.size} apps to block"), 16f, Couleurs.TEXTE, gras = true))
        c.addView(texte(t("Pas ouvertes depuis 30 jours, ou lancées au démarrage et gourmandes.", "Not opened in 30 days, or start at boot and use a lot."), 12.5f, Couleurs.GRIS))
        c.addView(pilule(t("Bloquer en arrière-plan", "Block in background")) {
            if (!Shell.actif()) { sous { ecranShizuku() }; return@pilule }
            confirmer(t("Bloquer ${conseils.size} applis ?", "Block ${conseils.size} apps?"), conseils.joinToString("\n") { "• " + it.nom } +
                t("\n\nElles ne tourneront plus en fond ni au démarrage. Elles s'ouvrent normalement quand tu les lances.", "\n\nThey won't run in background or at boot. They open normally when you launch them.")) {
                Travail.lancer(this, t("Blocage", "Blocking"), {
                    conseils.forEachIndexed { i, a -> Travail.point(i + 1, conseils.size, a.nom); if (Applis.bloquerFond(this, a.pkg, true)) a.bloquee = true }
                    conseils.size
                }, { n -> toast(t("$n applis bloquées", "$n apps blocked")); rafraichir() })
                rafraichir()
            }
        }, lp().apply { topMargin = dp(10) })
    }

    // recherche
    val zone = EditText(this).apply {
        hint = t("Rechercher une appli", "Search an app"); setHintTextColor(Couleurs.GRIS); setTextColor(Couleurs.TEXTE); textSize = 14f
        setText(EtatApplis.recherche); setSingleLine()
        background = cadre(Couleurs.CARTE, 14, Couleurs.BORD); setPadding(dp(14), dp(12), dp(14), dp(12))
        setOnEditorActionListener { v, _, _ -> EtatApplis.recherche = v.text.toString(); ecranApplis(); true }
    }
    col.addView(zone, lp().apply { bottomMargin = dp(10) })

    val filtres = listOf("toutes" to t("Toutes", "All"), "bloquer" to t("À bloquer", "To block"), "demarrage" to t("Démarrage", "Startup"),
        "suspectes" to t("Suspectes", "Suspicious"), "horsstore" to t("Hors store", "Sideloaded"), "gelees" to t("Gelées", "Frozen"), "systeme" to t("Système", "System"))
    puces(col, filtres, EtatApplis.filtre) { EtatApplis.filtre = it; ecranApplis() }
    puces(col, listOf("taille" to t("Taille", "Size"), "ram" to "RAM", "usage" to t("Dernière utilisation", "Last used"), "nom" to t("Nom", "Name")), EtatApplis.tri) { EtatApplis.tri = it; ecranApplis() }

    var l = when (EtatApplis.filtre) {
        "bloquer" -> conseils
        "demarrage" -> apps.filter { it.demarrage && !it.systeme }
        "suspectes" -> apps.filter { it.suspecte || it.score >= 50 }
        "horsstore" -> apps.filter { it.horsStore }
        "gelees" -> apps.filter { !it.active }
        "systeme" -> apps.filter { it.systeme }
        else -> apps.filter { !it.systeme }
    }
    val q = EtatApplis.recherche.trim()
    if (q.isNotEmpty()) l = apps.filter { it.nom.contains(q, true) || it.pkg.contains(q, true) }
    l = when (EtatApplis.tri) {
        "ram" -> l.sortedByDescending { it.ram }
        "usage" -> l.sortedBy { if (it.derniereUtil == 0L) 0L else it.derniereUtil }
        "nom" -> l.sortedBy { it.nom.lowercase(Locale.ROOT) }
        else -> l.sortedByDescending { it.tailleTotale }
    }
    col.addView(texte(t("${l.size} applis", "${l.size} apps"), 12.5f, Couleurs.GRIS).apply { setPadding(dp(4), 0, 0, dp(6)) })
    l.take(300).forEach { a -> ligneAppli(col, a) }
    col.addView(texte(t("Actualiser ↻", "Refresh ↻"), 13f, Couleurs.GRIS).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0); setOnClickListener { Applis.cache = emptyList(); ecranApplis() }
    })
}

fun MainActivity.ligneAppli(col: LinearLayout, a: InfoAppli) {
    val l = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10)); minimumHeight = dp(60)
        background = cadre(Couleurs.CARTE, 16, if (a.suspecte) 0x88E5484D.toInt() else Couleurs.BORD)
        setOnClickListener { sous { ecranAppDetail(a.pkg) } }
    }
    l.addView(ImageView(this).apply { setImageDrawable(iconeAppli(a.pkg)); alpha = if (a.active) 1f else 0.4f }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) })
    val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val ligneNom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    ligneNom.addView(texte(a.nom, 14f, Couleurs.TEXTE, gras = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
    fun badge(s: String, c: Int) = ligneNom.addView(texte(s, 9.5f, c, gras = true).apply { setPadding(dp(6), dp(2), dp(6), dp(2)); background = cadre(0xFF26262B.toInt(), 6) },
        LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
    if (a.pkg in Applis.VITALES) badge(t("VITALE", "VITAL"), Couleurs.ROUGE)
    if (a.suspecte) badge(t("SUSPECTE", "SUSPICIOUS"), Couleurs.ROUGE)
    if (a.bloquee) badge(t("BLOQUÉE", "BLOCKED"), Couleurs.LILAS)
    if (!a.active) badge(t("GELÉE", "FROZEN"), Couleurs.GRIS)
    if (a.demarrage && !a.systeme) badge(t("DÉMARRAGE", "STARTUP"), 0xFFE0B13A.toInt())
    tx.addView(ligneNom)
    val infos = buildList {
        add(Donnees.taille(a.tailleTotale))
        if (a.ram > 0) add("RAM " + Donnees.taille(a.ram))
        add(depuisTexte(a.derniereUtil))
    }
    tx.addView(texte(infos.joinToString(" · "), 12f, Couleurs.GRIS).apply { maxLines = 1 })
    l.addView(tx, poids())
    l.addView(texte("›", 18f, Couleurs.GRIS).apply { setPadding(dp(8), 0, 0, 0) })
    col.addView(l, lp().apply { bottomMargin = dp(8) })
}

// ====================================================================== FICHE APPLI

fun MainActivity.ecranAppDetail(pkg: String) {
    val a = Applis.cache.firstOrNull { it.pkg == pkg }
    val col = page()
    if (a == null) { entete(col, pkg, null, retour = true); carte(col).addView(texte(t("Appli introuvable (désinstallée ?)", "App not found (uninstalled?)"), 14f, Couleurs.TEXTE)); return }
    entete(col, a.nom, a.pkg, retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val vitale = a.pkg in Applis.VITALES

    val h = carte(col, vedette = true)
    val haut = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    haut.addView(ImageView(this).apply { setImageDrawable(iconeAppli(a.pkg)) }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { rightMargin = dp(14) })
    val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    tx.addView(texte("v${a.version}", 13f, Couleurs.TEXTE))
    tx.addView(texte(if (a.systeme) t("Appli système", "System app") else t("Installée depuis : ", "Installed from: ") + (a.installeur ?: t("inconnu (APK)", "unknown (APK)")), 12f, Couleurs.GRIS))
    tx.addView(texte(t("Ouverte ", "Opened ") + depuisTexte(a.derniereUtil) + " · " + t("cette semaine : ", "this week: ") + dureeTexte(a.tempsSemaine), 12f, Couleurs.GRIS))
    haut.addView(tx, poids())
    h.addView(haut)
    if (vitale) h.addView(texte(t("⚠ Appli VITALE : la bloquer, la geler ou la retirer peut rendre le téléphone inutilisable.", "⚠ VITAL app: blocking, freezing or removing it can break the phone."), 12.5f, 0xFFFF8A8E.toInt(), gras = true).apply { setPadding(0, dp(10), 0, 0) })

    val chiffres = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    chiffres.addView(mini(t("Appli", "App"), Donnees.taille(a.tailleAppli), Couleurs.TEXTE), poids())
    chiffres.addView(android.view.View(this), LinearLayout.LayoutParams(dp(8), 1))
    chiffres.addView(mini(t("Données", "Data"), Donnees.taille(a.tailleDonnees), Couleurs.TEXTE), poids())
    chiffres.addView(android.view.View(this), LinearLayout.LayoutParams(dp(8), 1))
    chiffres.addView(mini("Cache", Donnees.taille(a.tailleCache), Couleurs.ROSE), poids())
    col.addView(chiffres, lp().apply { bottomMargin = dp(8) })
    val chiffres2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    chiffres2.addView(mini("RAM", if (a.ram > 0) Donnees.taille(a.ram) else "—", Couleurs.TEXTE), poids())
    chiffres2.addView(android.view.View(this), LinearLayout.LayoutParams(dp(8), 1))
    chiffres2.addView(mini(t("Batterie 24 h", "Battery 24 h"), a.batterie?.let { String.format(Locale.FRANCE, "%.0f mAh", it) } ?: "—", Couleurs.TEXTE), poids())
    col.addView(chiffres2, lp().apply { bottomMargin = dp(12) })
    if (!Shell.actif()) col.addView(texte(t("RAM et batterie par appli : contrôle total nécessaire.", "Per-app RAM and battery: full control needed."), 11.5f, Couleurs.GRIS).apply { setPadding(dp(4), 0, 0, dp(8)) })

    fun avecVitale(action: String, faire: () -> Unit) {
        if (vitale) confirmer(t("Appli vitale !", "Vital app!"), t("$action « ${a.nom} » peut bloquer le téléphone (écran, appels, clavier…). Continuer quand même ?", "$action \"${a.nom}\" may break the phone. Continue anyway?")) { faire() }
        else faire()
    }

    section(col, t("Actions", "Actions"))
    ligne(col, "⏻", t("Forcer l'arrêt", "Force stop"), t("Ferme l'appli et libère sa RAM tout de suite", "Closes the app and frees its RAM now"), null) {
        avecVitale(t("Arrêter", "Stopping")) { Applis.forcerArret(this, a.pkg); toast(t("Arrêtée", "Stopped")) }
    }
    ligne(col, "⛔", if (a.bloquee) t("Débloquer l'arrière-plan", "Unblock background") else t("Bloquer en arrière-plan et au démarrage", "Block background and startup"),
        t("Elle ne tourne plus quand tu ne l'utilises pas", "It no longer runs when you're not using it"), if (a.bloquee) "✓" else null) {
        avecVitale(t("Bloquer", "Blocking")) {
            val ok = Applis.bloquerFond(this, a.pkg, !a.bloquee)
            if (ok) { a.bloquee = !a.bloquee; toast(if (a.bloquee) t("Bloquée", "Blocked") else t("Débloquée", "Unblocked")) }
            rafraichir()
        }
    }
    ligne(col, "❄", if (a.active) t("Geler (désactiver)", "Freeze (disable)") else t("Dégeler", "Unfreeze"),
        t("Icône cachée, ne tourne plus, réversible", "Icon hidden, doesn't run, reversible"), null) {
        avecVitale(t("Geler", "Freezing")) {
            if (Applis.geler(this, a.pkg, a.active)) { a.active = !a.active; toast(if (a.active) t("Dégelée", "Unfrozen") else t("Gelée", "Frozen")) }
            rafraichir()
        }
    }
    ligne(col, "✦", t("Vider le cache", "Clear cache"), Donnees.taille(a.tailleCache), null) {
        if (Applis.viderCache(this, a.pkg)) { Prefs.ajouterLibere(a.tailleCache); a.tailleCache = 0; toast(t("Cache vidé", "Cache cleared")); rafraichir() }
    }
    val notifsBloquees = Shell.actif() && Applis.notifsBloquees(a.pkg)
    ligne(col, "🔕", if (notifsBloquees) t("Réactiver les notifications", "Turn notifications back on") else t("Bloquer les notifications", "Block notifications"), null, null) {
        Applis.bloquerNotifs(this, a.pkg, !notifsBloquees); rafraichir()
    }
    ligne(col, "⚙", t("Réglages Android de l'appli", "Android app settings"), null, "›") { Applis.ouvrirReglagesAppli(this, a.pkg) }

    // permissions
    if (a.permissions.isNotEmpty()) {
        section(col, t("Permissions sensibles", "Sensitive permissions"))
        val c = carte(col)
        a.permissions.forEach { (g, ok) ->
            interrupteur(c, Applis.nomPerm(g), if (ok) t("Autorisée", "Allowed") else t("Refusée", "Denied"), ok) { v ->
                if (Applis.changerPermission(this, a.pkg, g, v)) { a.permissions = a.permissions.map { if (it.first == g) g to v else it }; rafraichir() }
            }
        }
    }

    // sécurité
    section(col, t("Sécurité", "Security"))
    val s = carte(col, bord = if (a.suspecte) Couleurs.ROUGE else null)
    val niveau = when { a.score >= 50 -> t("Risque élevé", "High risk"); a.score >= 20 -> t("À surveiller", "Watch"); else -> t("Rien d'anormal", "Nothing unusual") }
    s.addView(texte("$niveau · ${a.score}/100", 15f, if (a.score >= 50) Couleurs.ROUGE else if (a.score >= 20) 0xFFE0B13A.toInt() else Couleurs.VERT, gras = true))
    a.raisons.forEach { s.addView(texte("• $it", 12.5f, Couleurs.TEXTE).apply { setPadding(0, dp(3), 0, 0) }) }
    if (a.suspecte) s.addView(texte(t("Signature non officielle et installée hors store : probablement une version crackée ou modifiée. Elle peut contenir un logiciel espion.",
        "Unofficial signature and sideloaded: probably a cracked or modded version. It may contain spyware."), 12.5f, 0xFFFF8A8E.toInt()).apply { setPadding(0, dp(8), 0, 0) })
    s.addView(texte(t("Détection par indices (signature, source, outils de patch) : pas une certitude.", "Clue-based detection: not a certainty."), 11f, Couleurs.GRIS).apply { setPadding(0, dp(6), 0, 0) })
    val tr = a.traqueurs
    if (tr == null) s.addView(boutonContour(t("Chercher les mouchards", "Scan for trackers")) {
        Travail.lancer(this, t("Recherche des mouchards", "Scanning trackers"), { Applis.scannerTraqueurs(a) }, { r -> a.traqueurs = r; rafraichir() })
        rafraichir()
    }) else s.addView(texte(if (tr.isEmpty()) t("Mouchards : aucun connu trouvé", "Trackers: none known found") else t("Mouchards : ", "Trackers: ") + tr.joinToString(", "), 12.5f, Couleurs.TEXTE).apply { setPadding(0, dp(8), 0, 0) })

    // désinstallation
    section(col, t("Désinstaller", "Uninstall"))
    boutonPlein(col, t("Sauvegarder puis désinstaller", "Back up then uninstall"), Couleurs.ROUGE) {
        avecVitale(t("Désinstaller", "Uninstalling")) {
            confirmer(t("Désinstaller « ${a.nom} » ?", "Uninstall \"${a.nom}\"?"),
                t("L'APK est d'abord copié dans NexusAI/Coffre pour pouvoir la réinstaller. Les données de l'appli (comptes, réglages) ne sont pas sauvegardées.",
                    "The APK is first copied to NexusAI/Coffre so you can reinstall it. App data (accounts, settings) is not backed up.")) {
                Travail.lancer(this, t("Sauvegarde et désinstallation", "Backup and uninstall"), {
                    Travail.point(0, 2, t("Copie de l'APK…", "Copying the APK…"))
                    val ok = Applis.sauvegarder(a) != null
                    Travail.point(1, 2, t("Désinstallation…", "Uninstalling…"))
                    ok to Applis.desinstaller(this, a)
                }, { r ->
                    val (sauve, retire) = r ?: (false to false)
                    if (!sauve) toast(t("⚠ Sauvegarde impossible (APK protégé).", "⚠ Backup failed (protected APK)."))
                    if (retire && Shell.actif()) { Applis.cache = Applis.cache.filter { it.pkg != a.pkg }; toast(t("Désinstallée. Réinstallable depuis le Coffre.", "Uninstalled. Reinstall from the vault.")); retour() }
                    else rafraichir()
                })
                rafraichir()
            }
        }
    }
    col.addView(boutonContour(t("Sauvegarder seulement (APK)", "Back up only (APK)")) {
        Thread { val ok = Applis.sauvegarder(a) != null; runOnUiThread { toast(if (ok) t("APK copié dans NexusAI/Coffre", "APK copied to NexusAI/Coffre") else t("Sauvegarde impossible", "Backup failed")) } }.start()
    })
}

// ====================================================================== COFFRE DES APPLIS

fun MainActivity.ecranCoffreApplis() {
    val col = page()
    entete(col, t("Coffre des applis", "App vault"), "NexusAI/Coffre", retour = true)
    val l = Applis.sauvegardes()
    if (l.isEmpty()) {
        carte(col).addView(texte(t("Aucune sauvegarde. Chaque désinstallation faite ici copie l'APK dans le coffre.", "No backups. Every uninstall done here copies the APK into the vault."), 14f, Couleurs.TEXTE))
        return
    }
    val fmt = SimpleDateFormat("d MMM yyyy", if (L.en) Locale.ENGLISH else Locale.FRANCE)
    col.addView(texte(t("${l.size} applis · ${Donnees.taille(l.sumOf { it.taille })}", "${l.size} apps · ${Donnees.taille(l.sumOf { it.taille })}"), 13f, Couleurs.GRIS).apply { setPadding(dp(4), 0, 0, dp(8)) })
    l.forEach { s ->
        val c = carte(col)
        c.addView(texte(s.nom, 15f, Couleurs.TEXTE, gras = true))
        c.addView(texte("v${s.version} · ${fmt.format(Date(s.date))} · ${Donnees.taille(s.taille)}" + (if (s.systeme) t(" · système", " · system") else ""), 12f, Couleurs.GRIS))
        deuxBoutons(c, pilule(t("Réinstaller", "Reinstall")) {
            if (!packageManager.canRequestPackageInstalls() && !(s.systeme && Shell.actif())) {
                toast(t("Autorise l'installation d'applis pour NexusAI, puis réessaie.", "Allow installing apps for NexusAI, then try again."))
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
                return@pilule
            }
            Thread { val ok = Applis.reinstaller(this, s); runOnUiThread { toast(if (ok) t("Android va te demander de confirmer.", "Android will ask you to confirm.") else t("Réinstallation impossible", "Reinstall failed")); Applis.cache = emptyList() } }.start()
        }, boutonContour(t("Supprimer", "Delete")) {
            confirmer(t("Supprimer cette sauvegarde ?", "Delete this backup?"), s.nom) { s.dossier.deleteRecursively(); rafraichir() }
        })
    }
}

// ====================================================================== BOOST / RAM

fun MainActivity.ecranBoost() {
    val col = page()
    entete(col, t("Boost & RAM", "Boost & RAM"), t("Libère la mémoire, contrôle le démarrage", "Free memory, control startup"), retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val (u, tt) = Applis.ram(this)
    val pc = if (tt > 0) (u * 100 / tt).toInt() else 0
    val v = carte(col, vedette = true)
    v.gravity = Gravity.CENTER_HORIZONTAL
    v.addView(AnneauProgression(this).apply { pourcent = pc.toFloat() })
    v.addView(texte(t("RAM utilisée : ${Donnees.taille(u)} sur ${Donnees.taille(tt)}", "RAM used: ${Donnees.taille(u)} of ${Donnees.taille(tt)}"), 13.5f, Couleurs.TEXTE).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
    EtatApplis.finBoost?.let { v.addView(texte("✓ $it", 13.5f, Couleurs.VERT, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }) }

    fun lancerBoost(intelligent: Boolean) {
        Travail.lancer(this, t("Boost", "Boost"), {
            Travail.point(0, 1, t("Arrêt des applis en arrière-plan…", "Stopping background apps…"))
            Applis.boost(this, intelligent)
        }, { r ->
            val (n, o) = r ?: (0 to 0L)
            EtatApplis.finBoost = t("$n applis arrêtées · ${Donnees.taille(o)} libérés", "$n apps stopped · ${Donnees.taille(o)} freed")
            WidgetNexus.majTous(this); rafraichir()
        })
        rafraichir()
    }
    deuxBoutons(col, pilule(t("⚡ Boost rapide", "⚡ Quick boost")) { lancerBoost(false) },
        boutonContour(t("Boost intelligent", "Smart boost")) { lancerBoost(true) })
    col.addView(texte(t("Intelligent : épargne les applis utilisées dans les 30 dernières minutes.", "Smart: spares apps used in the last 30 minutes."), 11.5f, Couleurs.GRIS).apply { setPadding(dp(4), dp(6), 0, dp(10)) })
    if (!Shell.actif()) ligne(col, "◇", t("Mode limité", "Limited mode"), t("Sans contrôle total, Android limite fortement le boost.", "Without full control, Android heavily limits boosting."), "›", 0xFFE0B13A.toInt()) { sous { ecranShizuku() } }

    section(col, t("Automatique", "Automatic"))
    val c = carte(col)
    interrupteur(c, t("Mode Jeu", "Game mode") + "  · PRO", t("Boost, animations coupées, notifications en pause", "Boost, animations off, notifications paused"), Prefs.modeJeu) { on ->
        Thread { val m = Outils.modeJeu(this, on); runOnUiThread { toast(if (on) m.ifEmpty { t("Mode Jeu activé", "Game mode on") } else t("Mode Jeu désactivé", "Game mode off")); rafraichir() } }.start()
    }
    interrupteur(c, t("Réduire les animations", "Reduce animations"), t("Le téléphone paraît plus rapide", "The phone feels faster"), Prefs.animationsReduites) { on ->
        if (!Outils.animations(on)) { sous { ecranShizuku() } } else rafraichir()
    }
    c.addView(texte(t("Boost auto quand la RAM dépasse :", "Auto boost when RAM goes over:") + "  · PRO", 13.5f, Couleurs.TEXTE).apply { setPadding(0, dp(10), 0, dp(6)) })
    puces(c, listOf("0" to t("Jamais", "Never"), "75" to "75 %", "85" to "85 %", "90" to "90 %"), Prefs.seuilBoost.toString()) { Prefs.seuilBoost = it.toInt(); rafraichir() }

    // applis au démarrage
    section(col, t("Lancées au démarrage", "Launched at startup"))
    val apps = Applis.cache
    if (apps.isEmpty()) { col.addView(texte(t("Chargement…", "Loading…"), 13f, Couleurs.GRIS)); chargerApplis(); return }
    val dem = apps.filter { it.demarrage && !it.systeme }.sortedByDescending { it.ram }
    val cd = carte(col)
    if (dem.isEmpty()) cd.addView(texte(t("Aucune appli perso au démarrage.", "No user app at startup."), 13.5f, Couleurs.TEXTE))
    dem.forEach { a ->
        interrupteur(cd, a.nom, (if (a.ram > 0) "RAM ${Donnees.taille(a.ram)} · " else "") + t("ouverte ", "opened ") + depuisTexte(a.derniereUtil), !a.bloquee) { autoriser ->
            if (Applis.bloquerFond(this, a.pkg, !autoriser)) a.bloquee = !autoriser
            rafraichir()
        }
    }
    cd.addView(texte(t("Activé = autorisée à tourner en fond et au démarrage.", "On = allowed to run in background and at startup."), 11.5f, Couleurs.GRIS).apply { setPadding(0, dp(6), 0, 0) })

    // liste blanche
    section(col, t("Jamais arrêtées par le boost", "Never stopped by boost"))
    val blanche = Prefs.listeBlanche
    val cb = carte(col)
    if (blanche.isEmpty()) cb.addView(texte(t("Aucune. Ajoute ici ta musique, ton GPS, tes messageries…", "None. Add your music, GPS, messaging apps…"), 13f, Couleurs.GRIS))
    blanche.forEach { p ->
        val nom = apps.firstOrNull { it.pkg == p }?.nom ?: p
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        l.addView(texte(nom, 14f, Couleurs.TEXTE), poids())
        l.addView(texte(t("Retirer", "Remove"), 13f, Couleurs.ROSE, gras = true).apply { setOnClickListener { Prefs.listeBlanche = blanche - p; rafraichir() } })
        cb.addView(l)
    }
    cb.addView(boutonContour(t("+ Ajouter une appli", "+ Add an app")) {
        val choix = apps.filter { !it.systeme && it.pkg !in blanche }.sortedBy { it.nom.lowercase(Locale.ROOT) }
        android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(t("Toujours garder", "Always keep"))
            .setItems(choix.map { it.nom }.toTypedArray()) { _, i -> Prefs.listeBlanche = blanche + choix[i].pkg; rafraichir() }
            .setNegativeButton(t("Annuler", "Cancel"), null).show()
    })
}
