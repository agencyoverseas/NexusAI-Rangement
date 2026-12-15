package fr.nexusai.rangement

import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.CancellationSignal
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import java.util.Locale

object EtatPlus {
    var coffreOuvert = false
    var progresMaj = -1
}

// ====================================================================== PLUS

fun MainActivity.ecranPlus() {
    val col = page()
    entete(col, t("Plus", "More"), getString(R.string.app_name) + " v${BuildConfig.VERSION_NAME}")

    // carte Pro
    val pro = carte(col, vedette = true)
    if (BuildConfig.PRO) {
        pro.addView(texte(t("✓ Édition Pro : tout est débloqué", "✓ Pro edition: everything unlocked"), 16f, Couleurs.VERT, gras = true))
        pro.addView(texte(t("Boost auto + widget, Mode Jeu, nettoyage programmé, rapport mensuel, photos similaires et floues, compression, coffre-fort, rapport sécurité.",
            "Auto boost + widget, Game mode, scheduled cleaning, monthly report, similar/blurry photos, compression, safe, security report."), 12.5f, 0xFFC9C9D1.toInt()).apply { setPadding(0, dp(4), 0, 0) })
        if (!Shell.actif()) pro.addView(texte(t("Démarre Shizuku pour activer aussi les caches, la RAM, le démarrage et les permissions.", "Start Shizuku to also enable caches, RAM, startup and permissions."), 12.5f, 0xFFE0B13A.toInt()).apply { setPadding(0, dp(6), 0, 0) })
    } else {
        pro.addView(texte("NexusAI Rangement Pro", 16f, Couleurs.TEXTE, gras = true))
        pro.addView(texte(t("Bientôt : boost auto + widget, Mode Jeu, nettoyage programmé, rapport mensuel, photos similaires et floues, compression, coffre-fort, rapport sécurité. Tout est débloqué pendant la phase de test.",
            "Coming: auto boost + widget, Game mode, scheduled cleaning, monthly report, similar/blurry photos, compression, safe, security report. Everything is unlocked during testing."), 12.5f, 0xFFC9C9D1.toInt()).apply { setPadding(0, dp(4), 0, 0) })
    }

    section(col, t("Contrôle", "Control"))
    ligne(col, if (Shell.actif()) "◆" else "◇", t("Contrôle total (Shizuku)", "Full control (Shizuku)"), if (Shell.actif()) t("Actif", "Active") else t("Non actif : mode limité", "Inactive: limited mode"), "›",
        if (Shell.actif()) Couleurs.VERT else 0xFFE0B13A.toInt()) { sous { ecranShizuku() } }
    ligne(col, "⇩", t("Mises à jour", "Updates"), MiseAJour.disponible?.let { t("Version ${it.nom} disponible", "Version ${it.nom} available") } ?: t("Vérifier sur GitHub", "Check on GitHub"), "›") { sous { ecranMiseAJour() } }

    section(col, t("Outils", "Tools"))
    ligne(col, "▮", t("Batterie", "Battery"), t("Santé, température, applis qui la vident", "Health, temperature, draining apps"), "›") { sous { ecranBatterie() } }
    ligne(col, "◎", t("Gestion des permissions", "Permission manager"), t("Qui a accès au micro, à la caméra, à ta position…", "Who can use mic, camera, location…"), "›") { sous { ecranPermissions() } }
    ligne(col, "🔕", t("Bloqueur de notifications", "Notification blocker"), t("Coupe les applis qui te dérangent", "Mute apps that bother you"), "›") { sous { ecranNotifs() } }
    ligne(col, "🔒", pro(t("Coffre-fort", "Safe")), t("Cache des fichiers derrière un code", "Hide files behind a PIN"), "›") { sous { ecranCoffreFort() } }
    ligne(col, "⌖", t("Mouchards", "Trackers"), t("Traqueurs publicitaires dans tes applis", "Ad trackers in your apps"), "›") { sous { ecranMouchards() } }
    ligne(col, "⚠", pro(t("Rapport sécurité", "Security report")), t("Applis crackées, hors store, outils de patch", "Cracked apps, sideloaded, patch tools"), "›") { sous { ecranRapportSecurite() } }
    ligne(col, "◔", pro(t("Rapport du mois", "Monthly report")), t("Espace libéré, applis bloquées, boosts", "Space freed, apps blocked, boosts"), "›") { sous { ecranRapportMensuel() } }
    ligne(col, "🗑", t("« À supprimer »", "Recycle bin"), Donnees.taille(Corbeille.taille()), "›") { sous { ecranCorbeille() } }
    ligne(col, "↻", t("Historique des rangements", "Sorting history"), null, "›") { sous { ecranHistorique() } }

    // réglages
    section(col, t("Réglages", "Settings"))
    val r = carte(col)
    r.addView(texte(t("Langue", "Language"), 14f, Couleurs.TEXTE).apply { setPadding(0, dp(4), 0, dp(6)) })
    puces(r, listOf("auto" to t("Comme le téléphone", "Phone default"), "fr" to "Français", "en" to "English"), Prefs.langue) { Prefs.langue = it; ouvrir(MainActivity.Onglet.PLUS) }
    r.addView(texte(t("Vider « À supprimer » automatiquement après", "Auto-empty the recycle bin after"), 14f, Couleurs.TEXTE).apply { setPadding(0, dp(4), 0, dp(6)) })
    puces(r, listOf("0" to t("Jamais", "Never"), "7" to t("7 jours", "7 days"), "30" to t("30 jours", "30 days"), "90" to t("90 jours", "90 days")), Prefs.delaiCorbeille.toString()) { Prefs.delaiCorbeille = it.toInt(); rafraichir() }
    r.addView(texte(t("Vider les caches automatiquement", "Clear caches automatically"), 14f, Couleurs.TEXTE).apply { setPadding(0, dp(4), 0, dp(6)) })
    puces(r, listOf("non" to t("Non", "No"), "jour" to t("Chaque jour", "Daily"), "lun" to t("Le lundi", "Mondays"), "dim" to t("Le dimanche", "Sundays")), Prefs.cachesAuto) { Prefs.cachesAuto = it; rafraichir() }
    interrupteur(r, t("Rappel de nettoyage hebdo", "Weekly cleaning reminder"), t("Notification le lundi avec l'espace à libérer", "Monday notification with space to free"), Prefs.rappelHebdo) { Prefs.rappelHebdo = it; rafraichir() }
    interrupteur(r, t("Prévenir des mises à jour", "Notify about updates"), t("Vérification à l'ouverture et une fois par jour", "Checked at launch and once a day"), Prefs.notifMaj) { Prefs.notifMaj = it; rafraichir() }
    interrupteur(r, t("Mode Expert", "Expert mode"), t("Affiche les applis système cachées et les options avancées", "Shows hidden system apps and advanced options"), Prefs.modeExpert) { Prefs.modeExpert = it; Applis.cache = emptyList(); rafraichir() }

    section(col, t("Rangement de la musique", "Music sorting"))
    ligne(col, "♫", t("Artistes & genres", "Artists & genres"), t("Ta liste artiste = genre", "Your artist = genre list"), "›") { editerArtistes() }
    val ex = donnees.exclus()
    val ce = carte(col)
    ce.addView(titre(t("Dossiers exclus", "Excluded folders")))
    if (ex.isEmpty()) ce.addView(texte(t("Aucun. Ces dossiers ne sont jamais touchés.", "None. These folders are never touched."), 12.5f, Couleurs.GRIS))
    ex.forEach { p ->
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        l.addView(texte(p.removePrefix(stockage.path), 13f, Couleurs.TEXTE), poids())
        l.addView(texte(t("Retirer", "Remove"), 13f, Couleurs.ROSE, gras = true).apply { setOnClickListener { donnees.retirerExclu(p); rafraichir() } })
        ce.addView(l)
    }
    ce.addView(boutonContour(t("+ Exclure un dossier", "+ Exclude a folder")) { choisirDossier(MainActivity.CODE_EXCLU) })

    col.addView(texte("NexusAI Rangement · by NexusAI Agency", 11f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
}

// ====================================================================== SHIZUKU

fun MainActivity.ecranShizuku() {
    val col = page()
    entete(col, t("Contrôle total", "Full control"), t("Sans root, grâce à Shizuku", "No root, thanks to Shizuku"), retour = true)
    val inst = Shell.installe(this); val dem = Shell.demarre(); val aut = Shell.autorise()
    val v = carte(col, vedette = true)
    v.addView(texte(if (aut) t("✓ Contrôle total actif", "✓ Full control active") else t("Mode limité", "Limited mode"), 18f, if (aut) Couleurs.VERT else 0xFFE0B13A.toInt(), gras = true))
    v.addView(texte(t("Débloque : caches de toutes les applis, Android/data, RAM et batterie par appli, blocage au démarrage, geler, désinstaller sans confirmation, permissions, animations.",
        "Unlocks: all app caches, Android/data, per-app RAM and battery, startup blocking, freeze, silent uninstall, permissions, animations."), 12.5f, 0xFFC9C9D1.toInt()).apply { setPadding(0, dp(6), 0, 0) })

    fun etape(n: Int, fait: Boolean, titre: String, detail: String, bouton: String?, action: (() -> Unit)?) {
        val c = carte(col, bord = if (fait) 0xFF1E5C38.toInt() else null)
        val h = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        h.addView(texte(if (fait) "✓" else "$n", 14f, android.graphics.Color.WHITE, gras = true).apply {
            gravity = Gravity.CENTER; background = if (fait) rond(Couleurs.VERT) else rond(Couleurs.MAGENTA)
        }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) })
        h.addView(texte(titre, 15f, Couleurs.TEXTE, gras = true), poids())
        c.addView(h)
        c.addView(texte(detail, 12.5f, Couleurs.GRIS).apply { setPadding(dp(40), dp(4), 0, 0) })
        if (!fait && bouton != null && action != null) c.addView(pilule(bouton, action), lp().apply { topMargin = dp(10) })
    }
    etape(1, inst, t("Installer Shizuku", "Install Shizuku"), t("Appli gratuite et open source (Play Store ou GitHub).", "Free open-source app (Play Store or GitHub)."), t("Ouvrir le Play Store", "Open Play Store")) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Shell.PAQUET_SHIZUKU}"))) }
        catch (e: Exception) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases"))) }
    }
    etape(2, dem, t("Démarrer Shizuku", "Start Shizuku"),
        t("Réglages › À propos › appuie 7 fois sur « Numéro de build » (options développeur). Active « Débogage sans fil ». Dans Shizuku : « Démarrer via débogage sans fil » puis « Associer » avec le code. À refaire après chaque redémarrage du téléphone.",
            "Settings › About › tap \"Build number\" 7 times. Turn on \"Wireless debugging\". In Shizuku: \"Start via wireless debugging\" then \"Pair\" with the code. Redo after each phone restart."),
        if (inst) t("Ouvrir Shizuku", "Open Shizuku") else null) {
        packageManager.getLaunchIntentForPackage(Shell.PAQUET_SHIZUKU)?.let { startActivity(it) }
    }
    etape(3, aut, t("Autoriser NexusAI", "Allow NexusAI"), t("Une fenêtre Shizuku te demande d'autoriser l'appli.", "A Shizuku window asks you to allow the app."), if (dem) t("Autoriser", "Allow") else null) {
        Shell.demanderAutorisation()
    }
    if (aut) {
        col.addView(boutonContour(t("Tester le contrôle", "Test control")) {
            Thread { val r = Shell.exec("id"); runOnUiThread { toast(if (r.ok) "OK · " + r.sortie.take(40) else t("Échec : ", "Failed: ") + r.erreur.take(80)) } }.start()
        })
    }
    col.addView(texte(t("Shizuku tourne avec les droits « shell » d'Android (comme un câble ADB), pas les droits root. Il s'arrête au redémarrage : l'appli te le rappellera par une notification.",
        "Shizuku runs with Android \"shell\" rights (like ADB), not root. It stops on reboot: the app will remind you with a notification."), 11.5f, Couleurs.GRIS).apply { setPadding(dp(4), dp(12), dp(4), 0) })
}

