package fr.pickledev.rameur

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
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

    /**
     * Télécharge l'APK, puis le confie à l'installateur d'Android. Il affiche « Ouvrir » à la fin, ce qu'une session
     * PackageInstaller ne fait pas, et sa propre tâche survit à la fermeture de l'appli pendant la mise à jour.
     */
    fun installer(adresse: String) {
        require(adresseValable(adresse)) { "adresse inattendue" }
        val fichier = File(contexte.cacheDir, "maj/rameur.apk")
        fichier.parentFile?.mkdirs()
        val c = URL(adresse).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            check(c.responseCode == 200) { "erreur ${c.responseCode}" }
            val taille = c.contentLengthLong
            val recu = c.inputStream.use { entree -> fichier.outputStream().use { entree.copyTo(it) } }
            check(taille < 0 || recu == taille) { "téléchargement incomplet" }
        } finally {
            c.disconnect()
        }
        val lien = FileProvider.getUriForFile(contexte, "${contexte.packageName}.fichiers", fichier)
        contexte.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(lien, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    companion object {
        fun adresseValable(adresse: String) = ADRESSE_APK.matches(adresse)
        fun numero(etiquette: String): Int? = Regex("""^v1\.(\d+)$""").find(etiquette)?.groupValues?.get(1)?.toIntOrNull()
    }
}

/** Après une mise à jour, tente de rouvrir l'appli. Android 10 et plus le bloquent souvent : il reste « Ouvrir ». */
class Relance : BroadcastReceiver() {
    override fun onReceive(contexte: Context, i: Intent) {
        if (i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        File(contexte.cacheDir, "maj").deleteRecursively()
        runCatching {
            contexte.startActivity(Intent(contexte, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
