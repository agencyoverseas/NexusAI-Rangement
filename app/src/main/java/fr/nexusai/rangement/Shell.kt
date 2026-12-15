package fr.nexusai.rangement

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * Pont vers Shizuku : exécute des commandes avec les droits « ADB » (sans root).
 * Sans Shizuku, [actif] vaut false et l'appli passe en mode limité.
 */
object Shell {
    const val PAQUET_SHIZUKU = "moe.shizuku.privileged.api"
    const val CODE_AUTORISATION = 7001

    class Res(val code: Int, val sortie: String, val erreur: String) {
        val ok get() = code == 0
    }

    @Volatile private var binderRecu = false
    /** Appelé quand l'utilisateur répond à la demande d'autorisation Shizuku. */
    var surChangement: (() -> Unit)? = null

    fun init() {
        try {
            Shizuku.addBinderReceivedListenerSticky { binderRecu = true; surChangement?.invoke() }
            Shizuku.addBinderDeadListener { binderRecu = false; surChangement?.invoke() }
            Shizuku.addRequestPermissionResultListener { _, _ -> surChangement?.invoke() }
        } catch (_: Throwable) {}
    }

    fun installe(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PAQUET_SHIZUKU, 0); true
    } catch (e: Exception) { false }

    /** Shizuku est lancé (point vert dans l'appli Shizuku). */
    fun demarre(): Boolean = try { binderRecu && Shizuku.pingBinder() } catch (e: Throwable) { false }

    fun autorise(): Boolean = try {
        demarre() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    /** Tout est prêt : les fonctions « contrôle total » sont disponibles. */
    fun actif(): Boolean = autorise()

    fun demanderAutorisation() {
        try { if (demarre()) Shizuku.requestPermission(CODE_AUTORISATION) } catch (_: Throwable) {}
    }

    /** Met un texte entre guillemets pour le shell. */
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Exécute une commande shell avec les droits ADB. */
    fun exec(cmd: String, delaiSec: Long = 120): Res {
        if (!actif()) return Res(-1, "", "Shizuku inactif")
        return try {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
            )
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            var sortie = ""
            var erreur = ""
            val t1 = Thread { sortie = try { p.inputStream.bufferedReader().readText() } catch (e: Exception) { "" } }
            val t2 = Thread { erreur = try { p.errorStream.bufferedReader().readText() } catch (e: Exception) { "" } }
            t1.start(); t2.start()
            val fini = p.waitFor(delaiSec, TimeUnit.SECONDS)
            if (!fini) { try { p.destroy() } catch (_: Exception) {}; return Res(-2, sortie, "Délai dépassé") }
            t1.join(2000); t2.join(2000)
            Res(p.exitValue(), sortie, erreur)
        } catch (e: Throwable) {
            Res(-3, "", e.message ?: e.toString())
        }
    }

    /** Donne à l'appli toute seule les autorisations utiles (accès aux statistiques, notifications, installation). */
    fun autoAutoriser(ctx: Context) {
        if (!actif()) return
        val p = ctx.packageName
        exec(
            "appops set $p GET_USAGE_STATS allow; " +
                "appops set $p REQUEST_INSTALL_PACKAGES allow; " +
                "appops set $p MANAGE_EXTERNAL_STORAGE allow; " +
                "pm grant $p android.permission.POST_NOTIFICATIONS 2>/dev/null; " +
                "dumpsys deviceidle whitelist +$p >/dev/null 2>&1",
            30
        )
    }
}