// ====================================================================== MISE À JOUR

fun MainActivity.ecranMiseAJour() {
    val col = page()
    entete(col, t("Mise à jour", "Update"), t("Version installée : ", "Installed: ") + BuildConfig.VERSION_NAME, retour = true)
    val v = MiseAJour.disponible
    if (v == null) {
        val c = carte(col)
        c.addView(texte(t("Tu as la dernière version.", "You're up to date."), 16f, Couleurs.TEXTE, gras = true))
        c.addView(texte(t("Vérifié automatiquement à l'ouverture et une fois par jour.", "Checked automatically at launch and once a day."), 12.5f, Couleurs.GRIS))
        boutonPlein(col, t("Vérifier maintenant", "Check now")) {
            toast(t("Vérification…", "Checking…"))
            Thread {
                val r = try { MiseAJour.verifier(this) } catch (e: Exception) { null }
                runOnUiThread { if (r == null) toast(t("Aucune nouvelle version (ou pas de réseau).", "No new version (or no network).")); rafraichir() }
            }.start()
        }
        return
    }
    val c = carte(col, vedette = true)
    c.addView(texte(t("Version ${v.nom} disponible", "Version ${v.nom} available"), 19f, Couleurs.TEXTE, gras = true))
    c.addView(texte(Donnees.taille(v.taille) + (if (v.obligatoire) t(" · mise à jour obligatoire", " · required update") else ""), 12.5f, if (v.obligatoire) 0xFFFF8A8E.toInt() else Couleurs.LILAS))
    val n = carte(col)
    n.addView(titre(t("Nouveautés", "What's new")))
    n.addView(texte(v.notes.replace("[obligatoire]", "").trim().ifEmpty { "—" }, 13.5f, Couleurs.TEXTE))
    if (EtatPlus.progresMaj >= 0) {
        val p = carte(col)
        p.addView(texte(t("Téléchargement… ${EtatPlus.progresMaj} %", "Downloading… ${EtatPlus.progresMaj} %"), 14f, Couleurs.TEXTE))
        p.addView(barreRemplie(EtatPlus.progresMaj), lp().apply { height = dp(8); topMargin = dp(8) })
        return
    }
    boutonPlein(col, t("Télécharger et installer", "Download and install")) {
        if (!packageManager.canRequestPackageInstalls()) {
            toast(t("Autorise « Installer des applis inconnues » pour NexusAI, puis reviens.", "Allow \"Install unknown apps\" for NexusAI, then come back."))
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return@boutonPlein
        }
        EtatPlus.progresMaj = 0; rafraichir()
        Thread {
            val f = MiseAJour.telecharger(this, v) { pc -> runOnUiThread { if (pc != EtatPlus.progresMaj) { EtatPlus.progresMaj = pc; if (sousEcran) rafraichir() } } }
            runOnUiThread {
                EtatPlus.progresMaj = -1
                if (f == null) toast(t("Téléchargement échoué. Réessaie.", "Download failed. Try again.")) else MiseAJour.installer(this, f)
                rafraichir()
            }
        }.start()
    }
    if (!v.obligatoire) col.addView(texte(t("Plus tard", "Later"), 14f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0); setOnClickListener { retour() } })
    else col.addView(texte(t("Cette version est obligatoire : l'appli reste sur cet écran tant qu'elle n'est pas installée.", "This version is required: the app stays on this screen until it's installed."), 12f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) })
}

