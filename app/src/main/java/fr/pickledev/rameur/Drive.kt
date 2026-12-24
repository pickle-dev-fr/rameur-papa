package fr.pickledev.rameur

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lit la feuille du programme par son lien de partage et écrit les résultats dans un fichier choisi par l'utilisateur.
 * Aucun compte ni autorisation Google : le sélecteur de fichiers d'Android donne accès à ce seul fichier.
 */
class Drive(private val contexte: Context, private val demander: () -> Unit) {
    private val memoire = contexte.getSharedPreferences("drive", Context.MODE_PRIVATE)
    private val verrou = Mutex()
    private var reponse: CompletableDeferred<Uri?>? = null

    fun fichierChoisi() = memoire.contains("resultats")

    /** Résultat du sélecteur de fichiers. */
    fun recevoir(adresse: Uri?) {
        reponse?.complete(adresse)
        reponse = null
    }

    suspend fun choisirFichier() {
        val attente = CompletableDeferred<Uri?>()
        reponse = attente
        demander()
        val adresse = checkNotNull(attente.await()) { "annule" }
        contexte.contentResolver.takePersistableUriPermission(
            adresse, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        memoire.edit().putString("resultats", adresse.toString()).apply()
    }

    suspend fun lireFeuille(id: String): String = withContext(Dispatchers.IO) {
        require(Regex("[A-Za-z0-9_-]{20,100}").matches(id)) { "lien-incorrect" }
        val c = URL("https://docs.google.com/spreadsheets/d/$id/gviz/tq?tqx=out:json&headers=0&sheet=Programme&range=A2:E")
            .openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false // une feuille privée renvoie vers la page de connexion
            c.useCaches = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            when (val statut = c.responseCode) {
                200 -> c.inputStream.bufferedReader().use { it.readText() }
                in 300..399, 401, 403 -> throw IllegalStateException("feuille-privee")
                404, 410 -> throw IllegalStateException("feuille-introuvable")
                else -> throw IllegalStateException("Google, erreur $statut")
            }
        } finally {
            c.disconnect()
        }
    }

    /** Ajoute une ligne, sauf si la séance [id] y est déjà. Si la lecture échoue, rien n'est écrit. */
    suspend fun ajouterResultat(id: String, entete: String, ligne: String) = verrou.withLock {
        withContext(Dispatchers.IO) {
            val adresse = Uri.parse(checkNotNull(memoire.getString("resultats", null)) { "sans-fichier" })
            try {
                val r = contexte.contentResolver
                val avant = checkNotNull(r.openInputStream(adresse)).bufferedReader().use { it.readText() }
                val apres = Resultats.ajouter(avant, id, entete, ligne) ?: return@withContext
                checkNotNull(r.openOutputStream(adresse, "wt")).use { it.write(apres.toByteArray()) }
            } catch (e: Exception) {
                throw IllegalStateException("fichier-injoignable", e)
            }
        }
    }
}

object Resultats {
    /** Nouveau contenu du fichier, ou null si la séance y est déjà. */
    fun ajouter(avant: String, id: String, entete: String, ligne: String): String? = when {
        avant.contains(id) -> null
        avant.isBlank() -> "$entete\n$ligne\n"
        else -> avant.trimEnd('\r', '\n') + "\n$ligne\n"
    }
}
