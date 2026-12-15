package fr.nexusai.rangement

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.InputType
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/**
 * Écran principal : 5 onglets (Accueil · Nettoyer · Applis · Fichiers · Plus) et des sous-écrans.
 * Les écrans eux-mêmes sont dans Ecran*.kt (fonctions d'extension de cette activité).
 */
class MainActivity : Activity() {

    enum class Onglet { ACCUEIL, RANGER, NETTOYER, APPLIS, FICHIERS, PLUS }

    companion object {
        const val CODE_DOSSIER = 42
        const val CODE_EXCLU = 43
        const val CODE_DEST = 44
        @Volatile var auPremierPlan = false
    }

    lateinit var donnees: Donnees
    lateinit var contenu: FrameLayout
    lateinit var barreOnglets: LinearLayout
    var onglet = Onglet.ACCUEIL
    private val pile = ArrayList<() -> Unit>()
    val sousEcran get() = pile.isNotEmpty()
    val main = Handler(Looper.getMainLooper())

    var etat: Etat? = null
    @Volatile var calculEnCours = false
    var periode = 0
    var lecteur: MediaPlayer? = null

    /** Action à faire quand l'utilisateur a choisi un dossier de destination (Déplacer / Copier vers…). */
    var surDestination: ((File) -> Unit)? = null

    val stockage: File get() = Environment.getExternalStorageDirectory()

    // ================================================================== cycle de vie

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        donnees = Donnees(this)
        window.statusBarColor = Couleurs.FOND
        window.navigationBarColor = Couleurs.FOND

