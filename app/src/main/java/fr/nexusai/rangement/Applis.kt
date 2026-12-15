package fr.nexusai.rangement

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipFile

/** Une appli installée, avec tout ce qu'on sait d'elle. */
class InfoAppli(
    val pkg: String, val nom: String, val systeme: Boolean, var active: Boolean,
    val version: String, val installeur: String?, val sourceDir: String, val splits: List<String>,
    val uid: Int, val installeLe: Long, val debuggable: Boolean
) {
    var tailleAppli = 0L; var tailleDonnees = 0L; var tailleCache = 0L
    var derniereUtil = 0L; var tempsSemaine = 0L
    var ram = 0L
    var batterie: Double? = null
    var demarrage = false
    var bloquee = false
    var permissions: List<Pair<String, Boolean>> = emptyList()
    var traqueurs: List<String>? = null
    var score = 0
    var raisons: List<String> = emptyList()
    val tailleTotale get() = tailleAppli + tailleDonnees + tailleCache
    val horsStore get() = !systeme && (installeur == null || installeur !in Applis.STORES)
    val suspecte get() = score >= 50 && horsStore
    val inutile: Boolean
        get() {
            val jours = 30L * 86_400_000L
            val now = System.currentTimeMillis()
            return active && derniereUtil in 1 until (now - jours) || (derniereUtil == 0L && installeLe < now - jours && !systeme)
        }
}

object Applis {
    val STORES = setOf(
        "com.android.vending", "com.google.android.feedback", "com.sec.android.app.samsungapps",
        "com.huawei.appmarket", "com.xiaomi.market", "com.xiaomi.mipicks", "com.amazon.venezia",
        "com.oppo.market", "com.heytap.market", "com.vivo.appstore", "com.android.packageinstaller.store"
    )

    /** Applis populaires : installées hors Play Store, c'est souvent une version modifiée. */
    private val CONNUES = setOf(
        "com.spotify.music", "com.netflix.mediaclient", "com.google.android.youtube", "com.instagram.android",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.snapchat.android", "com.whatsapp",
        "com.facebook.katana", "com.deezer.android.app", "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus",
        "com.canva.editor", "com.picsart.studio", "com.lemon.lvoverseas", "com.duolingo", "tv.twitch.android.app",
        "com.soundcloud.android", "com.shazam.android", "com.truecaller", "com.tinder", "com.adobe.lrmobile"
    )

    /** Outils de patch / crack connus. */
    private val PATCHEURS = setOf(
        "com.chelpus.lackypatch", "com.dimonvideo.luckypatcher", "com.forpda.lp", "com.android.vending.billing.InAppBillingService.LUCK",
        "com.android.vending.billing.InAppBillingService.CLON", "com.android.vending.billing.InAppBillingService.CRAC",
        "ru.aaaaaaac.installer", "com.happymod.apk", "com.aptoide.pt", "com.blackmart.alpha", "com.ac.market"
    )

    /** Traqueurs publicitaires et analytiques courants (signatures de code, base publique type Exodus). */
    val TRAQUEURS = linkedMapOf(
        "Lcom/google/firebase/analytics" to "Google Firebase Analytics", "Lcom/google/android/gms/ads" to "Google AdMob",
        "Lcom/facebook/ads" to "Facebook Audience", "Lcom/facebook/appevents" to "Facebook Analytics",
        "Lcom/appsflyer" to "AppsFlyer", "Lcom/adjust/sdk" to "Adjust", "Lio/branch" to "Branch",
        "Lcom/mixpanel" to "Mixpanel", "Lcom/amplitude" to "Amplitude", "Lcom/flurry" to "Flurry",
        "Lcom/unity3d/ads" to "Unity Ads", "Lcom/applovin" to "AppLovin", "Lcom/ironsource" to "ironSource",
        "Lcom/mopub" to "MoPub", "Lcom/vungle" to "Vungle", "Lcom/chartboost" to "Chartboost",
        "Lcom/inmobi" to "InMobi", "Lcom/bytedance/sdk" to "Pangle (TikTok)", "Lcom/onesignal" to "OneSignal",
        "Lcom/crashlytics" to "Crashlytics", "Lcom/segment/analytics" to "Segment", "Lcom/kochava" to "Kochava",
        "Lcom/startapp" to "StartApp", "Lcom/tapjoy" to "Tapjoy", "Lcom/yandex/metrica" to "Yandex Metrica",
        "Lcom/huawei/hms/analytics" to "Huawei Analytics", "Lcom/criteo" to "Criteo", "Lcom/taboola" to "Taboola"
    )

