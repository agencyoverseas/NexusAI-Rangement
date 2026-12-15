package fr.nexusai.rangement

import android.app.Notification
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.StatFs
import android.os.Environment
import android.widget.RemoteViews
import android.widget.Toast
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Notifications simples. */
object Notifs {
    fun simple(ctx: Context, id: Int, titre: String, texte: String, extra: String? = null) {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (extra != null) i.putExtra("ouvrir", extra)
        val pi = PendingIntent.getActivity(ctx, id, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, App.CANAL_INFO)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(titre).setContentText(texte)
            .setStyle(Notification.BigTextStyle().bigText(texte))
            .setContentIntent(pi).setAutoCancel(true).build()
        try { ctx.getSystemService(android.app.NotificationManager::class.java).notify(id, n) } catch (_: Exception) {}
    }
}

/** Tâches planifiées (WorkManager) : mises à jour, boost auto, entretien. */
object Travaux {
    fun planifierTout(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniquePeriodicWork("maj", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TravailMaj>(1, TimeUnit.DAYS).build())
        wm.enqueueUniquePeriodicWork("boost", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TravailBoost>(15, TimeUnit.MINUTES).build())
        wm.enqueueUniquePeriodicWork("entretien", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TravailEntretien>(12, TimeUnit.HOURS).build())
    }
}

class TravailMaj(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        Prefs.init(applicationContext)
        if (!Prefs.notifMaj) return Result.success()
        val v = MiseAJour.verifier(applicationContext) ?: return Result.success()
        Notifs.simple(applicationContext, 501,
            t("Nouvelle version ${v.nom} disponible", "New version ${v.nom} available"),
            (if (v.obligatoire) t("Mise à jour obligatoire. ", "Required update. ") else "") + v.notes.take(200).ifEmpty { t("Touche pour mettre à jour.", "Tap to update.") },
            "maj")
        return Result.success()
    }
}

class TravailBoost(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        Prefs.init(applicationContext)
        val seuil = Prefs.seuilBoost
        if (seuil <= 0) return Result.success()
        if (Applis.pourcentRam(applicationContext) >= seuil) Applis.boost(applicationContext, intelligent = true)
        WidgetNexus.majTous(applicationContext)
        return Result.success()
    }
}

class TravailEntretien(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val c = applicationContext
        Prefs.init(c)
        val sp = c.getSharedPreferences("nexusai", Context.MODE_PRIVATE)
        val cal = Calendar.getInstance()
        val jour = cal.get(Calendar.DAY_OF_YEAR) + cal.get(Calendar.YEAR) * 1000
        // une fois par jour seulement
        if (sp.getInt("entretienJour", 0) == jour) return Result.success()
        sp.edit().putInt("entretienJour", jour).apply()

        // 1. vidage auto de « À supprimer »
        try { Corbeille.purger(Prefs.delaiCorbeille) } catch (_: Exception) {}

        // 2. caches auto
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val faireCaches = when (Prefs.cachesAuto) { "jour" -> true; "lun" -> dow == Calendar.MONDAY; "dim" -> dow == Calendar.SUNDAY; else -> false }
        if (faireCaches && Shell.actif()) {
            val st = StatFs(Environment.getExternalStorageDirectory().path)
            val avant = st.availableBytes
            Applis.viderTousLesCaches()
            val gain = StatFs(Environment.getExternalStorageDirectory().path).availableBytes - avant
            if (gain > 0) Prefs.ajouterLibere(gain)
        }

        // 3. rappel hebdo (le lundi)
        if (Prefs.rappelHebdo && dow == Calendar.MONDAY) {
            val o = maxOf(Prefs.dernierNettoyable, Nettoyage.estimationRapide(c))
            if (o > 50L * 1048576) Notifs.simple(c, 502, t("${Donnees.taille(o)} à libérer", "${Donnees.taille(o)} to free"),
                t("Touche pour analyser et nettoyer ton téléphone.", "Tap to scan and clean your phone."), "nettoyer")
        }

        // 4. rapport mensuel (le 1er du mois)
        if (cal.get(Calendar.DAY_OF_MONTH) == 1) {
            val mois = cal.get(Calendar.MONTH) + cal.get(Calendar.YEAR) * 100
            if (Prefs.dernierRapport != mois.toLong()) {
                Notifs.simple(c, 503, t("Ton rapport du mois", "Your monthly report"),
                    t("${Donnees.taille(Prefs.libereMois)} libérés, ${Prefs.bloqueesMois} applis bloquées, ${Prefs.boostsMois} boosts.",
                        "${Donnees.taille(Prefs.libereMois)} freed, ${Prefs.bloqueesMois} apps blocked, ${Prefs.boostsMois} boosts."), "plus")
                c.getSharedPreferences("nexusai", Context.MODE_PRIVATE).edit()
                    .putLong("rapportPrecedentLibere", Prefs.libereMois).putInt("rapportPrecedentBloquees", Prefs.bloqueesMois)
                    .putInt("rapportPrecedentBoosts", Prefs.boostsMois).apply()
                Prefs.remettreMois()
                Prefs.dernierRapport = mois.toLong()
            }
        }
        WidgetNexus.majTous(c)
        return Result.success()
    }
}

