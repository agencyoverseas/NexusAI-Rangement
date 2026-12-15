package fr.nexusai.rangement

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

/** Démarrage de l'appli : canaux de notification, tâches planifiées, Shizuku. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CANAL_TRAVAIL, "Analyses en cours", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CANAL_INFO, "Mises à jour et rappels", NotificationManager.IMPORTANCE_DEFAULT))
        Shell.init()
        Travaux.planifierTout(this)
    }

    companion object {
        const val CANAL_TRAVAIL = "travail"
        const val CANAL_INFO = "info"
    }
}

/** Réglages de l'appli (un seul endroit). */
object Prefs {
    private lateinit var p: SharedPreferences
    fun init(ctx: Context) { if (!::p.isInitialized) p = ctx.applicationContext.getSharedPreferences("nexusai", Context.MODE_PRIVATE) }

    private fun s(k: String, d: String) = p.getString(k, d) ?: d
    private fun i(k: String, d: Int) = p.getInt(k, d)
    private fun b(k: String, d: Boolean) = p.getBoolean(k, d)
    private fun l(k: String, d: Long) = p.getLong(k, d)

    /** "auto", "fr" ou "en" */
    var langue: String get() = s("langue", "auto"); set(v) = p.edit().putString("langue", v).apply()
    /** Délai en jours avant vidage auto de « À supprimer » (0 = jamais). */
    var delaiCorbeille: Int get() = i("delaiCorbeille", 30); set(v) = p.edit().putInt("delaiCorbeille", v).apply()
    /** Vidage auto des caches : "off", "jour", "lun", "dim". */
    var cachesAuto: String get() = s("cachesAuto", "lun"); set(v) = p.edit().putString("cachesAuto", v).apply()
    var rappelHebdo: Boolean get() = b("rappelHebdo", true); set(v) = p.edit().putBoolean("rappelHebdo", v).apply()
    var notifMaj: Boolean get() = b("notifMaj", true); set(v) = p.edit().putBoolean("notifMaj", v).apply()
    /** Seuil de RAM (%) au-delà duquel le boost auto se lance (0 = off). */
    var seuilBoost: Int get() = i("seuilBoost", 0); set(v) = p.edit().putInt("seuilBoost", v).apply()
    var modeExpert: Boolean get() = b("modeExpert", false); set(v) = p.edit().putBoolean("modeExpert", v).apply()
    var modeJeu: Boolean get() = b("modeJeu", false); set(v) = p.edit().putBoolean("modeJeu", v).apply()
    var animationsReduites: Boolean get() = b("anim", false); set(v) = p.edit().putBoolean("anim", v).apply()
    /** Paquets jamais arrêtés par le boost. */
    var listeBlanche: Set<String>
        get() = p.getStringSet("listeBlanche", setOf("com.whatsapp", "com.google.android.inputmethod.latin")) ?: emptySet()
        set(v) = p.edit().putStringSet("listeBlanche", v).apply()
    var pinCoffre: String get() = s("pinCoffre", ""); set(v) = p.edit().putString("pinCoffre", v).apply()
    var derniereVerifMaj: Long get() = l("verifMaj", 0); set(v) = p.edit().putLong("verifMaj", v).apply()
    var dernierNettoyable: Long get() = l("nettoyable", 0); set(v) = p.edit().putLong("nettoyable", v).apply()
    var dernierRapport: Long get() = l("rapport", 0); set(v) = p.edit().putLong("rapport", v).apply()

    // Statistiques pour le rapport mensuel
    fun ajouterLibere(octets: Long) { p.edit().putLong("libereMois", l("libereMois", 0) + octets).putLong("libereTotal", l("libereTotal", 0) + octets).apply() }
    fun ajouterBloquees(n: Int) { p.edit().putInt("bloqueesMois", i("bloqueesMois", 0) + n).apply() }
    fun ajouterBoost() { p.edit().putInt("boostsMois", i("boostsMois", 0) + 1).apply() }
    val libereMois get() = l("libereMois", 0)
    val libereTotal get() = l("libereTotal", 0)
    val bloqueesMois get() = i("bloqueesMois", 0)
    val boostsMois get() = i("boostsMois", 0)
    fun remettreMois() { p.edit().putLong("libereMois", 0).putInt("bloqueesMois", 0).putInt("boostsMois", 0).apply() }
}

/** Français / anglais : t("Bonjour", "Hello"). Suit la langue du téléphone sauf choix dans Réglages. */
object L {
    val en: Boolean
        get() = when (Prefs.langue) {
            "fr" -> false
            "en" -> true
            else -> Locale.getDefault().language != "fr"
        }
}

fun t(fr: String, en: String) = if (L.en) en else fr

/** Étiquette « · PRO » affichée seulement dans l'appli standard. */
fun pro(s: String) = if (BuildConfig.PRO) s else "$s · PRO"
