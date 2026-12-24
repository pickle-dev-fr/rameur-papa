package fr.pickledev.rameur

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Identifiant permanent du dépôt GitHub : il reste valable si le dépôt change de nom. */
private const val DEPOT = 1510045593L
private val ADRESSE_APK = Regex("""^https://github\.com/pickle-dev-fr/[\w.-]+/releases/download/v1\.\d+/rameur\.apk$""")

/**
 * Mises à jour depuis les versions publiées sur GitHub (dépôt public, sans identifiant).
 * Android refuse de lui-même un APK qui n'a pas la même signature que l'appli installée.
 */
class MiseAJour(private val contexte: Context) {
    @Suppress("DEPRECATION")
    val version: Int get() = contexte.packageManager.getPackageInfo(contexte.packageName, 0).versionCode

    /** Renvoie {version, adresse} si une version plus récente est publiée, sinon {}. */
    fun chercher(): JSONObject {
        val c = URL("https://api.github.com/repositories/$DEPOT/releases/latest").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            if (c.responseCode != 200) return JSONObject()
            val r = JSONObject(c.inputStream.bufferedReader().readText())
            val numero = numero(r.getString("tag_name")) ?: return JSONObject()
            val fichiers = r.getJSONArray("assets")
            val apk = (0 until fichiers.length()).map { fichiers.getJSONObject(it) }.find { it.getString("name") == "rameur.apk" }
            if (numero <= version || apk == null) return JSONObject()
            return JSONObject().put("version", "1.$numero").put("adresse", apk.getString("browser_download_url"))
        } finally {
            c.disconnect()
        }
    }

    /** Télécharge l'APK dans une session d'installation, puis Android demande confirmation. */
    fun installer(adresse: String) {
        require(adresseValable(adresse)) { "adresse inattendue" }
        val installeur = contexte.packageManager.packageInstaller
        installeur.mySessions.forEach { runCatching { installeur.abandonSession(it.sessionId) } }
        val reglages = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        reglages.setAppPackageName(contexte.packageName)
        val numero = installeur.createSession(reglages)
        val c = URL(adresse).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            check(c.responseCode == 200) { "erreur ${c.responseCode}" }
            val taille = c.contentLengthLong
            installeur.openSession(numero).use { s ->
                var recu = 0L
                s.openWrite("rameur.apk", 0, taille).use { sortie ->
                    recu = c.inputStream.use { it.copyTo(sortie) }
                    s.fsync(sortie)
                }
                check(taille < 0 || recu == taille) { "téléchargement incomplet" }
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val suite = PendingIntent.getBroadcast(
                    contexte, numero, Intent(contexte, SuiteInstallation::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                s.commit(suite.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installeur.abandonSession(numero) }
            throw e
        } finally {
            c.disconnect()
        }
    }

    companion object {
        fun adresseValable(adresse: String) = ADRESSE_APK.matches(adresse)
        fun numero(etiquette: String): Int? = Regex("""^v1\.(\d+)$""").find(etiquette)?.groupValues?.get(1)?.toIntOrNull()
    }
}

/** Reçoit l'avancement de l'installation : demande de confirmation, ou échec à afficher. */
class SuiteInstallation : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(contexte: Context, i: Intent) {
        when (val statut = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmation = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                contexte.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> auRetour?.invoke("annulée")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                auRetour?.invoke("signature différente : désinstalle l'appli puis réinstalle-la")
            else -> auRetour?.invoke(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "erreur $statut")
        }
    }

    companion object {
        var auRetour: ((String) -> Unit)? = null
    }
}