// ====================================================================== BATTERIE

fun MainActivity.ecranBatterie() {
    val col = page()
    entete(col, t("Batterie", "Battery"), null, retour = true)
    val b = Outils.batterie(this)
    val v = carte(col, vedette = true)
    v.gravity = Gravity.CENTER_HORIZONTAL
    v.addView(AnneauProgression(this).apply { pourcent = b.niveau.toFloat() })
    v.addView(texte((if (b.enCharge) t("En charge · ", "Charging · ") else "") + t("Santé : ", "Health: ") + b.sante, 14f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
    v.addView(texte("${b.temperature} °C · ${b.tension} mV", 13f, if (b.temperature >= 40f) Couleurs.ROUGE else Couleurs.GRIS).apply { gravity = Gravity.CENTER })
    if (b.temperature >= 40f) col.addView(texte(t("⚠ Téléphone chaud : ferme les applis lourdes, retire la coque pendant la charge.", "⚠ Phone is hot: close heavy apps, remove the case while charging."), 13f, 0xFFFF8A8E.toInt()).apply { setPadding(dp(4), 0, 0, dp(10)) })
    section(col, t("Ce qui consomme (24 h)", "What drains it (24 h)"))
    if (!Shell.actif()) { ligne(col, "◇", t("Contrôle total nécessaire", "Full control needed"), t("Android ne donne la conso par appli qu'en mode contrôle total.", "Android only gives per-app usage with full control."), "›", 0xFFE0B13A.toInt()) { sous { ecranShizuku() } }; return }
    val apps = Applis.cache.filter { (it.batterie ?: 0.0) > 0.0 }.sortedByDescending { it.batterie }
    if (Applis.cache.isEmpty()) { col.addView(texte(t("Chargement…", "Loading…"), 13f, Couleurs.GRIS)); chargerApplis(); return }
    if (apps.isEmpty()) { carte(col).addView(texte(t("Pas encore de mesure (recharge l'appli après quelques heures d'utilisation).", "No data yet."), 13.5f, Couleurs.TEXTE)); return }
    val max = apps.first().batterie ?: 1.0
    val c = carte(col)
    apps.take(15).forEach { a ->
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setOnClickListener { sous { ecranAppDetail(a.pkg) } } }
        jauge(l, a.nom, String.format(Locale.FRANCE, "%.0f mAh", a.batterie ?: 0.0), ((a.batterie ?: 0.0) * 100 / max).toInt())
        c.addView(l)
    }
}

// ====================================================================== PERMISSIONS

fun MainActivity.ecranPermissions() {
    val col = page()
    entete(col, t("Permissions", "Permissions"), t("Touche une appli pour retirer un accès", "Tap an app to remove an access"), retour = true)
    val apps = Applis.cache
    if (apps.isEmpty()) { col.addView(texte(t("Chargement…", "Loading…"), 13f, Couleurs.GRIS)); chargerApplis(); return }
    Applis.PERMS.keys.forEach { g ->
        val avec = apps.filter { !it.systeme && it.permissions.any { p -> p.first == g && p.second } }
        if (avec.isEmpty()) return@forEach
        val c = carte(col)
        c.addView(texte("${Applis.nomPerm(g)} · ${avec.size}", 15f, Couleurs.TEXTE, gras = true))
        avec.sortedBy { it.nom.lowercase(Locale.ROOT) }.forEach { a ->
            val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            l.addView(ImageView(this).apply { setImageDrawable(iconeAppli(a.pkg)) }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(10) })
            l.addView(texte(a.nom, 13.5f, Couleurs.TEXTE), poids())
            l.addView(texte(t("Retirer", "Revoke"), 13f, Couleurs.ROSE, gras = true).apply {
                setPadding(dp(10), dp(8), 0, dp(8))
                setOnClickListener { if (Applis.changerPermission(this@ecranPermissions, a.pkg, g, false)) { a.permissions = a.permissions.map { if (it.first == g) g to false else it }; rafraichir() } }
            })
            l.setOnClickListener { sous { ecranAppDetail(a.pkg) } }
            c.addView(l)
        }
    }
}

