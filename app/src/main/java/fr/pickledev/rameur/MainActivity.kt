package fr.pickledev.rameur

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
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

/** L'écran est une page locale (assets/page.html). Cette activité lui prête le Bluetooth, le réseau et Santé Connect. */
class MainActivity : ComponentActivity() {
    private lateinit var page: WebView
    private lateinit var rameur: Rameur
    private lateinit var sante: Sante
    private lateinit var miseAJour: MiseAJour
    private lateinit var drive: Drive
    private val portee = MainScope()

    private val droitsBluetooth = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    private val demandeBluetooth = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.isNotEmpty() && r.values.all { it }) rameur.demarrer() else dire("bluetooth-refuse")
    }
    private val choixFichier = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        drive.recevoir(it)
    }
    private val demandeSante = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        direSante()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sante = Sante(this)
        miseAJour = MiseAJour(this)
        drive = Drive(this) { choixFichier.launch("Résultats rameur.csv") }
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
        fun ecrireSante(numero: String, seance: String) = repondre(numero) {
            check(sante.autorise()) { "Santé Connect n'est pas autorisé" }
            sante.ecrire(JSONObject(seance))
            "{}"
        }

        @JavascriptInterface
        fun copier(texte: String) = runOnUiThread {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Rameur", texte))
        }

        @JavascriptInterface
        fun lireFeuille(numero: String, id: String) = repondre(numero) { drive.lireFeuille(id) }

        @JavascriptInterface
        fun fichierChoisi() = drive.fichierChoisi()

        @JavascriptInterface
        fun choisirFichier(numero: String) = repondre(numero) {
            drive.choisirFichier()
            "{}"
        }

        @JavascriptInterface
        fun ajouterResultat(numero: String, id: String, entete: String, ligne: String) = repondre(numero) {
            drive.ajouterResultat(id, entete, ligne)
            "{}"
        }
    }
}