    /** Groupes de permissions sensibles affichés dans la fiche. */
    val PERMS = linkedMapOf(
        "Micro" to listOf("android.permission.RECORD_AUDIO"),
        "Caméra" to listOf("android.permission.CAMERA"),
        "Position" to listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION"),
        "Contacts" to listOf("android.permission.READ_CONTACTS"),
        "SMS" to listOf("android.permission.READ_SMS", "android.permission.RECEIVE_SMS"),
        "Appels" to listOf("android.permission.READ_CALL_LOG", "android.permission.READ_PHONE_STATE"),
        "Fichiers" to listOf("android.permission.READ_EXTERNAL_STORAGE", "android.permission.READ_MEDIA_IMAGES")
    )
    fun nomPerm(g: String) = when (g) {
        "Micro" -> t("Micro", "Microphone"); "Caméra" -> t("Caméra", "Camera"); "Position" -> t("Position", "Location")
        "Contacts" -> "Contacts"; "SMS" -> "SMS"; "Appels" -> t("Appels", "Calls"); else -> t("Fichiers", "Files")
    }

    /** Applis vitales : y toucher peut bloquer le téléphone (étiquette rouge + confirmation). */
    val VITALES = setOf(
        "com.android.systemui", "com.android.phone", "com.android.settings", "android", "com.android.providers.telephony",
        "com.google.android.inputmethod.latin", "com.samsung.android.honeyboard", "com.android.launcher3",
        "com.miui.home", "com.sec.android.app.launcher", "com.google.android.gms", "com.android.vending",
        "com.android.server.telecom", "com.android.dialer", "com.google.android.dialer", "com.android.mms", "com.google.android.apps.messaging",
        "com.android.packageinstaller", "com.google.android.packageinstaller", "com.android.permissioncontroller", "com.google.android.permissioncontroller"
    )

    @Volatile var cache: List<InfoAppli> = emptyList()
    @Volatile var patcheurPresent = false

    fun accesStats(ctx: Context): Boolean {
        val ao = ctx.getSystemService(AppOpsManager::class.java)
        val m = ao.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return m == AppOpsManager.MODE_ALLOWED
    }