// ====================================================================== NOTIFICATIONS

fun MainActivity.ecranNotifs() {
    val col = page()
    entete(col, t("Notifications", "Notifications"), t("Coupe les applis qui te dérangent", "Mute apps that bother you"), retour = true)
    if (!Shell.actif()) col.addView(texte(t("Sans contrôle total, chaque appli ouvre ses réglages de notification Android.", "Without full control, each app opens its Android notification settings."), 12.5f, Couleurs.GRIS).apply { setPadding(dp(4), 0, 0, dp(8)) })
    val apps = Applis.cache.filter { !it.systeme && it.active }.sortedBy { it.nom.lowercase(Locale.ROOT) }
    if (Applis.cache.isEmpty()) { col.addView(texte(t("Chargement…", "Loading…"), 13f, Couleurs.GRIS)); chargerApplis(); return }
    val bloquees = if (Shell.actif()) {
        val s = Shell.exec("cmd appops query-op POST_NOTIFICATION ignore 2>/dev/null", 8).sortie
        s.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    } else emptySet()
    val c = carte(col)
    apps.forEach { a ->
        interrupteur(c, a.nom, null, a.pkg !in bloquees) { on -> Applis.bloquerNotifs(this, a.pkg, !on); rafraichir() }
    }
}

// ====================================================================== COFFRE-FORT