/** Widget écran d'accueil : RAM, stockage, Boost, Nettoyer. */
class WidgetNexus : android.appwidget.AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { maj(ctx, mgr, ids) }

    companion object {
        fun majTous(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, WidgetNexus::class.java))
            if (ids.isNotEmpty()) maj(ctx, mgr, ids)
        }

        fun maj(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            val (u, tt) = Applis.ram(ctx)
            val st = StatFs(Environment.getExternalStorageDirectory().path)
            val v = RemoteViews(ctx.packageName, R.layout.widget_nexus)
            v.setTextViewText(R.id.w_ram, "${if (tt > 0) u * 100 / tt else 0} %")
            v.setTextViewText(R.id.w_stock, "${(st.totalBytes - st.availableBytes) * 100 / st.totalBytes.coerceAtLeast(1)} %")
            v.setTextViewText(R.id.w_info, t("${Donnees.taille(st.availableBytes)} libres · ${Donnees.taille(tt - u)} de RAM libre",
                "${Donnees.taille(st.availableBytes)} free · ${Donnees.taille(tt - u)} RAM free"))
            val boost = Intent(ctx, RecepteurActions::class.java).setAction(RecepteurActions.BOOST)
            v.setOnClickPendingIntent(R.id.w_boost, PendingIntent.getBroadcast(ctx, 1, boost, PendingIntent.FLAG_IMMUTABLE))
            val net = Intent(ctx, MainActivity::class.java).putExtra("ouvrir", "nettoyer").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            v.setOnClickPendingIntent(R.id.w_nettoyer, PendingIntent.getActivity(ctx, 2, net, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            val app = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            v.setOnClickPendingIntent(R.id.w_racine, PendingIntent.getActivity(ctx, 3, app, PendingIntent.FLAG_IMMUTABLE))
            mgr.updateAppWidget(ids, v)
        }
    }
}

/** Actions reçues : bouton Boost du widget, résultat d'une réinstallation. */
class RecepteurActions : BroadcastReceiver() {
    companion object {
        const val BOOST = "fr.nexusai.rangement.BOOST"
        const val INSTALLATION = "fr.nexusai.rangement.INSTALLATION"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        Prefs.init(ctx)
        when (intent.action) {
            BOOST -> {
                val pr = goAsync()
                Thread {
                    try {
                        val (n, o) = Applis.boost(ctx, intelligent = false)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            Toast.makeText(ctx, t("Boost : $n applis arrêtées, ${Donnees.taille(o)} libérés", "Boost: $n apps stopped, ${Donnees.taille(o)} freed"), Toast.LENGTH_LONG).show()
                        }
                        WidgetNexus.majTous(ctx)
                    } finally { pr.finish() }
                }.start()
            }
            INSTALLATION -> {
                val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    @Suppress("DEPRECATION")
                    val confirmer = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    confirmer?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (confirmer != null) ctx.startActivity(confirmer)
                } else if (st == PackageInstaller.STATUS_SUCCESS) {
                    Toast.makeText(ctx, t("Appli installée ✓", "App installed ✓"), Toast.LENGTH_LONG).show()
                } else if (st != -999) {
                    Toast.makeText(ctx, t("Installation refusée (code $st) : ", "Install refused (code $st): ") + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

/** Après un redémarrage : Shizuku est arrêté, on rappelle de le relancer. */
class RecepteurDemarrage : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Prefs.init(ctx)
        if (Shell.installe(ctx)) Notifs.simple(ctx, 504, t("Relance Shizuku", "Restart Shizuku"),
            t("Le téléphone a redémarré : ouvre Shizuku et appuie sur Démarrer pour garder le contrôle total.",
                "The phone restarted: open Shizuku and tap Start to keep full control."), "shizuku")
        Travaux.planifierTout(ctx)
    }
}
