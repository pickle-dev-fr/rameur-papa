package fr.pickledev.rameur

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.health.connect.client.PermissionController
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** L'écran est une page locale (assets/page.html). Cette activité lui prête le Bluetooth, le réseau et Santé Connect. */
class MainActivity : ComponentActivity() {
    private lateinit var page: WebView
    private lateinit var rameur: Rameur
    private lateinit var sante: Sante
    private lateinit var miseAJour: MiseAJour
    private val portee = MainScope()

    private val droitsBluetooth = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    private val demandeBluetooth = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.isNotEmpty() && r.values.all { it }) rameur.demarrer() else dire("bluetooth-refuse")
    }
    private val demandeSante = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        direSante()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC // les boutons du téléphone règlent les bips, pas la sonnerie
        sante = Sante(this)
        miseAJour = MiseAJour(this)
        SuiteInstallation.auRetour = { dire("maj", JSONObject().put("message", it)) }
        rameur = Rameur(this) { nom, m ->
            dire(nom, m?.let {
                JSONObject().put("coups", it.coups).put("metres", it.metres).put("kcal", it.kcal).put("cadence", it.cadence)
            })
        }
        val fichiers = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        page = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(0xFFDCEDF9.toInt())
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = fichiers.shouldInterceptRequest(r.url)
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true // jamais d'autre page que la nôtre
            }
            addJavascriptInterface(Pont(), "Natif")
            loadUrl("https://appassets.androidplatform.net/assets/page.html")
        }
        val cadre = FrameLayout(this).apply {
            setBackgroundColor(0xFFDCEDF9.toInt())
            addView(page)
        }
        setContentView(cadre)
        ViewCompat.setOnApplyWindowInsetsListener(cadre) { v, i ->
            val b = i.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                page.evaluateJavascript("retourArriere()") { if (it != "true") finish() }
            }
        })
    }

    override fun onDestroy() {
        SuiteInstallation.auRetour = null
        rameur.arreter()
        portee.cancel()
        page.destroy()
        super.onDestroy()
    }

    /** Envoie un évènement à la page. JSONObject.quote protège le contenu. */
    private fun dire(nom: String, donnees: JSONObject? = null) = runOnUiThread {
        if (!isDestroyed) page.evaluateJavascript("natif(${JSONObject.quote(nom)}, ${donnees ?: "null"})", null)
    }

    private fun direSante() {
        portee.launch {
            val e = when {
                !sante.disponible() -> "absente"
                runCatching { sante.autorise() }.getOrDefault(false) -> "ok"
                else -> "a-autoriser"
            }
            dire("sante", JSONObject().put("etat", e))
        }
    }

    private fun repondre(numero: String, travail: suspend () -> String) {
        portee.launch {
            val r = JSONObject().put("numero", numero)
            try {
                r.put("texte", travail())
            } catch (e: Exception) {
                r.put("erreur", e.message ?: e.javaClass.simpleName)
            }
            dire("reponse", r)
        }
    }

    /** Le script Google répond par une redirection, que HttpURLConnection suit en GET comme attendu. */
    private suspend fun poster(adresse: String, corps: String): String = withContext(Dispatchers.IO) {
        require(adresse.startsWith("https://script.google.com/")) { "adresse inattendue" }
        val c = URL(adresse).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(corps.toByteArray()) }
            check(c.responseCode == 200) { "erreur ${c.responseCode}" }
            c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    inner class Pont {
        @JavascriptInterface
        fun connecter() = runOnUiThread {
            if (droitsBluetooth.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) rameur.demarrer()
            else demandeBluetooth.launch(droitsBluetooth)
        }

        @JavascriptInterface
        fun deconnecter() = runOnUiThread { rameur.arreter() }

        @JavascriptInterface
        fun ecranAllume(oui: Boolean) = runOnUiThread {
            if (oui) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        @JavascriptInterface
        fun version() = "1.${miseAJour.version}"

        @JavascriptInterface
        fun chercherMaj(numero: String) = repondre(numero) { withContext(Dispatchers.IO) { miseAJour.chercher().toString() } }

        @JavascriptInterface
        fun installerMaj(numero: String, adresse: String) = repondre(numero) {
            withContext(Dispatchers.IO) { miseAJour.installer(adresse) }
            "{}"
        }

        @JavascriptInterface
        fun etatSante() = runOnUiThread { direSante() }

        @JavascriptInterface
        fun autoriserSante() = runOnUiThread {
            if (sante.disponible()) demandeSante.launch(sante.permissions) else direSante()
        }

        @JavascriptInterface
        fun supprimerSante(numero: String, seance: String) = repondre(numero) {
            check(sante.autorise()) { "Santé Connect n'est pas autorisé" }
            sante.supprimer(JSONObject(seance))
            "{}"
        }

        @JavascriptInterface
        fun ecrireSante(numero: String, seance: String) = repondre(numero) {
            check(sante.autorise()) { "Santé Connect n'est pas autorisé" }
            sante.ecrire(JSONObject(seance))
            "{}"
        }

        @JavascriptInterface
        fun feuille(numero: String, adresse: String, corps: String) = repondre(numero) { poster(adresse, corps) }
    }
}