fun MainActivity.ecranCoffreFort() {
    val col = page()
    entete(col, t("Coffre-fort", "Safe"), t("Fichiers cachés derrière un code", "Files hidden behind a PIN"), retour = true)
    if (Prefs.pinCoffre.isEmpty()) {
        val c = carte(col)
        c.addView(texte(t("Crée un code (4 chiffres ou plus). Les fichiers mis au coffre disparaissent de la galerie et des autres applis.", "Create a PIN (4+ digits). Files in the safe disappear from the gallery and other apps."), 13.5f, Couleurs.TEXTE))
        c.addView(texte(t("Important : les fichiers sont cachés, pas chiffrés. Si tu oublies le code, ils restent dans NexusAI/.coffre-fort.", "Important: files are hidden, not encrypted. If you forget the PIN, they stay in NexusAI/.coffre-fort."), 12f, Couleurs.GRIS).apply { setPadding(0, dp(8), 0, 0) })
        boutonPlein(col, t("Créer mon code", "Create my PIN")) {
            saisir(t("Nouveau code", "New PIN"), "", mot = true) { p1 ->
                if (p1.length < 4) { toast(t("4 chiffres minimum", "4 digits minimum")); return@saisir }
                saisir(t("Confirme le code", "Confirm PIN"), "", mot = true) { p2 ->
                    if (p1 != p2) toast(t("Les codes ne correspondent pas", "PINs don't match"))
                    else { Prefs.pinCoffre = Outils.hacher(p1); EtatPlus.coffreOuvert = true; rafraichir() }
                }
            }
        }
        return
    }
    if (!EtatPlus.coffreOuvert) {
        val c = carte(col, vedette = true)
        c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(texte("🔒", 34f, Couleurs.TEXTE).apply { gravity = Gravity.CENTER })
        c.addView(texte(t("Coffre verrouillé", "Safe locked"), 16f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER })
        boutonPlein(col, t("Entrer le code", "Enter PIN")) {
            saisir(t("Code", "PIN"), "", mot = true) { p -> if (Outils.hacher(p) == Prefs.pinCoffre) { EtatPlus.coffreOuvert = true; rafraichir() } else toast(t("Code incorrect", "Wrong PIN")) }
        }
        col.addView(boutonContour(t("Empreinte / visage", "Fingerprint / face")) {
            try {
                BiometricPrompt.Builder(this).setTitle(t("Ouvrir le coffre-fort", "Open the safe"))
                    .setNegativeButton(t("Annuler", "Cancel"), mainExecutor) { _, _ -> }
                    .build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { EtatPlus.coffreOuvert = true; rafraichir() }
                    })
            } catch (e: Exception) { toast(t("Biométrie indisponible", "Biometrics unavailable")) }
        })
        return
    }
    val l = Outils.contenuCoffre()
    val v = carte(col, vedette = true)
    v.addView(texte(t("${l.size} fichiers · ${Donnees.taille(l.sumOf { it.length() })}", "${l.size} files · ${Donnees.taille(l.sumOf { it.length() })}"), 16f, Couleurs.TEXTE, gras = true))
    v.addView(texte(t("Pour ajouter : Fichiers › ⋮ › Mettre au coffre-fort", "To add: Files › ⋮ › Move to safe"), 12.5f, Couleurs.GRIS))
    deuxBoutons(col, boutonContour(t("Verrouiller", "Lock")) { EtatPlus.coffreOuvert = false; rafraichir() },
        boutonContour(t("Changer le code", "Change PIN")) {
            saisir(t("Nouveau code", "New PIN"), "", mot = true) { p -> if (p.length >= 4) { Prefs.pinCoffre = Outils.hacher(p); toast(t("Code changé", "PIN changed")) } }
        })
    val c = carte(col)
    if (l.isEmpty()) c.addView(texte(t("Vide.", "Empty."), 13.5f, Couleurs.GRIS))
    l.forEach { f ->
        val li = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)); setOnClickListener { ouvrirFichier(f) } }
        li.addView(apercu(f), LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
        li.addView(texte(f.name, 13f, Couleurs.TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }, poids())
        li.addView(texte(t("Sortir", "Restore"), 13f, Couleurs.ROSE, gras = true).apply {
            setPadding(dp(10), dp(8), 0, dp(8))
            setOnClickListener { if (Outils.sortirDuCoffre(f)) { toast(t("Remis à sa place", "Restored")); rafraichir() } }
        })
        c.addView(li)
    }
}

