package fr.nexusai.rangement

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Levée quand l'utilisateur appuie sur « Annuler » : le travail s'arrête sans rien modifier. */
class Annule : RuntimeException("annulé")

/**
 * Un seul travail long à la fois (analyse, doublons, nettoyage, compression…),
 * avec Pause / Reprendre / Annuler et une notification qui le garde en vie en arrière-plan.
 */
object Travail {
    @Volatile var actif = false; private set
    @Volatile var titre = ""; private set
    @Volatile var message = ""; private set
    @Volatile var fait = 0; private set
    @Volatile var total = 0; private set
    @Volatile var trouve = ""
    @Volatile var enPause = false; private set
    @Volatile private var annule = false
    @Volatile var debut = 0L; private set
    private var tempsPause = 0L
    private var debutPause = 0L
    private val main = Handler(Looper.getMainLooper())
    private var ctxApp: Context? = null
    private var dernierNotif = 0L

    val pourcent: Float get() = if (total > 0) (fait * 100f / total).coerceIn(0f, 100f) else 0f

    /** Temps restant estimé en secondes (null si inconnu). */
    val restant: Long?
        get() {
            if (fait <= 0 || total <= 0) return null
            val ecoule = System.currentTimeMillis() - debut - tempsPause
            return (ecoule / fait.toDouble() * (total - fait) / 1000).toLong().coerceAtLeast(0)
        }

    /**
     * Lance [bloc] dans un fil à part. [fin] est appelé sur le fil principal avec le résultat,
     * ou null si annulé ; [erreur] en cas de problème.
     */
    fun <T> lancer(ctx: Context, titre: String, bloc: () -> T, fin: (T?) -> Unit, erreur: (Exception) -> Unit = {}) {
        if (actif) return
        ctxApp = ctx.applicationContext
        actif = true; annule = false; enPause = false
        this.titre = titre; message = t("Préparation…", "Preparing…"); fait = 0; total = 0; trouve = ""
        debut = System.currentTimeMillis(); tempsPause = 0
        try {
            val i = Intent(ctx, ServiceTravail::class.java)
            ctx.startForegroundService(i)
        } catch (_: Exception) {}
        Thread {
            var res: T? = null
            var err: Exception? = null
            try { res = bloc() } catch (a: Annule) { res = null } catch (e: Exception) { err = e }
            actif = false; enPause = false
            ctxApp?.let { c ->
                try { c.stopService(Intent(c, ServiceTravail::class.java)) } catch (_: Exception) {}
                if (err == null && res != null && !MainActivity.auPremierPlan) Notifs.simple(c, 77, titre, t("Terminé, touche pour voir le résultat.", "Done, tap to see the result."))
            }
            val e2 = err
            val r2 = res
            main.post {
                if (e2 != null) erreur(e2) else fin(r2)
            }
        }.start()
    }

    /** À appeler souvent pendant le travail : met à jour, attend en pause, sort si annulé. */
    fun point(fait: Int, total: Int, message: String) {
        if (annule) throw Annule()
        this.fait = fait; this.total = total; this.message = message
        while (enPause && !annule) Thread.sleep(150)
        if (annule) throw Annule()
        val now = System.currentTimeMillis()
        if (now - dernierNotif > 1000) { dernierNotif = now; ServiceTravail.majNotif() }
    }

    fun pause() { if (actif && !enPause) { enPause = true; debutPause = System.currentTimeMillis() } }
    fun reprendre() { if (enPause) { tempsPause += System.currentTimeMillis() - debutPause; enPause = false } }
    fun annuler() { annule = true; enPause = false }
    val estAnnule get() = annule
}

/** Service de premier plan : garde l'analyse en vie quand tu quittes l'appli, avec sa notification. */
class ServiceTravail : Service() {
    companion object {
        private const val ID = 4242
        private var instance: ServiceTravail? = null
        fun majNotif() { instance?.let { s -> s.getSystemService(android.app.NotificationManager::class.java).notify(ID, s.notif()) } }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        val n = notif()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
        return START_NOT_STICKY
    }

    override fun onDestroy() { instance = null; super.onDestroy() }

    fun notif(): Notification {
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val pc = Travail.pourcent.toInt()
        return Notification.Builder(this, App.CANAL_TRAVAIL)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle(Travail.titre.ifEmpty { "NexusAI Rangement" })
            .setContentText((if (Travail.enPause) t("En pause · ", "Paused · ") else "") + "$pc % · " + Travail.message.take(60))
            .setProgress(100, pc, Travail.total == 0)
            .setOngoing(true)
            .setContentIntent(ouvrir)
            .build()
    }
}
