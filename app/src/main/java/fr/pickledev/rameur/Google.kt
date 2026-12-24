package fr.pickledev.rameur

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Accès au compte Google, limité aux fichiers créés par l'appli (drive.file). Le jeton ne sort pas de cette classe. */
class Google(private val activite: Activity, private val demander: (PendingIntent) -> Unit) {
    private val client = Identity.getAuthorizationClient(activite)
    private var reponse: CompletableDeferred<Intent?>? = null

    /** Résultat de l'écran de choix du compte. */
    fun recevoir(donnees: Intent?) {
        reponse?.complete(donnees)
        reponse = null
    }

    /** Sans [interactif], échoue avec « google-a-relier » au lieu d'ouvrir un écran. */
    suspend fun jeton(interactif: Boolean): String {
        try {
            val demande = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file"))).build()
            var r = client.authorize(demande).await()
            if (r.hasResolution()) {
                val ecran = r.pendingIntent
                check(interactif && ecran != null) { "google-a-relier" }
                val attente = CompletableDeferred<Intent?>()
                reponse = attente
                demander(ecran)
                r = client.getAuthorizationResultFromIntent(attente.await())
            }
            return checkNotNull(r.accessToken) { "google-a-relier" }
        } catch (e: ApiException) {
            throw IllegalStateException(
                when (e.statusCode) {
                    CommonStatusCodes.CANCELED -> "google-annule"
                    CommonStatusCodes.DEVELOPER_ERROR -> "google-non-declare"
                    CommonStatusCodes.NETWORK_ERROR -> "réseau"
                    else -> "Google, erreur ${e.statusCode}"
                }
            )
        }
    }

    suspend fun appeler(methode: String, adresse: String, corps: String): String {
        require(PERMIS.any { adresse.startsWith(it) } && methode in listOf("GET", "POST", "PUT")) { "adresse inattendue" }
        repeat(2) { essai ->
            val jeton = jeton(false)
            val (statut, texte) = withContext(Dispatchers.IO) { requete(methode, adresse, corps, jeton) }
            if (statut in 200..299) return texte
            if (statut != 401 || essai == 1) throw IllegalStateException("google-$statut")
            // Jeton périmé dans le cache : on le jette et on recommence une fois.
            withContext(Dispatchers.IO) { runCatching { GoogleAuthUtil.clearToken(activite, jeton) } }
        }
        throw IllegalStateException("google-401")
    }

    private fun requete(methode: String, adresse: String, corps: String, jeton: String): Pair<Int, String> {
        val c = URL(adresse).openConnection() as HttpURLConnection
        try {
            c.requestMethod = methode
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer $jeton")
            if (methode != "GET") {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(corps.toByteArray()) }
            }
            val statut = c.responseCode
            val flux = if (statut < 400) c.inputStream else c.errorStream
            return statut to (flux?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        val PERMIS = listOf("https://sheets.googleapis.com/v4/spreadsheets", "https://www.googleapis.com/drive/v3/files?")
    }
}