    fun demanderAccesStats(ctx: Context) {
        try { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    @Suppress("DEPRECATION")
    fun charger(ctx: Context, avecRam: Boolean = true): List<InfoAppli> {
        val pm = ctx.packageManager
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.MATCH_DISABLED_COMPONENTS
        val paquets = pm.getInstalledPackages(flags)
        val demarrage = pm.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), PackageManager.MATCH_DISABLED_COMPONENTS)
            .map { it.activityInfo.packageName }.toSet()
        patcheurPresent = paquets.any { it.packageName in PATCHEURS }
        val usage = if (accesStats(ctx)) {
            val usm = ctx.getSystemService(UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            val long = usm.queryAndAggregateUsageStats(now - 120L * 86_400_000L, now)
            val semaine = usm.queryAndAggregateUsageStats(now - 7L * 86_400_000L, now)
            long.mapValues { it.value.lastTimeUsed } to semaine.mapValues { it.value.totalTimeInForeground }
        } else null
        val ssm = ctx.getSystemService(StorageStatsManager::class.java)
        val ram = if (avecRam) ramParAppli() else emptyMap()
        val batt = if (avecRam) batterieParUid() else emptyMap()
        val bloquees = bloqueesConnues(ctx)
        val res = ArrayList<InfoAppli>()
        for (p in paquets) {
            val ai = p.applicationInfo ?: continue
            if (p.packageName == ctx.packageName) continue
            val sys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            // on liste les applis système avec une icône (pas les centaines de composants invisibles), sauf en Mode Expert
            if (sys && pm.getLaunchIntentForPackage(p.packageName) == null && !Prefs.modeExpert && p.packageName !in demarrage) continue
            val installeur = try { pm.getInstallSourceInfo(p.packageName).installingPackageName } catch (e: Exception) { null }
            val a = InfoAppli(
                p.packageName, ai.loadLabel(pm).toString(), sys, ai.enabled, p.versionName ?: "",
                installeur, ai.sourceDir ?: "", ai.splitSourceDirs?.toList() ?: emptyList(), ai.uid, p.firstInstallTime,
                (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            )
            a.demarrage = p.packageName in demarrage
            a.bloquee = p.packageName in bloquees
            usage?.let { (l, s) -> a.derniereUtil = l[p.packageName] ?: 0L; a.tempsSemaine = s[p.packageName] ?: 0L }
            try {
                val st = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, p.packageName, Process.myUserHandle())
                a.tailleAppli = st.appBytes; a.tailleDonnees = st.dataBytes; a.tailleCache = st.cacheBytes
            } catch (_: Exception) {
                a.tailleAppli = File(a.sourceDir).length() + a.splits.sumOf { File(it).length() }
            }
            a.ram = ram[p.packageName] ?: 0L
            a.batterie = batt[ai.uid]
            a.permissions = permissionsDe(p)
            evaluer(ctx, a)
            res.add(a)
        }
        cache = res.sortedBy { it.nom.lowercase() }
        return cache
    }

    private fun permissionsDe(p: PackageInfo): List<Pair<String, Boolean>> {
        val req = p.requestedPermissions ?: return emptyList()
        val fl = p.requestedPermissionsFlags ?: IntArray(req.size)
        val res = ArrayList<Pair<String, Boolean>>()
        for ((g, liste) in PERMS) {
            val idx = req.indices.filter { req[it] in liste }
            if (idx.isEmpty()) continue
            res.add(g to idx.any { (fl[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0 })
        }
        return res
    }

    /** RAM utilisée par appli (octets), via « dumpsys meminfo » (Shizuku). */
    fun ramParAppli(): Map<String, Long> {
        if (!Shell.actif()) return emptyMap()
        val r = Shell.exec("dumpsys meminfo", 40)
        val res = HashMap<String, Long>()
        val re = Regex("^\\s*([\\d,]+)K: ([\\w.\\-]+)(:[\\w.\\-]+)? \\(pid")
        var dansSection = false
        for (l in r.sortie.lines()) {
            if (l.startsWith("Total PSS by process") || l.startsWith("Total RSS by process")) { if (res.isNotEmpty()) break; dansSection = true; continue }
            if (dansSection && l.isBlank()) { if (res.isNotEmpty()) break else continue }
            if (!dansSection) continue
            val m = re.find(l) ?: continue
            val ko = m.groupValues[1].replace(",", "").toLongOrNull() ?: continue
            val pkg = m.groupValues[2]
            res[pkg] = (res[pkg] ?: 0L) + ko * 1024
        }
        return res
    }

    /** Consommation batterie estimée par uid (mAh), via « dumpsys batterystats » (Shizuku). */
    fun batterieParUid(): Map<Int, Double> {
        if (!Shell.actif()) return emptyMap()
        val r = Shell.exec("dumpsys batterystats --charged | grep -i -E '^\\s*uid u0a[0-9]+:'", 40)
        val res = HashMap<Int, Double>()
        val re = Regex("(?i)uid u0a(\\d+): ([\\d.]+)")
        for (l in r.sortie.lines()) {
            val m = re.find(l) ?: continue
            val uid = 10000 + (m.groupValues[1].toIntOrNull() ?: continue)
            res[uid] = (res[uid] ?: 0.0) + (m.groupValues[2].toDoubleOrNull() ?: 0.0)
        }
        return res
    }

    // ------------------------------------------------------------------ sécurité / crack

    @Suppress("DEPRECATION")
    private fun certSujet(ctx: Context, pkg: String): Pair<String, String>? = try {
        val pi = ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        val sig = pi.signingInfo?.apkContentsSigners?.firstOrNull() ?: pi.signingInfo?.signingCertificateHistory?.firstOrNull()
        if (sig == null) null else {
            val c = CertificateFactory.getInstance("X509").generateCertificate(sig.toByteArray().inputStream()) as X509Certificate
            val sha = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            c.subjectX500Principal.name to sha
        }
    } catch (e: Exception) { null }

    /** Score de risque 0-100 et raisons lisibles. */
    fun evaluer(ctx: Context, a: InfoAppli) {
        var s = 0
        val r = ArrayList<String>()
        if (a.horsStore) {
            s += 25; r.add(t("Installée hors store (${a.installeur ?: "fichier APK / navigateur"})", "Installed outside a store (${a.installeur ?: "APK file / browser"})"))
            if (a.pkg in CONNUES) { s += 30; r.add(t("Appli connue du Play Store mais installée à côté : souvent une version modifiée", "Well-known Play Store app installed from elsewhere: often a modded version")) }
            if (patcheurPresent) { s += 10; r.add(t("Un outil de crack (type Lucky Patcher) est présent sur le téléphone", "A cracking tool (Lucky Patcher-like) is on the phone")) }
        }
        val nomBas = (a.nom + " " + a.pkg).lowercase()
        if (Regex("mod|crack|hack|patch|premium|unlocked|\\bpro\\b|vip").containsMatchIn(nomBas) && a.horsStore) {
            s += 20; r.add(t("Le nom évoque une version modifiée", "Name suggests a modded version"))
        }
        if (!a.systeme) {
            val c = certSujet(ctx, a.pkg)
            if (c != null && (c.first.contains("Android Debug", true) || c.first.contains("CN=Android,", false) && c.first.contains("O=Android", false))) {
                s += 40; r.add(t("Signée avec une clé de test, pas celle de l'éditeur", "Signed with a test key, not the publisher's"))
            }
        }
        if (a.debuggable && !a.systeme) { s += 15; r.add(t("Mode débogage activé dans l'appli", "App built in debug mode")) }
        val sens = a.permissions.count { it.second }
        if (sens >= 3) { s += minOf(20, sens * 4); r.add(t("$sens permissions sensibles accordées", "$sens sensitive permissions granted")) }
        a.traqueurs?.let { if (it.isNotEmpty()) { s += minOf(20, it.size * 4); r.add(t("${it.size} mouchards publicitaires", "${it.size} ad trackers")) } }
        a.score = s.coerceAtMost(100)
        a.raisons = r
    }

    /** Cherche les traqueurs connus dans le code de l'appli. Peut prendre quelques secondes. */
    fun scannerTraqueurs(a: InfoAppli): List<String> {
        val trouves = LinkedHashSet<String>()
        for (chemin in listOf(a.sourceDir) + a.splits) {
            try {
                ZipFile(chemin).use { z ->
                    val entrees = z.entries().toList().filter { it.name.matches(Regex("classes\\d*\\.dex")) }
                    for (e in entrees) {
                        if (Travail.actif && Travail.estAnnule) throw Annule()
                        val txt = String(z.getInputStream(e).readBytes(), Charsets.ISO_8859_1)
                        for ((sig, nom) in TRAQUEURS) if (txt.contains(sig)) trouves.add(nom)
                    }
                }
            } catch (x: Annule) { throw x } catch (_: Exception) {}
        }
        a.traqueurs = trouves.toList()
        return a.traqueurs!!
    }

    // ------------------------------------------------------------------ RAM globale

    fun ram(ctx: Context): Pair<Long, Long> {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return (mi.totalMem - mi.availMem) to mi.totalMem
    }

    fun pourcentRam(ctx: Context): Int { val (u, tt) = ram(ctx); return if (tt > 0) (u * 100 / tt).toInt() else 0 }

    // ------------------------------------------------------------------ actions

    fun ouvrirReglagesAppli(ctx: Context, pkg: String) {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun forcerArret(ctx: Context, pkg: String): Boolean {
        if (Shell.actif()) return Shell.exec("am force-stop $pkg").ok
        ctx.getSystemService(ActivityManager::class.java).killBackgroundProcesses(pkg)
        return true
    }

    /** Boost : arrête les applis en fond (hors liste blanche). Renvoie (nombre, octets estimés libérés). */
    @Suppress("DEPRECATION")
    fun boost(ctx: Context, intelligent: Boolean): Pair<Int, Long> {
        val avant = ram(ctx).first
        val blanche = Prefs.listeBlanche + ctx.packageName + Shell.PAQUET_SHIZUKU
        val clavier = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        val lanceur = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        val proteges = blanche + VITALES + setOfNotNull(clavier, lanceur)
        var n = 0
        if (Shell.actif()) {
            val ram = ramParAppli()
            val usage = if (intelligent && accesStats(ctx)) {
                val now = System.currentTimeMillis()
                ctx.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(now - 86_400_000L, now).mapValues { it.value.lastTimeUsed }
            } else emptyMap()
            val pm = ctx.packageManager
            for (pkg in ram.keys) {
                if (pkg in proteges) continue
                val sys = try { (pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM) != 0 } catch (e: Exception) { continue }
                if (sys) continue
                if (intelligent && (usage[pkg] ?: 0L) > System.currentTimeMillis() - 30 * 60_000L) continue
                if (Shell.exec("am force-stop $pkg", 10).ok) n++
            }
        } else {
            val am = ctx.getSystemService(ActivityManager::class.java)
            for (ai in ctx.packageManager.getInstalledApplications(0)) {
                if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 || ai.packageName in proteges) continue
                am.killBackgroundProcesses(ai.packageName); n++
            }
        }
        Thread.sleep(800)
        val apres = ram(ctx).first
        Prefs.ajouterBoost()
        return n to (avant - apres).coerceAtLeast(0)
    }

    private fun bloqueesConnues(ctx: Context): Set<String> =
        ctx.getSharedPreferences("nexusai", Context.MODE_PRIVATE).getStringSet("bloquees", emptySet()) ?: emptySet()

    private fun memoriserBloquee(ctx: Context, pkg: String, oui: Boolean) {
        val sp = ctx.getSharedPreferences("nexusai", Context.MODE_PRIVATE)
        val s = (sp.getStringSet("bloquees", emptySet()) ?: emptySet()).toMutableSet()
        if (oui) s.add(pkg) else s.remove(pkg)
        sp.edit().putStringSet("bloquees", s).apply()
    }

    /** Bloque le fonctionnement en fond et le lancement automatique (mode « restreint »). */
    fun bloquerFond(ctx: Context, pkg: String, bloquer: Boolean): Boolean {
        if (!Shell.actif()) { ouvrirReglagesAppli(ctx, pkg); return false }
        val m = if (bloquer) "ignore" else "allow"
        val bucket = if (bloquer) "restricted" else "active"
        val r = Shell.exec("cmd appops set $pkg RUN_ANY_IN_BACKGROUND $m; cmd appops set $pkg RUN_IN_BACKGROUND $m; am set-standby-bucket $pkg $bucket" + (if (bloquer) "; am force-stop $pkg" else ""))
        memoriserBloquee(ctx, pkg, bloquer)
        if (bloquer) Prefs.ajouterBloquees(1)
        return r.ok || r.code == 0
    }

    /** Geler = désactiver l'appli (icône cachée, ne tourne plus). Réversible. */
    fun geler(ctx: Context, pkg: String, geler: Boolean): Boolean {
        if (!Shell.actif()) { ouvrirReglagesAppli(ctx, pkg); return false }
        val r = if (geler) Shell.exec("pm disable-user --user 0 $pkg") else Shell.exec("pm enable $pkg")
        return r.ok
    }

    fun viderCache(ctx: Context, pkg: String): Boolean {
        if (!Shell.actif()) { ouvrirReglagesAppli(ctx, pkg); return false }
        val r = Shell.exec("pm clear --cache-only $pkg 2>&1")
        val ext = Shell.exec("rm -rf /sdcard/Android/data/$pkg/cache/* 2>/dev/null; echo ok")
        return r.ok || ext.ok
    }

    /** Vide le cache de TOUTES les applis d'un coup (Shizuku). */
    fun viderTousLesCaches(): Boolean {
        if (!Shell.actif()) return false
        val r = Shell.exec("pm trim-caches 999G", 180)
        Shell.exec("for d in /sdcard/Android/data/*/cache; do rm -rf \"\$d\"/* 2>/dev/null; done; echo ok", 180)
        return r.ok
    }

    fun changerPermission(ctx: Context, pkg: String, groupe: String, accorder: Boolean): Boolean {
        if (!Shell.actif()) { ouvrirReglagesAppli(ctx, pkg); return false }
        val cmds = (PERMS[groupe] ?: return false).joinToString("; ") { "pm ${if (accorder) "grant" else "revoke"} $pkg $it 2>/dev/null" }
        Shell.exec("$cmds; echo ok")
        return true
    }

    fun bloquerNotifs(ctx: Context, pkg: String, bloquer: Boolean): Boolean {
        if (!Shell.actif()) {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val m = if (bloquer) "ignore" else "allow"
        Shell.exec("cmd appops set $pkg POST_NOTIFICATION $m; pm ${if (bloquer) "revoke" else "grant"} $pkg android.permission.POST_NOTIFICATIONS 2>/dev/null; echo ok")
        return true
    }

    fun notifsBloquees(pkg: String): Boolean =
        Shell.actif() && Shell.exec("cmd appops get $pkg POST_NOTIFICATION").sortie.contains("ignore")

    // ------------------------------------------------------------------ coffre des applis

    val dossierCoffre: File get() = File(Corbeille.dossierNexus, "Coffre")

    class Sauvegarde(val dossier: File, val pkg: String, val nom: String, val version: String, val systeme: Boolean, val date: Long) {
        val taille get() = dossier.listFiles()?.sumOf { it.length() } ?: 0L
    }

    /** Copie l'APK (et ses morceaux) dans NexusAI/Coffre. */
    fun sauvegarder(a: InfoAppli): File? = try {
        val d = File(dossierCoffre, "${a.pkg}_${a.version.replace(Regex("[^\\w.]"), "_")}")
        d.mkdirs()
        File(a.sourceDir).copyTo(File(d, "base.apk"), overwrite = true)
        a.splits.forEachIndexed { i, s -> File(s).copyTo(File(d, "split_$i.apk"), overwrite = true) }
        File(d, "info.json").writeText(JSONObject().put("pkg", a.pkg).put("nom", a.nom).put("version", a.version)
            .put("systeme", a.systeme).put("date", System.currentTimeMillis()).toString())
        d
    } catch (e: Exception) { null }

    fun sauvegardes(): List<Sauvegarde> = (dossierCoffre.listFiles() ?: emptyArray()).mapNotNull { d ->
        try {
            val o = JSONObject(File(d, "info.json").readText())
            Sauvegarde(d, o.getString("pkg"), o.getString("nom"), o.optString("version"), o.optBoolean("systeme"), o.optLong("date"))
        } catch (e: Exception) { null }
    }.sortedByDescending { it.date }

    /** Désinstalle (après sauvegarde). Applis système : retirées pour l'utilisateur, remettables. */
    fun desinstaller(ctx: Context, a: InfoAppli): Boolean {
        if (Shell.actif()) {
            val r = if (a.systeme) Shell.exec("pm uninstall -k --user 0 ${a.pkg}") else Shell.exec("pm uninstall ${a.pkg}")
            return r.sortie.contains("Success")
        }
        ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    /** Réinstalle depuis le coffre (Android demande de confirmer). */
    fun reinstaller(ctx: Context, s: Sauvegarde): Boolean {
        if (s.systeme && Shell.actif()) {
            if (Shell.exec("cmd package install-existing ${s.pkg}").sortie.contains("installed", true)) return true
        }
        return try {
            val pi = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val id = pi.createSession(params)
            pi.openSession(id).use { session ->
                (s.dossier.listFiles() ?: emptyArray()).filter { it.extension == "apk" }.forEach { f ->
                    session.openWrite(f.name, 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; session.fsync(out) }
                }
                val intent = Intent(ctx, RecepteurActions::class.java).setAction(RecepteurActions.INSTALLATION)
                val pend = PendingIntent.getBroadcast(ctx, id, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                session.commit(pend.intentSender)
            }
            true
        } catch (e: Exception) { false }
    }

    /** Installe un APK via l'installateur d'Android ; en cas de refus, le motif exact s'affiche. */
    fun installerApk(ctx: Context, f: java.io.File): Boolean = try {
        val pi = ctx.packageManager.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        pi.openSession(id).use { session ->
            session.openWrite("base.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; session.fsync(out) }
            val intent = Intent(ctx, RecepteurActions::class.java).setAction(RecepteurActions.INSTALLATION)
            val pend = PendingIntent.getBroadcast(ctx, id, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            session.commit(pend.intentSender)
        }
        true
    } catch (e: Exception) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(ctx, t("Installation impossible : ", "Install failed: ") + e.message, android.widget.Toast.LENGTH_LONG).show()
        }
        false
    }

    /** Applis à bloquer conseillées : pas ouvertes depuis 30 j, ou au démarrage et gourmandes. */
    fun conseils(liste: List<InfoAppli>): List<InfoAppli> = liste.filter {
        !it.systeme && it.active && !it.bloquee && it.pkg !in Prefs.listeBlanche && (it.inutile || (it.demarrage && it.ram > 150L * 1048576))
    }.sortedByDescending { it.ram }
}
