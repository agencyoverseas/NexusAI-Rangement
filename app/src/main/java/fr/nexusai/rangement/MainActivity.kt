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
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Bundle
import android.os.Environment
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    // ================================================================== état

    private enum class Onglet(val icone: String, val nom: String) {
        ACCUEIL("⌂", "Accueil"), RANGER("✦", "Ranger"), DOUBLONS("⧉", "Doublons"),
        HISTORIQUE("↺", "Historique"), REGLAGES("≡", "Réglages")
    }

    private enum class Categorie(val icone: String, val titre: String, val detail: String) {
        MUSIQUE("♫", "Musique", "Par genre — dossier Music"),
        PHOTOS("▣", "Photos & vidéos", "Par année puis mois — DCIM, Pictures"),
        DOCS("⇩", "Téléchargements", "Par type — dossier Download"),
        VRAC("◫", "Fichiers en vrac", "Racine du téléphone, par type")
    }

    companion object {
        private const val CODE_DOSSIER = 42
        private const val CODE_EXCLU = 43
    }

    private lateinit var donnees: Donnees
    private lateinit var contenu: FrameLayout
    private lateinit var barreOnglets: LinearLayout
    private var onglet = Onglet.ACCUEIL
    private var sousEcran = false

    private var etat: Etat? = null
    @Volatile private var calculEnCours = false
    private var periode = 0 // 0 = ce mois, 1 = 3 mois, 2 = tout

    // Ranger
    private val selection = HashSet<Categorie>()
    private var dossierChoisi: File? = null
    private var typeDossier = Categorie.MUSIQUE
    private var plan: Plan? = null
    @Volatile private var travailEnCours = false
    private var pourcent = 0f
    private var fichierEnCours = ""
    private var messageFin: String? = null
    private var anneauVue: AnneauProgression? = null
    private var texteEnCoursVue: TextView? = null

    // Doublons
    private var groupes: List<GroupeDoublons>? = null
    private val gardes = HashMap<String, Boolean>()
    private var lecteur: MediaPlayer? = null

    private val stockage: File get() = Environment.getExternalStorageDirectory()

    // ================================================================== cycle de vie

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        donnees = Donnees(this)
        window.statusBarColor = Couleurs.FOND
        window.navigationBarColor = Couleurs.FOND

        val racine = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Couleurs.FOND) }
        contenu = FrameLayout(this)
        racine.addView(contenu, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        barreOnglets = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Couleurs.CARTE)
            setPadding(0, dp(6), 0, dp(8))
        }
        racine.addView(barreOnglets, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(racine)

        if (!donnees.bienvenueVue || !aLaPermission()) ecranBienvenue() else ouvrir(Onglet.ACCUEIL)
    }

    override fun onResume() {
        super.onResume()
        if (!donnees.bienvenueVue && aLaPermission()) ecranBienvenue()
        else if (onglet == Onglet.REGLAGES && !sousEcran && donnees.bienvenueVue) ouvrir(Onglet.REGLAGES)
    }

    override fun onPause() {
        super.onPause()
        arreterLecture()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (sousEcran) ouvrir(onglet)
        else if (onglet != Onglet.ACCUEIL && donnees.bienvenueVue) ouvrir(Onglet.ACCUEIL)
        else super.onBackPressed()
    }

    private fun aLaPermission() = Environment.isExternalStorageManager()

    private fun demanderPermission() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    // ================================================================== navigation

    private fun ouvrir(o: Onglet) {
        onglet = o
        sousEcran = false
        arreterLecture()
        dessinerOnglets()
        when (o) {
            Onglet.ACCUEIL -> ecranAccueil()
            Onglet.RANGER -> ecranRanger()
            Onglet.DOUBLONS -> ecranDoublons()
            Onglet.HISTORIQUE -> ecranHistorique()
            Onglet.REGLAGES -> ecranReglages()
        }
    }

    private fun dessinerOnglets() {
        barreOnglets.visibility = View.VISIBLE
        barreOnglets.removeAllViews()
        for (o in Onglet.values()) {
            val actif = o == onglet
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { ouvrir(o) }
            }
            item.addView(TextView(this).apply {
                text = o.icone; textSize = 20f; gravity = Gravity.CENTER
                setTextColor(if (actif) Couleurs.ROSE else Couleurs.GRIS)
            })
            item.addView(TextView(this).apply {
                text = o.nom; textSize = 10.5f; gravity = Gravity.CENTER
                setTextColor(if (actif) Couleurs.TEXTE else Couleurs.GRIS)
                if (actif) typeface = Typeface.DEFAULT_BOLD
            })
            barreOnglets.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** Met une colonne défilante dans la zone de contenu et la renvoie. */
    private fun page(): LinearLayout {
        contenu.removeAllViews()
        anneauVue = null; texteEnCoursVue = null
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(24))
        }
        scroll.addView(col)
        contenu.addView(scroll)
        return col
    }

    private fun entete(col: LinearLayout, titre: String, sousTitre: String?, retour: Boolean = false) {
        val ligne = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (retour) {
            ligne.addView(TextView(this).apply {
                text = "←"; textSize = 24f; setTextColor(Couleurs.TEXTE); setPadding(0, 0, dp(12), 0)
                setOnClickListener { ouvrir(onglet) }
            })
        } else {
            ligne.addView(LogoN(this, 40), LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) })
        }
        val textes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textes.addView(TextView(this).apply { text = titre; textSize = 21f; setTextColor(Couleurs.TEXTE); typeface = Typeface.DEFAULT_BOLD })
        if (sousTitre != null) textes.addView(TextView(this).apply { text = sousTitre; textSize = 12.5f; setTextColor(Couleurs.GRIS) })
        ligne.addView(textes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!retour) ligne.addView(LogoN(this, 36, dore = true), LinearLayout.LayoutParams(dp(36), dp(36)))
        col.addView(ligne, lp().apply { bottomMargin = dp(16) })
    }

    // ================================================================== bienvenue

    private fun ecranBienvenue() {
        barreOnglets.visibility = View.GONE
        val col = page()
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.addView(View(this), LinearLayout.LayoutParams(1, dp(40)))
        col.addView(LogoN(this, 84), LinearLayout.LayoutParams(dp(84), dp(84)))
        col.addView(texte("NexusAI Rangement", 26f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
        col.addView(texte("Analyse. Range. Libère.", 15f, Couleurs.ROSE).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(26)) })
        val c = carte(col)
        listOf(
            "♫  Ta musique rangée par genre : Bouyon, Dancehall, Kompa, Zouk…",
            "▣  Tes photos et vidéos par année puis mois",
            "⇩  Tes téléchargements et fichiers en vrac par type",
            "⧉  Les doublons et fichiers abîmés repérés — rien n'est supprimé sans ton accord"
        ).forEach { c.addView(texte(it, 14f, Couleurs.TEXTE).apply { setPadding(0, dp(6), 0, dp(6)) }) }

        if (!aLaPermission()) {
            col.addView(texte("Pour ranger ton téléphone, l'appli a besoin de l'accès « Gérer tous les fichiers ».", 13f, Couleurs.GRIS).apply {
                gravity = Gravity.CENTER; setPadding(dp(8), dp(18), dp(8), dp(4))
            })
            boutonPlein(col, "Autoriser l'accès aux fichiers") { demanderPermission() }
        } else {
            col.addView(texte("✓ Accès autorisé", 14f, Couleurs.VERT, gras = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
            boutonPlein(col, "Commencer") {
                donnees.bienvenueVue = true
                ouvrir(Onglet.ACCUEIL)
            }
        }
        col.addView(texte("by NexusAI Agency", 11f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0) })
    }

    // ================================================================== accueil

    private fun ecranAccueil() {
        val col = page()
        entete(col, "NexusAI Rangement", "Analyse. Range. Libère.")
        val e = etat
        if (e == null) {
            val c = carte(col)
            c.addView(texte("Analyse de ton téléphone…", 15f, Couleurs.TEXTE))
            c.addView(texte("Calcul de l'espace et des plus gros fichiers, quelques secondes.", 12.5f, Couleurs.GRIS))
            calculerEtat()
            return
        }

        // --- carte vedette : espace
        val v = carte(col, vedette = true)
        v.addView(texte("ESPACE DU TÉLÉPHONE", 11.5f, Couleurs.ROSE, gras = true))
        val utilise = e.total - e.libre
        v.addView(texte("${Donnees.taille(utilise)} utilisés", 28f, Couleurs.TEXTE, gras = true).apply { setPadding(0, dp(6), 0, 0) })
        v.addView(texte("sur ${Donnees.taille(e.total)} · ${Donnees.taille(e.libre)} libres", 13f, Couleurs.GRIS))
        v.addView(barreRemplie((utilise * 100 / e.total.coerceAtLeast(1)).toInt()), lp().apply { topMargin = dp(12); height = dp(8) })
        val ligneBtn = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        ligneBtn.addView(pilule("Tout ranger") { toutRanger() })
        ligneBtn.addView(texte("   Actualiser ↻", 13f, Couleurs.GRIS).apply { setOnClickListener { etat = null; ecranAccueil() } })
        v.addView(ligneBtn, lp().apply { topMargin = dp(14) })

        // --- chiffres clés
        val histo = donnees.historique()
        val dernier = histo.firstOrNull()
        val grille = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val l1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val l2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        l1.addView(chiffre("Fichiers rangés", histo.sumOf { it.ranges }.toLong(), dernier?.ranges?.toLong(), false), poids())
        l1.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        l1.addView(chiffre("Doublons supprimés", histo.sumOf { it.supprimes }.toLong(), dernier?.supprimes?.toLong(), false), poids())
        l2.addView(chiffre("Espace libéré", histo.sumOf { it.octetsLiberes }, dernier?.octetsLiberes, true), poids())
        l2.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        l2.addView(chiffre("À classer", e.aClasser.toLong(), null, false) { ecranAClasser() }, poids())
        grille.addView(l1); grille.addView(l2, lp().apply { topMargin = dp(10) })
        col.addView(grille, lp().apply { bottomMargin = dp(12) })

        // --- répartition
        val r = carte(col)
        r.addView(titre("Répartition de l'espace"))
        val ligneR = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val anneau = Anneau(this).apply { valeurs = e.parCategorie.values.toList() }
        ligneR.addView(anneau)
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

        // --- genres
        if (e.parGenre.isNotEmpty()) {
            val g = carte(col)
            g.addView(titre("Ta musique par genre"))
            g.addView(texte("${e.parGenre.values.sum()} sons dans le dossier Music", 12.5f, Couleurs.GRIS))
            g.addView(Barres(this).apply { donnees = e.parGenre.entries.map { it.key to it.value } }, lp().apply { topMargin = dp(8) })
        }

        // --- espace libéré
        val cl = carte(col)
        val tete = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tete.addView(titre("Espace libéré"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val noms = listOf("Ce mois", "3 mois", "Tout")
        tete.addView(texte("${noms[periode]} ▾", 12.5f, Couleurs.TEXTE).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5)); background = cadre(Couleurs.BORD, 8)
            setOnClickListener { periode = (periode + 1) % 3; ecranAccueil() }
        })
        cl.addView(tete)
        val depuis = Calendar.getInstance().apply {
            when (periode) { 0 -> add(Calendar.MONTH, -1); 1 -> add(Calendar.MONTH, -3); else -> add(Calendar.YEAR, -50) }
        }.timeInMillis
        val passages = histo.filter { it.date >= depuis }.sortedBy { it.date }
        val totalPeriode = passages.sumOf { it.octetsLiberes }
        val ligneT = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        ligneT.addView(texte("+${Donnees.taille(totalPeriode)}", 26f, Couleurs.TEXTE, gras = true))
        ligneT.addView(texte("   ${passages.size} rangement${if (passages.size > 1) "s" else ""}", 12.5f, Couleurs.VERT))
        cl.addView(ligneT, lp().apply { topMargin = dp(6) })
        var cumul = 0L
        val points = mutableListOf(0f)
        passages.forEach { cumul += it.octetsLiberes; points.add(cumul / 1048576f) }
        val fmt = SimpleDateFormat("d MMM", Locale.FRANCE)
        cl.addView(Courbe(this).apply {
            this.points = points
            etiquettes = if (passages.isEmpty()) emptyList() else listOf(fmt.format(Date(passages.first().date)), fmt.format(Date(passages.last().date)))
        }, lp().apply { topMargin = dp(8) })

        // --- plus gros fichiers
        val gf = carte(col)
        gf.addView(titre("Les plus gros fichiers"))
        gf.addView(texte("Touche un fichier pour l'ouvrir, le partager ou le supprimer.", 12f, Couleurs.GRIS).apply { setPadding(0, 0, 0, dp(6)) })
        e.grosFichiers.take(10).forEach { gf.addView(ligneFichier(it)) }
        if (e.grosFichiers.size > 10) {
            gf.addView(texte("Voir plus ›", 14f, Couleurs.ROSE, gras = true).apply {
                setPadding(0, dp(10), 0, 0); setOnClickListener { ecranGrosFichiers() }
            })
        }
    }

    private fun calculerEtat() {
        if (calculEnCours) return
        if (!aLaPermission()) return
        calculEnCours = true
        Thread {
            val e = try { donnees.calculerEtat() } catch (ex: Exception) { null }
            runOnUiThread {
                calculEnCours = false
                etat = e
                if (onglet == Onglet.ACCUEIL && !sousEcran) ecranAccueil()
                if (e == null) Toast.makeText(this, "Impossible de lire la mémoire du téléphone.", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun toutRanger() {
        selection.clear(); selection.addAll(Categorie.values()); dossierChoisi = null
        ouvrir(Onglet.RANGER)
        analyser()
    }

    private fun chiffre(nom: String, valeur: Long, variation: Long?, octets: Boolean, clic: (() -> Unit)? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = cadre(Couleurs.CARTE, 14, Couleurs.BORD)
            if (clic != null) setOnClickListener { clic() }
        }
        c.addView(texte(nom, 12f, Couleurs.GRIS))
        val tv = texte(if (octets) Donnees.taille(0) else "0", 24f, Couleurs.TEXTE, gras = true)
        c.addView(tv)
        compter(tv, valeur, octets)
        when {
            clic != null -> c.addView(texte("Classer ›", 12f, Couleurs.ROSE, gras = true))
            variation != null && variation > 0 -> c.addView(texte("↑ +${if (octets) Donnees.taille(variation) else variation.toString()} la dernière fois", 11.5f, Couleurs.VERT))
            else -> c.addView(texte("—", 11.5f, Couleurs.GRIS))
        }
        return c
    }

    /** Chiffre qui défile de 0 à sa valeur. */
    private fun compter(tv: TextView, valeur: Long, octets: Boolean) {
        if (valeur <= 0) { tv.text = if (octets) Donnees.taille(0) else "0"; return }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            addUpdateListener {
                val v = (valeur * (it.animatedValue as Float)).toLong()
                tv.text = if (octets) Donnees.taille(v) else String.format(Locale.FRANCE, "%,d", v)
            }
            start()
        }
    }

    // ================================================================== gros fichiers

    private fun ecranGrosFichiers() {
        sousEcran = true
        val col = page()
        entete(col, "Plus gros fichiers", "Les 50 fichiers qui prennent le plus de place", retour = true)
        val c = carte(col)
        (etat?.grosFichiers ?: emptyList()).forEach { c.addView(ligneFichier(it)) }
    }

    private fun ligneFichier(f: File): LinearLayout {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { actionsFichier(f) }
        }
        l.addView(texte(iconeFichier(f), 16f, Couleurs.TEXTE).apply {
            gravity = Gravity.CENTER; background = cadre(Couleurs.BORD, 10)
        }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(12) })
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(texte(f.name, 13.5f, Couleurs.TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
        t.addView(texte(f.parentFile?.path?.removePrefix(stockage.path)?.ifEmpty { "/" } ?: "", 11.5f, Couleurs.GRIS).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START })
        l.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        l.addView(texte(Donnees.taille(f.length()), 13f, Couleurs.TEXTE, gras = true).apply { setPadding(dp(8), 0, 0, 0) })
        return l
    }

    private fun iconeFichier(f: File): String {
        val x = f.extension.lowercase(Locale.ROOT)
        return when {
            Rangeur.EXT_AUDIO.contains(x) -> "♫"
            Rangeur.EXT_PHOTO.contains(x) -> "▣"
            Rangeur.EXT_VIDEO.contains(x) -> "▶"
            x == "apk" -> "⬢"
            x == "zip" || x == "rar" || x == "7z" -> "⧈"
            else -> "▤"
        }
    }

    private fun actionsFichier(f: File) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(f.name)
            .setItems(arrayOf("Ouvrir", "Partager", "Supprimer")) { _, i ->
                when (i) {
                    0 -> avecUri(f) { uri, mime ->
                        val vue = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try { startActivity(vue) } catch (e: Exception) { toast("Aucune appli pour ouvrir ce fichier.") }
                    }
                    1 -> avecUri(f) { uri, mime ->
                        val envoi = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(envoi, "Partager"))
                    }
                    else -> confirmer("Supprimer ${f.name} ?", "${Donnees.taille(f.length())} seront libérés. Suppression définitive.") {
                        val o = f.length()
                        if (f.delete()) {
                            donnees.ajouterPassage(Passage(System.currentTimeMillis(), 0, 1, o, etat?.aClasser ?: 0, listOf("SUPPRIMÉ  ${f.path}  (gros fichier)")))
                            MediaScannerConnection.scanFile(this, arrayOf(f.path), null, null)
                            toast("Supprimé")
                            etat = null
                            ouvrir(Onglet.ACCUEIL)
                        } else toast("Impossible de supprimer ce fichier.")
                    }
                }
            }
            .show()
    }

    /** Obtient une adresse content:// partageable via le média du téléphone (sans bibliothèque externe). */
    private fun avecUri(f: File, action: (Uri, String) -> Unit) {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase(Locale.ROOT)) ?: "*/*"
        MediaScannerConnection.scanFile(this, arrayOf(f.path), arrayOf(mime)) { _, uri ->
            runOnUiThread {
                if (uri != null) action(uri, mime) else toast("Ce fichier ne peut pas être ouvert d'ici.")
            }
        }
    }

    // ================================================================== ranger

    private fun ecranRanger() {
        val col = page()
        entete(col, "Ranger", "Choisis quoi ranger, analyse, puis applique.")

        if (travailEnCours) { blocProgression(col); return }

        val fin = messageFin
        if (fin != null) {
            val c = carte(col, vedette = true)
            c.addView(texte("✓ Rangement terminé", 18f, Couleurs.VERT, gras = true))
            c.addView(texte(fin, 13.5f, Couleurs.TEXTE).apply { setPadding(0, dp(6), 0, 0) })
            c.addView(pilule("OK") { messageFin = null; ecranRanger() }, lp().apply { topMargin = dp(12) })
        }

        val p = plan
        if (p != null) { blocResultat(col, p); return }

        // cartes de catégories
        val e = etat
        val tout = carteChoix(col, "◉", "Tout le téléphone", "Musique, photos, téléchargements et fichiers en vrac", selection.size == Categorie.values().size) {
            if (selection.size == Categorie.values().size) selection.clear() else { selection.addAll(Categorie.values()); dossierChoisi = null }
            ecranRanger()
        }
        tout.alpha = 1f
        for (cat in Categorie.values()) {
            val info = when (cat) {
                Categorie.MUSIQUE -> e?.parCategorie?.get("Musique")?.let { " · ${Donnees.taille(it)}" }
                Categorie.PHOTOS -> e?.let { " · ${Donnees.taille((it.parCategorie["Photos"] ?: 0L) + (it.parCategorie["Vidéos"] ?: 0L))}" }
                else -> null
            } ?: ""
            carteChoix(col, cat.icone, cat.titre, cat.detail + info, selection.contains(cat)) {
                if (!selection.remove(cat)) { selection.add(cat); dossierChoisi = null }
                ecranRanger()
            }
        }

        // dossier précis
        val cd = carte(col)
        cd.addView(titre("Ou un dossier précis"))
        val d = dossierChoisi
        if (d == null) {
            cd.addView(boutonContour("Choisir un dossier") { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), CODE_DOSSIER) })
        } else {
            cd.addView(texte("📁 ${d.path.removePrefix(stockage.path).ifEmpty { "/" }}", 14f, Couleurs.TEXTE))
            cd.addView(texte("Le ranger comme :", 12.5f, Couleurs.GRIS).apply { setPadding(0, dp(8), 0, dp(4)) })
            val puces = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(Categorie.MUSIQUE, Categorie.PHOTOS, Categorie.DOCS).forEach { c ->
                puces.addView(texte(c.titre, 12.5f, if (typeDossier == c) Couleurs.TEXTE else Couleurs.GRIS, gras = typeDossier == c).apply {
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = if (typeDossier == c) cadre(Couleurs.VIOLET, 14, Couleurs.ROSE) else cadre(Couleurs.FOND, 14, Couleurs.BORD)
                    setOnClickListener { typeDossier = c; ecranRanger() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
            }
            cd.addView(puces)
            cd.addView(texte("Annuler ce dossier", 13f, Couleurs.GRIS).apply { setPadding(0, dp(10), 0, 0); setOnClickListener { dossierChoisi = null; ecranRanger() } })
        }

        // à classer
        val aClasser = e?.aClasser ?: 0
        if (aClasser > 0) {
            carteChoix(col, "?", "$aClasser sons à classer", "Choisis le genre des artistes inconnus", false) { ecranAClasser() }
        }

        boutonPlein(col, "Analyser") { analyser() }
        col.addView(texte("Rien n'est modifié tant que tu n'appuies pas sur « Appliquer ».", 12f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
    }

    private fun carteChoix(col: LinearLayout, icone: String, titre: String, detail: String, actif: Boolean, clic: () -> Unit): LinearLayout {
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
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(texte(titre, 15.5f, Couleurs.TEXTE, gras = true))
        t.addView(texte(detail, 12f, Couleurs.GRIS))
        c.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(texte(if (actif) "✓" else "", 18f, Couleurs.ROSE, gras = true))
        col.addView(c, lp().apply { bottomMargin = dp(10) })
        return c
    }

    private fun blocProgression(col: LinearLayout) {
        val c = carte(col, vedette = true)
        c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(texte("Travail en cours…", 16f, Couleurs.TEXTE, gras = true).apply { gravity = Gravity.CENTER })
        val a = AnneauProgression(this).apply { pourcent = this@MainActivity.pourcent }
        c.addView(a, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14); bottomMargin = dp(10) })
        val t = texte(fichierEnCours, 12.5f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; maxLines = 2 }
        c.addView(t)
        anneauVue = a; texteEnCoursVue = t
    }

    private fun progression(fait: Int, total: Int, msg: String) {
        runOnUiThread {
            pourcent = if (total > 0) fait * 100f / total else 0f
            fichierEnCours = "[$fait/$total] $msg"
            anneauVue?.pourcent = pourcent
            texteEnCoursVue?.text = fichierEnCours
        }
    }

    private fun analyser() {
        if (travailEnCours) return
        if (!aLaPermission()) { demanderPermission(); return }
        val d = dossierChoisi
        if (d == null && selection.isEmpty()) { toast("Choisis au moins une catégorie ou un dossier."); return }
        travailEnCours = true; plan = null; messageFin = null; pourcent = 0f; fichierEnCours = "Préparation…"
        if (onglet == Onglet.RANGER) ecranRanger()
        val cats = HashSet(selection)
        val type = typeDossier
        Thread {
            val rangeur = Rangeur(donnees.artistes(), donnees.exclus())
            rangeur.progression = { fait, total, msg -> progression(fait, total, msg) }
            val actions = ArrayList<Action>()
            val resume = StringBuilder()
            val nettoyage = ArrayList<File>()
            try {
                if (d != null) {
                    when (type) {
                        Categorie.MUSIQUE -> rangeur.analyserMusique(d, actions, resume)
                        Categorie.PHOTOS -> rangeur.analyserPhotos(listOf(d), actions, resume)
                        else -> rangeur.analyserDocuments(d, actions, resume)
                    }
                    nettoyage.add(d)
                } else {
                    if (cats.contains(Categorie.MUSIQUE)) {
                        val m = File(stockage, Environment.DIRECTORY_MUSIC)
                        rangeur.analyserMusique(m, actions, resume); nettoyage.add(m)
                    }
                    if (cats.contains(Categorie.PHOTOS)) {
                        val r = listOf(File(stockage, Environment.DIRECTORY_DCIM), File(stockage, Environment.DIRECTORY_PICTURES)).filter { it.isDirectory }
                        rangeur.analyserPhotos(r, actions, resume); nettoyage.addAll(r)
                    }
                    if (cats.contains(Categorie.DOCS)) {
                        val dl = File(stockage, Environment.DIRECTORY_DOWNLOADS)
                        rangeur.analyserDocuments(dl, actions, resume, titre = "⇩ TÉLÉCHARGEMENTS"); nettoyage.add(dl)
                    }
                    if (cats.contains(Categorie.VRAC)) {
                        val cible = File(stockage, "Documents rangés")
                        rangeur.analyserDocuments(stockage, actions, resume, cible = cible, titre = "◫ FICHIERS EN VRAC")
                        nettoyage.add(cible)
                    }
                }
                val p = Plan(actions, resume.toString(), nettoyage)
                runOnUiThread { travailEnCours = false; plan = p; if (onglet == Onglet.RANGER && !sousEcran) ecranRanger() }
            } catch (e: Exception) {
                runOnUiThread { travailEnCours = false; toast("Erreur pendant l'analyse : ${e.message}"); if (onglet == Onglet.RANGER) ecranRanger() }
            }
        }.start()
    }

    private fun blocResultat(col: LinearLayout, p: Plan) {
        val dep = p.actions.filter { it.type == Action.Type.DEPLACER }
        val sup = p.actions.filter { it.type == Action.Type.SUPPRIMER }
        val ver = p.actions.filter { it.type == Action.Type.A_VERIFIER }
        val libere = sup.sumOf { it.source.length() }

        if (p.actions.isEmpty()) {
            val c = carte(col, vedette = true)
            c.addView(texte("Tout est déjà rangé 👌", 18f, Couleurs.TEXTE, gras = true))
            c.addView(texte(p.resume, 12.5f, Couleurs.GRIS).apply { setPadding(0, dp(8), 0, 0) })
            c.addView(pilule("Retour") { plan = null; ecranRanger() }, lp().apply { topMargin = dp(12) })
            return
        }

        val l1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        l1.addView(mini("À ranger", dep.size.toString(), Couleurs.ROSE), poids())
        l1.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        l1.addView(mini("À supprimer", sup.size.toString(), Couleurs.ROUGE), poids())
        val l2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        l2.addView(mini("Espace libéré", Donnees.taille(libere), Couleurs.VERT), poids())
        l2.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        l2.addView(mini("À vérifier", ver.size.toString(), Couleurs.LILAS), poids())
        col.addView(l1, lp().apply { bottomMargin = dp(10) })
        col.addView(l2, lp().apply { bottomMargin = dp(12) })

        val r = carte(col)
        r.addView(titre("Résumé"))
        r.addView(texte(p.resume.trim(), 12.5f, Couleurs.TEXTE))

        // détail dépliable par destination
        val parDossier = dep.groupBy { it.raison }.toSortedMap()
        if (parDossier.isNotEmpty()) {
            val c = carte(col)
            c.addView(titre("Ce qui sera rangé"))
            parDossier.forEach { (nom, liste) -> depliable(c, "$nom  ·  ${liste.size}", liste.map { it.source.name }) }
        }
        if (sup.isNotEmpty()) {
            val c = carte(col)
            c.addView(titre("Ce qui sera supprimé"))
            sup.groupBy { it.raison.substringBefore(" de ") }.forEach { (nom, liste) ->
                depliable(c, "$nom  ·  ${liste.size}", liste.map { "${it.source.name} — ${Donnees.taille(it.source.length())}" })
            }
        }
        if (ver.isNotEmpty()) {
            val c = carte(col)
            c.addView(titre("Mis de côté dans _A_VERIFIER"))
            c.addView(texte("Beaucoup de fichiers paraissent abîmés d'un coup : par prudence ils ne sont pas supprimés.", 12f, Couleurs.GRIS))
            depliable(c, "Fichiers  ·  ${ver.size}", ver.map { it.source.name })
        }

        boutonPlein(col, "Appliquer le rangement") {
            confirmer("Appliquer ?", "${dep.size + ver.size} fichiers rangés et ${sup.size} supprimés définitivement (${Donnees.taille(libere)} libérés).") { appliquer(p) }
        }
        col.addView(texte("Annuler", 14f, Couleurs.GRIS).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
            setOnClickListener { plan = null; ecranRanger() }
        })
    }

    private fun depliable(parent: LinearLayout, tete: String, lignes: List<String>) {
        val corps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(10), 0, 0, dp(6)) }
        val h = texte("▸  $tete", 14f, Couleurs.TEXTE).apply { setPadding(0, dp(8), 0, dp(8)) }
        h.setOnClickListener {
            val ouvert = corps.visibility == View.VISIBLE
            corps.visibility = if (ouvert) View.GONE else View.VISIBLE
            h.text = (if (ouvert) "▸  " else "▾  ") + tete
            if (!ouvert && corps.childCount == 0) {
                lignes.take(300).forEach { corps.addView(texte("• $it", 12f, Couleurs.GRIS)) }
                if (lignes.size > 300) corps.addView(texte("… et ${lignes.size - 300} autres", 12f, Couleurs.GRIS))
            }
        }
        parent.addView(h)
        parent.addView(corps)
    }

    private fun appliquer(p: Plan) {
        travailEnCours = true; pourcent = 0f; fichierEnCours = "Application…"
        ecranRanger()
        val supprimes = p.actions.filter { it.type == Action.Type.SUPPRIMER }
        val libere = supprimes.sumOf { it.source.length() }
        val ranges = p.actions.size - supprimes.size
        Thread {
            val rangeur = Rangeur(emptyMap())
            rangeur.progression = { fait, total, msg -> progression(fait, total, msg) }
            val (touches, erreurs) = rangeur.appliquer(p)
            touches.chunked(200).forEach { MediaScannerConnection.scanFile(this, it.toTypedArray(), null, null) }
            val details = p.actions.map {
                if (it.type == Action.Type.SUPPRIMER) "SUPPRIMÉ  ${it.source.path}  (${it.raison})"
                else "RANGÉ     ${it.source.path}  ->  ${it.destination?.path}"
            } + erreurs.map { "ERREUR    $it" }
            val aClasser = p.actions.count { it.destination?.parentFile?.name == "A classer" }
            donnees.ajouterPassage(Passage(System.currentTimeMillis(), ranges, supprimes.size, libere, aClasser, details))
            ecrireJournal(details)
            runOnUiThread {
                travailEnCours = false
                plan = null
                etat = null
                calculerEtat()
                messageFin = "$ranges fichiers rangés, ${supprimes.size} supprimés, ${Donnees.taille(libere)} libérés." +
                    (if (erreurs.isNotEmpty()) "\n⚠️ ${erreurs.size} fichiers n'ont pas pu être traités (voir Historique)." else "")
                if (onglet == Onglet.RANGER && !sousEcran) ecranRanger()
            }
        }.start()
    }

    private fun ecrireJournal(lignes: List<String>) {
        try {
            val f = File(File(stockage, Environment.DIRECTORY_DOWNLOADS), "NexusAI_Rangement_journal.txt")
            val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date())
            f.appendText("\n===== Rangement du $date =====\n" + lignes.joinToString("\n") + "\n")
        } catch (_: Exception) {}
    }

    // ================================================================== à classer

    private fun ecranAClasser() {
        sousEcran = true
        arreterLecture()
        val col = page()
        entete(col, "À classer", "Touche un artiste pour lui donner un genre", retour = true)
        val dossier = File(File(stockage, Environment.DIRECTORY_MUSIC), "A classer")
        val fichiers = dossier.listFiles()?.filter { it.isFile && Rangeur.EXT_AUDIO.contains(it.extension.lowercase(Locale.ROOT)) } ?: emptyList()
        if (fichiers.isEmpty()) {
            carte(col).addView(texte("Aucun son à classer 👌", 15f, Couleurs.TEXTE))
            return
        }
        val parArtiste = fichiers.groupBy { artisteDe(it) }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
        val c = carte(col)
        parArtiste.forEach { (artiste, liste) ->
            val l = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener { choisirGenre(artiste, liste) }
            }
            l.addView(texte("♫", 16f, Couleurs.ROSE).apply { gravity = Gravity.CENTER; background = cadre(Couleurs.BORD, 10) },
                LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(12) })
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t.addView(texte(artiste, 14.5f, Couleurs.TEXTE, gras = true))
            t.addView(texte("${liste.size} son${if (liste.size > 1) "s" else ""}", 12f, Couleurs.GRIS))
            l.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            l.addView(texte("Choisir ›", 13f, Couleurs.ROSE, gras = true))
            c.addView(l)
        }
    }

    private fun artisteDe(f: File): String {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(f.absolutePath)
            val a = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            if (!a.isNullOrBlank()) return a.split(Regex(",| feat\\.?| & |;")).first().trim()
        } catch (_: Exception) {
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
        val b = f.nameWithoutExtension
        return if (b.contains(" - ")) b.substringBefore(" - ").split(",").first().trim() else "Inconnu"
    }

    private fun choisirGenre(artiste: String, fichiers: List<File>) {
        val genres = Rangeur.GENRES.filter { it != "A classer" && it != "_A_VERIFIER" }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Genre de $artiste")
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
                        deplaces++
                        chemins.add(f.path); chemins.add(dest.path)
                        val lrc = File(f.parentFile, f.nameWithoutExtension + ".lrc")
                        if (lrc.exists()) lrc.renameTo(File(dest.parentFile, dest.nameWithoutExtension + ".lrc"))
                    }
                }
                if (chemins.isNotEmpty()) MediaScannerConnection.scanFile(this, chemins.toTypedArray(), null, null)
                donnees.ajouterPassage(Passage(System.currentTimeMillis(), deplaces, 0, 0, 0, chemins.chunked(2).map { "RANGÉ     ${it[0]}  ->  ${it.getOrElse(1) { "" }}" }))
                toast("$artiste → $g ($deplaces sons)")
                etat = null; calculerEtat()
                ecranAClasser()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    // ================================================================== doublons

    private fun ecranDoublons() {
        val col = page()
        entete(col, "Doublons", "Choisis la copie à garder, les autres partent.")
        if (travailEnCours) { blocProgression(col); return }
        val gs = groupes
        if (gs == null) {
            val c = carte(col, vedette = true)
            c.addView(texte("Cherche les fichiers en double dans Music, DCIM, Pictures, Download et Documents rangés.", 14f, Couleurs.TEXTE))
            c.addView(pilule("Chercher les doublons") { chercherDoublons() }, lp().apply { topMargin = dp(12) })
            return
        }
        if (gs.isEmpty()) {
            val c = carte(col, vedette = true)
            c.addView(texte("Aucun doublon trouvé 👌", 17f, Couleurs.TEXTE, gras = true))
            c.addView(pilule("Relancer la recherche") { groupes = null; chercherDoublons() }, lp().apply { topMargin = dp(12) })
            return
        }
        val aSupprimer = gs.flatMap { g -> g.fichiers.filter { gardes[it.absolutePath] != true } }
        val total = aSupprimer.sumOf { it.length() }
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r.addView(mini("Groupes", gs.size.toString(), Couleurs.ROSE), poids())
        r.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        r.addView(mini("À libérer", Donnees.taille(total), Couleurs.VERT), poids())
        col.addView(r, lp().apply { bottomMargin = dp(12) })

        gs.forEach { g -> carteGroupe(col, g) }

        boutonPlein(col, "Supprimer ${aSupprimer.size} copies (${Donnees.taille(total)})") {
            confirmer("Supprimer les copies ?", "${aSupprimer.size} fichiers supprimés définitivement, ${Donnees.taille(total)} libérés.") {
                supprimerCopies(aSupprimer)
            }
        }
        col.addView(texte("Relancer la recherche", 13.5f, Couleurs.GRIS).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
            setOnClickListener { groupes = null; chercherDoublons() }
        })
    }

    private fun carteGroupe(col: LinearLayout, g: GroupeDoublons) {
        val c = carte(col)
        c.addView(texte("${g.raison} · ${g.fichiers.size} copies", 12.5f, Couleurs.ROSE, gras = true).apply { setPadding(0, 0, 0, dp(4)) })
        g.fichiers.forEach { f ->
            val garde = gardes[f.absolutePath] == true
            val l = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(8), dp(6), dp(8))
                background = if (garde) cadre(0xFF231628.toInt(), 10, Couleurs.ROSE) else null
                setOnClickListener {
                    val actuel = gardes[f.absolutePath] == true
                    // on garde au moins une copie par groupe
                    if (actuel && g.fichiers.count { gardes[it.absolutePath] == true } <= 1) { toast("Il faut garder au moins une copie."); return@setOnClickListener }
                    gardes[f.absolutePath] = !actuel
                    // on redessine en gardant la position de défilement
                    val y = (contenu.getChildAt(0) as? ScrollView)?.scrollY ?: 0
                    ecranDoublons()
                    (contenu.getChildAt(0) as? ScrollView)?.let { sv -> sv.post { sv.scrollTo(0, y) } }
                }
            }
            l.addView(apercu(f), LinearLayout.LayoutParams(dp(46), dp(46)).apply { rightMargin = dp(10) })
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t.addView(texte(f.name, 13f, Couleurs.TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            t.addView(texte(f.parentFile?.path?.removePrefix(stockage.path) ?: "", 11f, Couleurs.GRIS).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START })
            t.addView(texte(Donnees.taille(f.length()), 11f, Couleurs.GRIS))
            l.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            l.addView(texte(if (garde) "Garder ✓" else "Supprimer", 12f, if (garde) Couleurs.VERT else Couleurs.ROUGE, gras = true).apply { setPadding(dp(6), 0, 0, 0) })
            c.addView(l, lp().apply { topMargin = dp(4) })
        }
    }

    /** Miniature pour photo/vidéo, bouton écouter pour un son, icône sinon. */
    private fun apercu(f: File): View {
        val x = f.extension.lowercase(Locale.ROOT)
        if (Rangeur.EXT_AUDIO.contains(x)) {
            return texte("▶", 18f, Couleurs.TEXTE).apply {
                gravity = Gravity.CENTER; background = degradeRond()
                setOnClickListener { ecouter(f, this) }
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
        return texte(iconeFichier(f), 16f, Couleurs.TEXTE).apply { gravity = Gravity.CENTER; background = cadre(Couleurs.BORD, 10) }
    }

    private fun ecouter(f: File, bouton: TextView) {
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
        } catch (e: Exception) { toast("Lecture impossible : fichier peut-être abîmé.") }
    }

    private fun arreterLecture() {
        try { lecteur?.stop() } catch (_: Exception) {}
        try { lecteur?.release() } catch (_: Exception) {}
        lecteur = null
    }

    private fun chercherDoublons() {
        if (travailEnCours) return
        if (!aLaPermission()) { demanderPermission(); return }
        travailEnCours = true; pourcent = 0f; fichierEnCours = "Préparation…"
        ecranDoublons()
        Thread {
            val r = Rangeur(donnees.artistes(), donnees.exclus())
            r.progression = { fait, total, msg -> progression(fait, total, msg) }
            val racines = listOf(
                Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES,
                Environment.DIRECTORY_DOWNLOADS, "Documents rangés"
            ).map { File(stockage, it) }
            val res = try { r.chercherDoublons(racines) } catch (e: Exception) { emptyList() }
            runOnUiThread {
                travailEnCours = false
                groupes = res
                gardes.clear()
                res.forEach { g -> g.fichiers.forEachIndexed { i, f -> gardes[f.absolutePath] = i == g.garder } }
                if (onglet == Onglet.DOUBLONS && !sousEcran) ecranDoublons()
            }
        }.start()
    }

    private fun supprimerCopies(liste: List<File>) {
        arreterLecture()
        var n = 0; var o = 0L
        val details = ArrayList<String>()
        liste.forEach { f ->
            val t = f.length()
            if (f.delete()) {
                n++; o += t; details.add("SUPPRIMÉ  ${f.path}  (doublon)")
                val lrc = File(f.parentFile, f.nameWithoutExtension + ".lrc")
                if (lrc.exists() && Rangeur.EXT_AUDIO.contains(f.extension.lowercase(Locale.ROOT))) lrc.delete()
            }
        }
        MediaScannerConnection.scanFile(this, liste.map { it.path }.toTypedArray(), null, null)
        donnees.ajouterPassage(Passage(System.currentTimeMillis(), 0, n, o, etat?.aClasser ?: 0, details))
        ecrireJournal(details)
        toast("$n copies supprimées, ${Donnees.taille(o)} libérés")
        groupes = null; gardes.clear(); etat = null; calculerEtat()
        ecranDoublons()
    }

    // ================================================================== historique

    private fun ecranHistorique() {
        val col = page()
        entete(col, "Historique", "Chaque rangement, ce qu'il a fait")
        val h = donnees.historique()
        if (h.isEmpty()) {
            carte(col).addView(texte("Aucun rangement pour l'instant. Lance-en un depuis l'onglet Ranger.", 14f, Couleurs.TEXTE))
            return
        }
        val fmt = SimpleDateFormat("EEEE d MMMM yyyy 'à' HH:mm", Locale.FRANCE)
        h.forEach { p ->
            val c = carte(col)
            c.setOnClickListener { detailPassage(p) }
            c.addView(texte(fmt.format(Date(p.date)).replaceFirstChar { it.uppercase() }, 14f, Couleurs.TEXTE, gras = true))
            val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
            l.addView(stat("${p.ranges}", "rangés", Couleurs.ROSE), poids())
            l.addView(stat("${p.supprimes}", "supprimés", Couleurs.ROUGE), poids())
            l.addView(stat(Donnees.taille(p.octetsLiberes), "libérés", Couleurs.VERT), poids())
            c.addView(l)
            c.addView(texte("Voir le détail ›", 12.5f, Couleurs.GRIS).apply { setPadding(0, dp(8), 0, 0) })
        }
    }

    private fun stat(v: String, nom: String, couleur: Int): LinearLayout {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        l.addView(texte(v, 17f, couleur, gras = true))
        l.addView(texte(nom, 11.5f, Couleurs.GRIS))
        return l
    }

    private fun detailPassage(p: Passage) {
        val t = TextView(this).apply {
            text = if (p.details.isEmpty()) "Pas de détail." else p.details.take(400).joinToString("\n") +
                (if (p.details.size > 400) "\n… et ${p.details.size - 400} autres lignes (voir Download/NexusAI_Rangement_journal.txt)" else "")
            setTextColor(Couleurs.TEXTE); textSize = 11.5f; setPadding(dp(18), dp(12), dp(18), dp(12)); setTextIsSelectable(true)
        }
        val s = ScrollView(this).apply { addView(t) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Détail du rangement")
            .setView(s)
            .setPositiveButton("Fermer", null)
            .show()
    }

    // ================================================================== réglages

    private fun ecranReglages() {
        val col = page()
        entete(col, "Réglages", null)

        val a = carte(col)
        a.addView(titre("Accès aux fichiers"))
        if (aLaPermission()) a.addView(texte("✓ Autorisé", 14f, Couleurs.VERT, gras = true))
        else {
            a.addView(texte("⚠ Non autorisé : l'appli ne peut rien ranger.", 14f, Couleurs.ROUGE))
            a.addView(boutonContour("Autoriser") { demanderPermission() })
        }

        val g = carte(col)
        g.addView(titre("Artistes & genres"))
        g.addView(texte("${donnees.artistes().size} artistes connus. Une ligne par artiste : « Kim = Zouk ».", 12.5f, Couleurs.GRIS))
        g.addView(boutonContour("Modifier la liste") { editerArtistes() })
        g.addView(boutonContour("Classer les sons « À classer »") { ecranAClasser() })

        val x = carte(col)
        x.addView(titre("Dossiers à ne jamais toucher"))
        val exclus = donnees.exclus()
        if (exclus.isEmpty()) x.addView(texte("Aucun pour l'instant.", 13f, Couleurs.GRIS))
        exclus.forEach { chemin ->
            val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            l.addView(texte("🔒 ${chemin.removePrefix(stockage.path)}", 13.5f, Couleurs.TEXTE), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            l.addView(texte("✕", 16f, Couleurs.GRIS).apply { setPadding(dp(12), 0, dp(4), 0); setOnClickListener { donnees.retirerExclu(chemin); ecranReglages() } })
            x.addView(l)
        }
        x.addView(boutonContour("Ajouter un dossier") { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), CODE_EXCLU) })

        val h = carte(col)
        h.addView(titre("Historique"))
        h.addView(boutonContour("Vider l'historique") {
            confirmer("Vider l'historique ?", "Les chiffres de l'accueil repartiront de zéro. Tes fichiers ne sont pas touchés.") {
                donnees.viderHistorique(); toast("Historique vidé"); ecranReglages()
            }
        })

        // carte Pro (future version payante)
        val pro = carte(col, vedette = true)
        pro.addView(texte("◆  Pro Plan", 16f, Couleurs.TEXTE, gras = true))
        pro.addView(texte("Rangement automatique, sauvegarde et plus d'outils.", 12.5f, Couleurs.GRIS).apply { setPadding(0, dp(4), 0, dp(10)) })
        pro.addView(pilule("Bientôt disponible") { toast("La version Pro arrive bientôt.") })

        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        col.addView(texte("NexusAI Rangement v$version — by NexusAI Agency", 11.5f, Couleurs.GRIS).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
    }

    private fun editerArtistes() {
        val zone = EditText(this).apply {
            setText(donnees.texteArtistes()); setTextColor(Couleurs.TEXTE); textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 12; gravity = Gravity.TOP
            setBackgroundColor(Couleurs.CARTE); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Artistes & genres")
            .setView(zone)
            .setPositiveButton("Enregistrer") { _, _ -> donnees.enregistrerArtistes(zone.text.toString()); toast("Liste enregistrée"); ecranReglages() }
            .setNegativeButton("Annuler", null)
            .show()
    }

    // ================================================================== choix de dossier

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val chemin = cheminDepuisUri(uri)
        if (chemin == null || !chemin.isDirectory) { toast("Ce dossier n'est pas accessible."); return }
        when (requestCode) {
            CODE_DOSSIER -> { dossierChoisi = chemin; selection.clear(); ouvrir(Onglet.RANGER) }
            CODE_EXCLU -> { donnees.ajouterExclu(chemin.absolutePath); ouvrir(Onglet.REGLAGES) }
        }
    }

    /** « primary:Music/Zouk » -> /storage/emulated/0/Music/Zouk */
    private fun cheminDepuisUri(uri: Uri): File? = try {
        val id = DocumentsContract.getTreeDocumentId(uri)
        val volume = id.substringBefore(":")
        val reste = id.substringAfter(":", "")
        val base = if (volume.equals("primary", true)) stockage else File("/storage/$volume")
        if (reste.isEmpty()) base else File(base, reste)
    } catch (e: Exception) { null }

    // ================================================================== briques d'interface

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun poids() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun cadre(fond: Int, rayon: Int, bord: Int? = null) = GradientDrawable().apply {
        setColor(fond); cornerRadius = dp(rayon).toFloat()
        if (bord != null) setStroke(dp(1), bord)
    }

    private fun rond(c: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }

    private fun degradeRond() = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Couleurs.ROSE, Couleurs.MAGENTA)).apply {
        cornerRadius = dp(12).toFloat()
    }

    private fun carte(col: LinearLayout, vedette: Boolean = false): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = if (vedette) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF2A1430.toInt(), Couleurs.CARTE)).apply {
                cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x55B517C7)
            } else cadre(Couleurs.CARTE, 18, Couleurs.BORD)
        }
        col.addView(c, lp().apply { bottomMargin = dp(12) })
        return c
    }

    private fun titre(t: String) = texte(t, 16f, Couleurs.TEXTE, gras = true).apply { setPadding(0, 0, 0, dp(6)) }

    private fun texte(t: String, taille: Float, couleur: Int, gras: Boolean = false) = TextView(this).apply {
        text = t; textSize = taille; setTextColor(couleur)
        if (gras) typeface = Typeface.DEFAULT_BOLD
    }

    private fun mini(nom: String, valeur: String, couleur: Int): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = cadre(Couleurs.CARTE, 14, Couleurs.BORD)
        }
        c.addView(texte(nom, 12f, Couleurs.GRIS))
        c.addView(texte(valeur, 22f, couleur, gras = true))
        return c
    }

    private fun barreRemplie(pc: Int): View {
        val fond = FrameLayout(this).apply { background = cadre(Couleurs.BORD, 4) }
        val plein = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Couleurs.MAGENTA, Couleurs.ROSE)).apply { cornerRadius = dp(4).toFloat() }
        }
        fond.addView(plein, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        fond.post {
            val cible = fond.width * pc.coerceIn(0, 100) / 100
            ValueAnimator.ofInt(0, cible).apply {
                duration = 900
                addUpdateListener { plein.layoutParams = plein.layoutParams.apply { width = it.animatedValue as Int }; plein.requestLayout() }
                start()
            }
        }
        return fond
    }

    private fun pilule(t: String, action: () -> Unit) = TextView(this).apply {
        text = t; textSize = 14f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(20), dp(10), dp(20), dp(10)); gravity = Gravity.CENTER
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Couleurs.MAGENTA, Couleurs.ROSE)).apply { cornerRadius = dp(22).toFloat() }
        setOnClickListener { action() }
    }

    private fun boutonPlein(col: LinearLayout, t: String, action: () -> Unit) {
        val b = pilule(t, action).apply { textSize = 16f; setPadding(dp(20), dp(15), dp(20), dp(15)) }
        col.addView(b, lp().apply { topMargin = dp(8) })
    }

    private fun boutonContour(t: String, action: () -> Unit) = TextView(this).apply {
        text = t; textSize = 14f; setTextColor(Couleurs.TEXTE); gravity = Gravity.CENTER
        setPadding(dp(16), dp(11), dp(16), dp(11))
        background = cadre(Color.TRANSPARENT, 12, Couleurs.ROSE)
        setOnClickListener { action() }
        layoutParams = lp().apply { topMargin = dp(10) }
    }

    private fun confirmer(titre: String, message: String, ok: () -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(titre).setMessage(message)
            .setPositiveButton("Confirmer") { _, _ -> ok() }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