        val racine = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Couleurs.FOND) }
        contenu = FrameLayout(this)
        racine.addView(contenu, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        barreOnglets = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF121215.toInt())
            setPadding(0, dp(6), 0, dp(8))
        }
        racine.addView(barreOnglets, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(racine)

        Shell.surChangement = { main.post { if (Shell.actif()) Thread { Shell.autoAutoriser(this) }.start(); if (!Travail.actif) rafraichir() } }
        if (Build.VERSION.SDK_INT >= 33) try { requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 9) } catch (_: Exception) {}

        if (!donnees.bienvenueVue || !aLaPermission()) ecranBienvenue() else { ouvrir(Onglet.ACCUEIL); traiterIntent(intent) }
        // vérification des mises à jour à l'ouverture
        Thread { try { MiseAJour.verifier(this); main.post { if (onglet == Onglet.ACCUEIL && !sousEcran && donnees.bienvenueVue) rafraichir() } } catch (_: Exception) {} }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        traiterIntent(intent)
    }

    private fun traiterIntent(i: Intent?) {
        when (i?.getStringExtra("ouvrir")) {
            "nettoyer" -> ouvrir(Onglet.NETTOYER)
            "maj" -> { ouvrir(Onglet.ACCUEIL); sous { ecranMiseAJour() } }
            "plus" -> ouvrir(Onglet.PLUS)
            "shizuku" -> { ouvrir(Onglet.PLUS); sous { ecranShizuku() } }
        }
        i?.removeExtra("ouvrir")
    }

    override fun onResume() {
        super.onResume()
        auPremierPlan = true
        if (!donnees.bienvenueVue && aLaPermission()) ecranBienvenue()
        else if (donnees.bienvenueVue && !Travail.actif) rafraichir()
        WidgetNexus.majTous(this)
    }

    override fun onPause() {
        super.onPause()
        auPremierPlan = false
        arreterLecture()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (sousEcran) retour()
        else if (onglet != Onglet.ACCUEIL && donnees.bienvenueVue) ouvrir(Onglet.ACCUEIL)
        else super.onBackPressed()
    }

    fun aLaPermission() = Environment.isExternalStorageManager()

    fun demanderPermission() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    // ================================================================== navigation

    fun ouvrir(o: Onglet) {
        onglet = o
        pile.clear()
        arreterLecture()
        dessinerOnglets()
        when (o) {
            Onglet.ACCUEIL -> ecranAccueil()
            Onglet.RANGER -> ecranRanger()
            Onglet.NETTOYER -> ecranNettoyer()
            Onglet.APPLIS -> ecranApplis()
            Onglet.FICHIERS -> ecranFichiers()
            Onglet.PLUS -> ecranPlus()
        }
    }

    /** Ouvre un sous-écran (le bouton retour revient au précédent). */
    fun sous(ecran: () -> Unit) {
        arreterLecture()
        pile.add(ecran)
        ecran()
    }

    fun retour() {
        arreterLecture()
        if (pile.isNotEmpty()) pile.removeAt(pile.size - 1)
        if (pile.isEmpty()) ouvrir(onglet) else pile.last().invoke()
    }

    /** Redessine l'écran courant en gardant la position de défilement. */
    fun rafraichir() {
        val y = (contenu.getChildAt(0) as? ScrollView)?.scrollY ?: 0
        if (pile.isEmpty()) {
            dessinerOnglets()
            when (onglet) {
                Onglet.ACCUEIL -> ecranAccueil(); Onglet.RANGER -> ecranRanger(); Onglet.NETTOYER -> ecranNettoyer(); Onglet.APPLIS -> ecranApplis()
                Onglet.FICHIERS -> ecranFichiers(); Onglet.PLUS -> ecranPlus()
            }
        } else pile.last().invoke()
        (contenu.getChildAt(0) as? ScrollView)?.let { sv -> sv.post { sv.scrollTo(0, y) } }
    }

    fun dessinerOnglets() {
        barreOnglets.visibility = View.VISIBLE
        barreOnglets.removeAllViews()
        val defs = listOf(
            Triple(Onglet.ACCUEIL, Icone.ACCUEIL, t("Accueil", "Home")),
            Triple(Onglet.RANGER, Icone.RANGER, t("Ranger", "Sort")),
            Triple(Onglet.NETTOYER, Icone.ETOILE, t("Nettoyer", "Clean")),
            Triple(Onglet.APPLIS, Icone.APPLIS, t("Applis", "Apps")),
            Triple(Onglet.FICHIERS, Icone.DOSSIER, t("Fichiers", "Files")),
            Triple(Onglet.PLUS, Icone.MENU, t("Plus", "More"))
        )
        for ((o, ic, nom) in defs) {
            val actif = o == onglet
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(4), 0, dp(2))
                setOnClickListener { if (!Travail.actif || o == onglet) ouvrir(o) else { ouvrir(o) } }
                contentDescription = nom
            }
            item.addView(Icone(this, ic, if (actif) Couleurs.ROSE else Couleurs.GRIS, 24), LinearLayout.LayoutParams(dp(24), dp(24)))
            item.addView(TextView(this).apply {
                text = nom; textSize = 10f; gravity = Gravity.CENTER; maxLines = 1
                setTextColor(if (actif) Couleurs.TEXTE else Couleurs.GRIS)
                if (actif) typeface = Typeface.DEFAULT_BOLD
            })
            barreOnglets.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** Met une colonne défilante dans la zone de contenu et la renvoie. */
    fun page(): LinearLayout {
        contenu.removeAllViews()
        arreterTicker()
        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(24))
        }
        scroll.addView(col)
        contenu.addView(scroll)
        return col
    }

    fun entete(col: LinearLayout, titre: String, sousTitre: String?, retour: Boolean = false) {
        val ligne = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (retour) {
            ligne.addView(FrameLayout(this).apply {
                background = cadre(Couleurs.CARTE, 12, Couleurs.BORD)
                addView(Icone(this@MainActivity, Icone.RETOUR, Couleurs.TEXTE, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
                setOnClickListener { retour() }
                contentDescription = t("Retour", "Back")
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(12) })
        } else {
            ligne.addView(LogoN(this, 44), LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(12) })
        }
        val textes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textes.addView(TextView(this).apply { text = titre; textSize = 21f; setTextColor(Couleurs.TEXTE); typeface = Typeface.DEFAULT_BOLD })
        if (sousTitre != null) textes.addView(TextView(this).apply { text = sousTitre; textSize = 12.5f; setTextColor(Couleurs.GRIS) })
        ligne.addView(textes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ligne.addView(LogoN(this, 38, dore = true), LinearLayout.LayoutParams(dp(38), dp(38)))
        col.addView(ligne, lp().apply { bottomMargin = dp(16) })
    }

    // ================================================================== travail en cours (Pause / Annuler)

    private var ticker: Runnable? = null

    fun arreterTicker() { ticker?.let { main.removeCallbacks(it) }; ticker = null }

    /** Carte de progression avec Pause / Reprendre, Annuler et « Continuer en arrière-plan ». */
    fun blocTravail(col: LinearLayout) {
        val c = carte(col, vedette = true)
        // la carte occupe toute la hauteur disponible, contenu centré
        c.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        c.gravity = Gravity.CENTER
        c.setPadding(dp(18), dp(24), dp(18), dp(24))
        c.addView(texte(Travail.titre, 19f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER })
        val taille = ((resources.displayMetrics.widthPixels / resources.displayMetrics.density) * 0.62f).toInt().coerceIn(180, 300)
        val a = AnneauProgression(this, taille)
        c.addView(a, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(28); bottomMargin = dp(22) })
        val etatTv = texte("", 15f, Couleurs.LILAS, gras = true).apply { gravity = Gravity.CENTER }
        c.addView(etatTv)
        val fichierTv = texte("", 13f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; maxLines = 3; minLines = 3; setPadding(0, dp(6), 0, dp(20)) }
        c.addView(fichierTv)
        val chiffres = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val vus = mini(t("Éléments vus", "Items seen"), "0", Couleurs.TEXTE)
        val trouve = mini(t("Trouvé", "Found"), "—", Couleurs.VERT)
        val reste = mini(t("Restant", "Left"), "—", Couleurs.TEXTE)
        chiffres.addView(vus, poids()); chiffres.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        chiffres.addView(trouve, poids()); chiffres.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        chiffres.addView(reste, poids())
        c.addView(chiffres, lp())
        val dureeTv = texte("", 12.5f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(6)) }
        c.addView(dureeTv, lp())

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pause = boutonContour(if (Travail.enPause) t("▶  Reprendre", "▶  Resume") else t("❚❚  Pause", "❚❚  Pause")) {}
        pause.setOnClickListener {
            if (Travail.enPause) Travail.reprendre() else Travail.pause()
            pause.text = if (Travail.enPause) t("▶  Reprendre", "▶  Resume") else t("❚❚  Pause", "❚❚  Pause")
        }
        val annuler = boutonContour(t("✕  Annuler", "✕  Cancel")) {
            confirmer(t("Annuler ?", "Cancel?"), t("Le travail s'arrête. Rien n'a été modifié pendant l'analyse.", "The task stops. Nothing was changed during the scan.")) { Travail.annuler() }
        }.apply { background = cadre(Color.TRANSPARENT, 12, Couleurs.ROUGE); setTextColor(0xFFFF8A8E.toInt()) }
        btns.addView(pause, LinearLayout.LayoutParams(0, dp(54), 1f).apply { rightMargin = dp(6); topMargin = dp(14) })
        btns.addView(annuler, LinearLayout.LayoutParams(0, dp(54), 1f).apply { leftMargin = dp(6); topMargin = dp(14) })
        c.addView(btns, lp())
        c.addView(texte(t("Continuer en arrière-plan", "Continue in background"), 15f, Couleurs.LILAS, gras = true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(20), 0, dp(4))
            setOnClickListener { toast(t("Une notification te préviendra à la fin.", "A notification will tell you when it's done.")); moveTaskToBack(true) }
        })

        val r = object : Runnable {
            override fun run() {
                a.pourcent = Travail.pourcent
                etatTv.text = if (Travail.enPause) t("En pause", "Paused") else t("En cours…", "Working…")
                fichierTv.text = Travail.message
                (vus.getChildAt(1) as TextView).text = String.format(Locale.FRANCE, "%,d / %,d", Travail.fait, Travail.total)
                (trouve.getChildAt(1) as TextView).text = Travail.trouve.ifEmpty { "—" }
                (reste.getChildAt(1) as TextView).text = Travail.restant?.let { s -> if (s >= 60) "${s / 60} min" else "$s s" } ?: "—"
                val ecoule = if (Travail.debut > 0) (System.currentTimeMillis() - Travail.debut) / 1000 else 0
                dureeTv.text = t("Temps écoulé : ", "Elapsed: ") + (if (ecoule >= 60) "${ecoule / 60} min ${ecoule % 60} s" else "$ecoule s")
                if (Travail.actif) main.postDelayed(this, 400)
            }
        }
        ticker = r
        main.post(r)
    }

    // ================================================================== bienvenue

    fun ecranBienvenue() {
        barreOnglets.visibility = View.GONE
        val col = page()
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.addView(View(this), LinearLayout.LayoutParams(1, dp(40)))
        col.addView(LogoN(this, 84), LinearLayout.LayoutParams(dp(84), dp(84)))
        col.addView(texte("NexusAI Rangement", 26f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
        col.addView(texte(t("Analyse. Range. Libère.", "Scan. Sort. Free up."), 15f, Couleurs.ROSE).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(26)) })
        val c = carte(col)
        listOf(
            t("♫  Ta musique rangée par genre, tes photos par année et mois", "♫  Your music sorted by genre, photos by year and month"),
            t("✦  Nettoyage : caches, fichiers inutiles, restes d'applis, WhatsApp", "✦  Cleaning: caches, junk files, app leftovers, WhatsApp"),
            t("⚡  RAM, applis au démarrage, applis inutiles ou suspectes", "⚡  RAM, startup apps, unused or suspicious apps"),
            t("⧉  Doublons, photos floues, et « À supprimer » : rien n'est effacé sans ton accord", "⧉  Duplicates, blurry photos, and a recycle bin: nothing is erased without you")
        ).forEach { c.addView(texte(it, 14f, Couleurs.TEXTE).apply { setPadding(0, dp(6), 0, dp(6)) }) }

        if (!aLaPermission()) {
            col.addView(texte(t("Pour ranger ton téléphone, l'appli a besoin de l'accès « Gérer tous les fichiers ».", "To tidy your phone, the app needs \"All files access\"."), 13f, Couleurs.GRIS).apply {
                gravity = Gravity.CENTER; setPadding(dp(8), dp(18), dp(8), dp(4))
            })
            boutonPlein(col, t("Autoriser l'accès aux fichiers", "Allow file access")) { demanderPermission() }
        } else {
            col.addView(texte(t("✓ Accès autorisé", "✓ Access granted"), 14f, Couleurs.VERT, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
            boutonPlein(col, t("Commencer", "Start")) {
                donnees.bienvenueVue = true
                ouvrir(Onglet.ACCUEIL)
            }
        }
        col.addView(texte("by NexusAI Agency", 11f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0) })
    }

    fun calculerEtat() {
        if (calculEnCours || !aLaPermission()) return
        calculEnCours = true
        Thread {
            val e = try { donnees.calculerEtat() } catch (ex: Exception) { null }
            runOnUiThread {
                calculEnCours = false
                etat = e
                if (onglet == Onglet.ACCUEIL && !sousEcran && !Travail.actif) ecranAccueil()
            }
        }.start()
    }

    // ================================================================== choix de dossier

    fun choisirDossier(code: Int) {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), code)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val chemin = cheminDepuisUri(uri)
        if (chemin == null || !chemin.isDirectory) { toast(t("Ce dossier n'est pas accessible.", "This folder can't be accessed.")); return }
        when (requestCode) {
            CODE_DOSSIER -> { EtatRanger.dossierChoisi = chemin; EtatRanger.selection.clear(); rafraichir() }
            CODE_EXCLU -> { donnees.ajouterExclu(chemin.absolutePath); rafraichir() }
            CODE_DEST -> { val f = surDestination; surDestination = null; f?.invoke(chemin) }
        }
    }

    /** « primary:Music/Zouk » -> /storage/emulated/0/Music/Zouk */
    fun cheminDepuisUri(uri: Uri): File? = try {
        val id = DocumentsContract.getTreeDocumentId(uri)
        val volume = id.substringBefore(":")
        val reste = id.substringAfter(":", "")
        val base = if (volume.equals("primary", true)) stockage else File("/storage/$volume")
        if (reste.isEmpty()) base else File(base, reste)
    } catch (e: Exception) { null }

    // ================================================================== fichiers : ouvrir, partager, aperçu

    fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase(Locale.ROOT)) ?: "*/*"

    fun uriDe(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.fichiers", f)

    fun ouvrirFichier(f: File) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uriDe(f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) { toast(t("Aucune appli pour ouvrir ce fichier.", "No app can open this file.")) }
    }

    fun partager(fichiers: List<File>) {
        try {
            val uris = ArrayList(fichiers.map { uriDe(it) })
            val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).setType(mime(fichiers[0])).putExtra(Intent.EXTRA_STREAM, uris[0])
            else Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            startActivity(Intent.createChooser(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), t("Partager", "Share")))
        } catch (e: Exception) { toast(t("Partage impossible.", "Can't share.")) }
    }

    fun scanner(chemins: List<String>) {
        if (chemins.isNotEmpty()) chemins.chunked(200).forEach { MediaScannerConnection.scanFile(this, it.toTypedArray(), null, null) }
    }

    fun iconeFichier(f: File): String {
        val x = f.extension.lowercase(Locale.ROOT)
        return when {
            f.isDirectory -> "▰"
            Rangeur.EXT_AUDIO.contains(x) -> "♫"
            Rangeur.EXT_PHOTO.contains(x) -> "▣"
            Rangeur.EXT_VIDEO.contains(x) -> "▶"
            x == "apk" -> "⬢"
            x == "zip" || x == "rar" || x == "7z" -> "⧈"
            else -> x.take(4).uppercase().ifEmpty { "▤" }
        }
    }

    /** Miniature pour photo/vidéo, bouton écouter pour un son, icône sinon. */
    fun apercu(f: File): View {
        val x = f.extension.lowercase(Locale.ROOT)
        if (Rangeur.EXT_AUDIO.contains(x)) {
            return texte("▶", 18f, Couleurs.TEXTE).apply {
                gravity = Gravity.CENTER; background = degradeRond()
                setOnClickListener { ecouter(f, this) }
                contentDescription = t("Écouter", "Play")
            }
        }
        if (Rangeur.EXT_PHOTO.contains(x) || Rangeur.EXT_VIDEO.contains(x)) {
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = cadre(Couleurs.BORD, 8); clipToOutline = true }
            Thread {
                val b: Bitmap? = try {
                    if (Rangeur.EXT_VIDEO.contains(x)) ThumbnailUtils.createVideoThumbnail(f, Size(128, 128), null)
                    else {
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(f.path, o)
                        var s = 1
                        while (o.outWidth / (s * 2) >= 128 && o.outHeight / (s * 2) >= 128) s *= 2
                        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
                    }
                } catch (e: Exception) { null }
                if (b != null) runOnUiThread { iv.setImageBitmap(b) }
            }.start()
            return iv
        }
        return texte(iconeFichier(f), if (iconeFichier(f).length > 1) 10f else 16f, Couleurs.LILAS, gras = true).apply { gravity = Gravity.CENTER; background = cadre(Couleurs.BORD, 10) }
    }

    fun ecouter(f: File, bouton: TextView) {
        val enCours = lecteur
        arreterLecture()
        if (enCours != null && bouton.text == "■") { bouton.text = "▶"; return }
        try {
            lecteur = MediaPlayer().apply {
                setDataSource(f.path)
                setOnCompletionListener { runOnUiThread { bouton.text = "▶" } }
                prepare(); start()
            }
            bouton.text = "■"
        } catch (e: Exception) { toast(t("Lecture impossible : fichier peut-être abîmé.", "Can't play: file may be damaged.")) }
    }

    fun arreterLecture() {
        try { lecteur?.stop() } catch (_: Exception) {}
        try { lecteur?.release() } catch (_: Exception) {}
        lecteur = null
    }

    // ================================================================== briques d'interface

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    fun poids() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    fun cadre(fond: Int, rayon: Int, bord: Int? = null) = GradientDrawable().apply {
        setColor(fond); cornerRadius = dp(rayon).toFloat()
        if (bord != null) setStroke(dp(1), bord)
    }

    fun rond(c: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }

    fun degradeRond() = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Couleurs.ROSE, Couleurs.MAGENTA)).apply {
        cornerRadius = dp(12).toFloat()
    }

    fun carte(col: LinearLayout, vedette: Boolean = false, bord: Int? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = if (vedette) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF2A1430.toInt(), Couleurs.CARTE)).apply {
                cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x55B517C7)
            } else cadre(Couleurs.CARTE, 18, bord ?: Couleurs.BORD)
        }
        col.addView(c, lp().apply { bottomMargin = dp(12) })
        return c
    }

    fun titre(t: String) = texte(t, 16f, Couleurs.TEXTE, gras = true).apply { setPadding(0, 0, 0, dp(6)) }

    fun section(col: LinearLayout, t: String) {
        col.addView(texte(t.uppercase(), 12.5f, Couleurs.GRIS, gras = true).apply { letterSpacing = 0.04f; setPadding(dp(4), dp(6), 0, dp(8)) })
    }

    fun texte(t: String, taille: Float, couleur: Int, gras: Boolean = false) = TextView(this).apply {
        text = t; textSize = taille; setTextColor(couleur)
        if (gras) typeface = Typeface.DEFAULT_BOLD
    }

    fun mini(nom: String, valeur: String, couleur: Int): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = cadre(Couleurs.CARTE, 14, Couleurs.BORD)
        }
        c.addView(texte(nom, 11.5f, Couleurs.GRIS))
        c.addView(texte(valeur, 18f, couleur, gras = true))
        return c
    }

    fun barreRemplie(pc: Int, couleur: Int? = null): View {
        val fond = FrameLayout(this).apply { background = cadre(Couleurs.BORD, 4) }
        val plein = View(this).apply {
            background = if (couleur != null) cadre(couleur, 4) else GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Couleurs.MAGENTA, Couleurs.ROSE)).apply { cornerRadius = dp(4).toFloat() }
        }
        fond.addView(plein, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        fond.post {
            val cible = fond.width * pc.coerceIn(0, 100) / 100
            ValueAnimator.ofInt(0, cible).apply {
                duration = 700
                addUpdateListener { plein.layoutParams = plein.layoutParams.apply { width = it.animatedValue as Int }; plein.requestLayout() }
                start()
            }
        }
        return fond
    }

    /** Ligne « nom ……… valeur » + barre. */
    fun jauge(col: LinearLayout, nom: String, valeur: String, pc: Int, couleur: Int? = null) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        l.addView(texte(nom, 13f, 0xFFC9C9D1.toInt()), poids())
        l.addView(texte(valeur, 13f, Couleurs.TEXTE, gras = true))
        col.addView(l, lp().apply { topMargin = dp(8) })
        col.addView(barreRemplie(pc, couleur), lp().apply { topMargin = dp(5); height = dp(8) })
    }

    fun pilule(t: String, action: () -> Unit) = TextView(this).apply {
        text = t; textSize = 14f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(20), dp(12), dp(20), dp(12)); gravity = Gravity.CENTER
        minHeight = dp(46)
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Couleurs.MAGENTA, Couleurs.ROSE)).apply { cornerRadius = dp(24).toFloat() }
        setOnClickListener { action() }
    }

    fun boutonPlein(col: LinearLayout, t: String, couleur: Int? = null, action: () -> Unit): TextView {
        val b = pilule(t, action).apply {
            textSize = 16f; setPadding(dp(20), dp(15), dp(20), dp(15))
            if (couleur != null) background = cadre(couleur, 26)
        }
        col.addView(b, lp().apply { topMargin = dp(8) })
        return b
    }

    fun boutonContour(t: String, action: () -> Unit) = TextView(this).apply {
        text = t; textSize = 14f; setTextColor(Couleurs.TEXTE); gravity = Gravity.CENTER
        setPadding(dp(14), dp(12), dp(14), dp(12))
        minHeight = dp(46)
        background = cadre(Color.TRANSPARENT, 24, Couleurs.MAGENTA)
        setOnClickListener { action() }
        layoutParams = lp().apply { topMargin = dp(10) }
    }

    /** Deux boutons côte à côte. */
    fun deuxBoutons(col: LinearLayout, b1: TextView, b2: TextView) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        b1.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(5); topMargin = dp(8) }
        b2.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(5); topMargin = dp(8) }
        l.addView(b1); l.addView(b2)
        col.addView(l, lp())
    }

    /** Interrupteur maison (titre, sous-titre, état). */
    fun interrupteur(col: LinearLayout, titre: String, sous: String?, valeur: Boolean, change: (Boolean) -> Unit) {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8)); minimumHeight = dp(48)
        }
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(texte(titre, 14f, Couleurs.TEXTE))
        if (sous != null) tx.addView(texte(sous, 12f, Couleurs.GRIS))
        l.addView(tx, poids())
        val piste = FrameLayout(this).apply { background = cadre(if (valeur) Couleurs.MAGENTA else 0xFF3A3A42.toInt(), 14) }
        piste.addView(View(this).apply { background = rond(Color.WHITE) },
            FrameLayout.LayoutParams(dp(22), dp(22), (if (valeur) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(3); rightMargin = dp(3) })
        l.addView(piste, LinearLayout.LayoutParams(dp(48), dp(28)))
        l.setOnClickListener { change(!valeur) }
        col.addView(l, lp())
    }

    /** Rangée de puces (choix unique). */
    fun puces(col: LinearLayout, options: List<Pair<String, String>>, choisi: String, change: (String) -> Unit) {
        val hs = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((cle, nom) in options) {
            val on = cle == choisi
            l.addView(texte(nom, 13f, if (on) Color.WHITE else 0xFFC9C9D1.toInt(), gras = on).apply {
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = cadre(if (on) 0xFF3A1240.toInt() else Couleurs.CARTE, 20, if (on) Couleurs.ROSE else Couleurs.BORD)
                setOnClickListener { change(cle) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        }
        hs.addView(l)
        col.addView(hs, lp().apply { bottomMargin = dp(10) })
    }

    /** Ligne cliquable : icône · titre/sous-titre · valeur à droite. */
    fun ligne(col: LinearLayout, icone: String, titre: String, sous: String?, droite: String?, couleurIcone: Int = Couleurs.ROSE, clic: (() -> Unit)? = null): LinearLayout {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = cadre(Couleurs.CARTE, 16, Couleurs.BORD)
            if (clic != null) setOnClickListener { clic() }
            minimumHeight = dp(56)
        }
        l.addView(texte(icone, if (icone.length > 2) 11f else 17f, couleurIcone, gras = true).apply { gravity = Gravity.CENTER; background = cadre(0xFF26262B.toInt(), 12) },
            LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(12) })
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(texte(titre, 14f, Couleurs.TEXTE, gras = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (sous != null) tx.addView(texte(sous, 12f, Couleurs.GRIS).apply { maxLines = 3 })
        l.addView(tx, poids())
        if (droite != null) l.addView(texte(droite, 13f, 0xFFC9C9D1.toInt(), gras = true).apply { setPadding(dp(8), 0, 0, 0) })
        col.addView(l, lp().apply { bottomMargin = dp(8) })
        return l
    }

    fun carteChoix(col: LinearLayout, icone: String, titre: String, detail: String, actif: Boolean, clic: () -> Unit): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = cadre(if (actif) 0xFF231628.toInt() else Couleurs.CARTE, 16, if (actif) Couleurs.ROSE else Couleurs.BORD)
            setOnClickListener { clic() }
        }
        c.addView(texte(icone, 20f, if (actif) Couleurs.TEXTE else Couleurs.ROSE).apply {
            gravity = Gravity.CENTER
            background = if (actif) degradeRond() else cadre(Couleurs.BORD, 12)
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(14) })
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(texte(titre, 15f, Couleurs.TEXTE, gras = true))
        tx.addView(texte(detail, 12f, Couleurs.GRIS))
        c.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(texte(if (actif) "✓" else "", 18f, Couleurs.ROSE, gras = true))
        col.addView(c, lp().apply { bottomMargin = dp(10) })
        return c
    }

    /** Case à cocher (ligne entière cliquable). */
    fun caseACocher(col: LinearLayout, titre: String, sous: String?, droite: String?, coche: Boolean, change: (Boolean) -> Unit) {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12)); minimumHeight = dp(56)
            background = cadre(if (coche) 0xFF22102A.toInt() else Couleurs.CARTE, 16, if (coche) Couleurs.ROSE else Couleurs.BORD)
            setOnClickListener { change(!coche) }
        }
        l.addView(texte(if (coche) "✓" else "", 15f, Color.WHITE, gras = true).apply {
            gravity = Gravity.CENTER
            background = if (coche) cadre(Couleurs.MAGENTA, 7) else cadre(Color.TRANSPARENT, 7, 0xFF5A5A66.toInt())
        }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) })
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(texte(titre, 14f, Couleurs.TEXTE, gras = true))
        if (!sous.isNullOrEmpty()) tx.addView(texte(sous, 12f, Couleurs.GRIS))
        l.addView(tx, poids())
        if (droite != null) l.addView(texte(droite, 14f, Couleurs.TEXTE, gras = true).apply { setPadding(dp(8), 0, 0, 0) })
        col.addView(l, lp().apply { bottomMargin = dp(8) })
    }

    fun depliable(parent: LinearLayout, tete: String, lignes: List<String>) {
        val corps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(10), 0, 0, dp(6)) }
        val h = texte("▸  $tete", 14f, Couleurs.TEXTE).apply { setPadding(0, dp(8), 0, dp(8)) }
        h.setOnClickListener {
            val ouvert = corps.visibility == View.VISIBLE
            corps.visibility = if (ouvert) View.GONE else View.VISIBLE
            h.text = (if (ouvert) "▸  " else "▾  ") + tete
            if (!ouvert && corps.childCount == 0) {
                lignes.take(300).forEach { corps.addView(texte("• $it", 12f, Couleurs.GRIS)) }
                if (lignes.size > 300) corps.addView(texte(t("… et ${lignes.size - 300} autres", "… and ${lignes.size - 300} more"), 12f, Couleurs.GRIS))
            }
        }
        parent.addView(h)
        parent.addView(corps)
    }

    fun confirmer(titre: String, message: String, ok: () -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(titre).setMessage(message)
            .setPositiveButton(t("Confirmer", "Confirm")) { _, _ -> ok() }
            .setNegativeButton(t("Annuler", "Cancel"), null)
            .show()
    }

    fun saisir(titre: String, valeur: String, mot: Boolean = false, ok: (String) -> Unit) {
        val zone = EditText(this).apply {
            setText(valeur); setTextColor(Couleurs.TEXTE); textSize = 15f
            inputType = if (mot) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(titre).setView(zone)
            .setPositiveButton("OK") { _, _ -> ok(zone.text.toString()) }
            .setNegativeButton(t("Annuler", "Cancel"), null)
            .show()
    }

    fun ecrireJournal(lignes: List<String>) {
        try {
            val f = File(File(stockage, Environment.DIRECTORY_DOWNLOADS), "NexusAI_Rangement_journal.txt")
            val date = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(java.util.Date())
            f.appendText("\n===== $date =====\n" + lignes.joinToString("\n") + "\n")
        } catch (_: Exception) {}
    }
}