// ====================================================================== MOUCHARDS & SÉCURITÉ

fun MainActivity.ecranMouchards() {
    val col = page()
    entete(col, t("Mouchards", "Trackers"), t("Traqueurs publicitaires et analytiques", "Ad and analytics trackers"), retour = true)
    if (Travail.actif) { blocTravail(col); return }
    val apps = Applis.cache.filter { !it.systeme }
    if (Applis.cache.isEmpty()) { col.addView(texte(t("Chargement…", "Loading…"), 13f, Couleurs.GRIS)); chargerApplis(); return }
    val faits = apps.filter { it.traqueurs != null }
    if (faits.size < apps.size) boutonPlein(col, t("Analyser ${apps.size - faits.size} applis", "Scan ${apps.size - faits.size} apps")) {
        val reste = apps.filter { it.traqueurs == null }
        Travail.lancer(this, t("Recherche des mouchards", "Scanning trackers"), {
            reste.forEachIndexed { i, a -> Travail.point(i + 1, reste.size, a.nom); a.traqueurs = Applis.scannerTraqueurs(a) }
            true
        }, { rafraichir() })
        rafraichir()
    }
    val avec = faits.filter { !it.traqueurs.isNullOrEmpty() }.sortedByDescending { it.traqueurs?.size ?: 0 }
    if (faits.isNotEmpty()) {
        val v = carte(col, vedette = true)
        v.addView(texte(t("${avec.size} applis sur ${faits.size} contiennent des mouchards", "${avec.size} of ${faits.size} apps contain trackers"), 15f, Couleurs.TEXTE, gras = true))
        val parTraqueur = avec.flatMap { it.traqueurs ?: emptyList() }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }
        parTraqueur.take(8).forEach { (n, k) -> v.addView(texte("$n : $k", 12.5f, 0xFFC9C9D1.toInt())) }
    }
    avec.forEach { a -> ligne(col, "⌖", a.nom, a.traqueurs?.joinToString(", "), "${a.traqueurs?.size}") { sous { ecranAppDetail(a.pkg) } } }
    col.addView(texte(t("Détection par signatures connues dans le code de l'appli (comme Exodus Privacy). Les bloquer demande un pare-feu ou de désinstaller l'appli.",
        "Detection by known signatures in the app code (like Exodus Privacy)."), 11.5f, Couleurs.GRIS).apply { setPadding(dp(4), dp(10), dp(4), 0) })
}

fun MainActivity.ecranRapportSecurite() {
    val col = page()
    entete(col, t("Rapport sécurité", "Security report"), t("Applis crackées, hors store, risques", "Cracked, sideloaded, risks"), retour = true)
    val apps = Applis.cache
    if (apps.isEmpty()) { col.addView(texte(t("Chargement…", "Loading…"), 13f, Couleurs.GRIS)); chargerApplis(); return }
    val susp = apps.filter { it.suspecte }
    val hors = apps.filter { it.horsStore && !it.suspecte }
    val risque = apps.filter { !it.suspecte && it.score in 20..49 }
    val note = (100 - susp.size * 20 - hors.size * 3 - risque.size * 2 - (if (Applis.patcheurPresent) 25 else 0)).coerceIn(0, 100)
    val v = carte(col, vedette = true)
    v.gravity = Gravity.CENTER_HORIZONTAL
    v.addView(AnneauProgression(this).apply { pourcent = note.toFloat() })
    v.addView(texte(when { note >= 80 -> t("Téléphone sain", "Phone looks safe"); note >= 50 -> t("Quelques risques", "Some risks"); else -> t("Risque élevé", "High risk") }, 16f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
    if (Applis.patcheurPresent) ligne(col, "⚠", t("Outil de crack installé", "Cracking tool installed"), t("Lucky Patcher, magasin pirate ou équivalent. Il modifie d'autres applis : à désinstaller.", "Lucky Patcher, pirate store or similar: uninstall it."), null, Couleurs.ROUGE)
    section(col, t("Probablement crackées / modifiées", "Likely cracked / modified") + " · ${susp.size}")
    if (susp.isEmpty()) col.addView(texte(t("Aucune.", "None."), 13f, Couleurs.GRIS).apply { setPadding(dp(4), 0, 0, dp(8)) })
    susp.forEach { a ->
        val l = ligne(col, "⚠", a.nom, a.raisons.joinToString(" · "), "${a.score}", Couleurs.ROUGE) { sous { ecranAppDetail(a.pkg) } }
        l.background = cadre(0xFF2A1215.toInt(), 16, 0x88E5484D.toInt())
    }
    section(col, t("Installées hors store", "Sideloaded") + " · ${hors.size}")
    hors.forEach { a -> ligne(col, "⬢", a.nom, t("Source : ", "Source: ") + (a.installeur ?: t("APK", "APK")), "${a.score}") { sous { ecranAppDetail(a.pkg) } } }
    if (risque.isNotEmpty()) {
        section(col, t("À surveiller", "To watch") + " · ${risque.size}")
        risque.forEach { a -> ligne(col, "◎", a.nom, a.raisons.joinToString(" · "), "${a.score}", 0xFFE0B13A.toInt()) { sous { ecranAppDetail(a.pkg) } } }
    }
    col.addView(texte(t("Indices utilisés : signature différente de l'éditeur officiel, installation hors store, appli débogable, permissions lourdes, outils de patch présents. Ce n'est pas une preuve.",
        "Clues: signature differs from official publisher, sideloaded, debuggable, heavy permissions, patch tools present. Not proof."), 11.5f, Couleurs.GRIS).apply { setPadding(dp(4), dp(10), dp(4), 0) })
}

fun MainActivity.ecranRapportMensuel() {
    val col = page()
    entete(col, t("Rapport du mois", "Monthly report"), null, retour = true)
    val l1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    l1.addView(mini(t("Libéré ce mois", "Freed this month"), Donnees.taille(Prefs.libereMois), Couleurs.VERT), poids())
    l1.addView(android.view.View(this), LinearLayout.LayoutParams(dp(10), 1))
    l1.addView(mini(t("Libéré au total", "Freed overall"), Donnees.taille(Prefs.libereTotal), Couleurs.TEXTE), poids())
    val l2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    l2.addView(mini(t("Applis bloquées", "Apps blocked"), "${Prefs.bloqueesMois}", Couleurs.ROSE), poids())
    l2.addView(android.view.View(this), LinearLayout.LayoutParams(dp(10), 1))
    l2.addView(mini(t("Boosts", "Boosts"), "${Prefs.boostsMois}", Couleurs.LILAS), poids())
    col.addView(l1, lp().apply { bottomMargin = dp(10) })
    col.addView(l2, lp().apply { bottomMargin = dp(12) })
    val h = donnees.historique()
    val c = carte(col)
    c.addView(titre(t("Rangements", "Sorting runs")))
    c.addView(texte(t("${h.size} passages · ${h.sumOf { it.ranges }} fichiers rangés", "${h.size} runs · ${h.sumOf { it.ranges }} files sorted"), 13.5f, Couleurs.TEXTE))
    val corb = Corbeille.liste()
    c.addView(texte(t("« À supprimer » : ${corb.size} éléments · ${Donnees.taille(corb.sumOf { it.taille })}", "Recycle bin: ${corb.size} items · ${Donnees.taille(corb.sumOf { it.taille })}"), 13.5f, Couleurs.TEXTE))
    col.addView(texte(t("Remis à zéro le 1er de chaque mois, avec une notification de résumé.", "Reset on the 1st of each month, with a summary notification."), 11.5f, Couleurs.GRIS).apply { setPadding(dp(4), dp(8), 0, 0) })
}

