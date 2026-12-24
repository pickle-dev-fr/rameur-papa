package fr.pickledev.rameur

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.UUID

/** Connexion au rameur. Se rétablit seule tant que [arreter] n'est pas appelé. Tout passe par le fil principal. */
@SuppressLint("MissingPermission") // vérifié par MainActivity avant tout appel
@Suppress("DEPRECATION") // ces appels marchent sur toutes les versions visées
class Rameur(private val contexte: Context, private val evenement: (nom: String, mesure: Mesure?) -> Unit) {
    private val fil = Handler(Looper.getMainLooper())
    private val adaptateur get() = contexte.getSystemService(BluetoothManager::class.java)?.adapter
    private var gatt: BluetoothGatt? = null
    private var canal: BluetoothGattCharacteristic? = null
    private var voulu = false
    private var dejaRelie = false
    private var recherche = false
    private var derniereTrame = 0L

    fun demarrer() {
        arreter()
        if (adaptateur?.isEnabled != true) {
            evenement("bluetooth-coupe", null)
            return
        }
        voulu = true
        dejaRelie = false
        chercher()
    }

    fun arreter() {
        voulu = false
        finRecherche()
        fermer()
        fil.removeCallbacksAndMessages(null)
    }

    private fun fermer() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        canal = null
    }

    private fun chercher() {
        if (!voulu || recherche) return
        val scanner = adaptateur?.bluetoothLeScanner
        if (scanner == null) {
            abandonnerOuRelancer()
            return
        }
        recherche = true
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), trouve)
        fil.postDelayed({ if (recherche) abandonnerOuRelancer() }, 25_000)
    }

    private fun finRecherche() {
        if (recherche) runCatching { adaptateur?.bluetoothLeScanner?.stopScan(trouve) }
        recherche = false
    }

    /** À la première connexion on prévient ; en cours de séance on insiste. */
    private fun abandonnerOuRelancer() {
        if (dejaRelie) {
            relancer()
        } else {
            arreter()
            evenement("introuvable", null)
        }
    }

    private val trouve = object : ScanCallback() {
        override fun onScanResult(type: Int, r: ScanResult) {
            val nom = r.scanRecord?.deviceName ?: r.device.name ?: return
            if (!nom.startsWith("Rower")) return
            fil.post {
                if (!recherche || !voulu) return@post
                finRecherche()
                fil.removeCallbacksAndMessages(null)
                derniereTrame = SystemClock.elapsedRealtime()
                gatt = r.device.connectGatt(contexte, false, retour, BluetoothDevice.TRANSPORT_LE)
                fil.postDelayed(surveillance, 2_000)
            }
        }

        override fun onScanFailed(erreur: Int) {
            fil.post { if (recherche) abandonnerOuRelancer() }
        }
    }

    /** Coupe et recommence si la console se tait trop longtemps. */
    private val surveillance = object : Runnable {
        override fun run() {
            val silence = SystemClock.elapsedRealtime() - derniereTrame
            if (silence > (if (dejaRelie) 6_000 else 15_000)) abandonnerOuRelancer() else fil.postDelayed(this, 2_000)
        }
    }

    private fun relancer() {
        finRecherche()
        fermer()
        fil.removeCallbacksAndMessages(null)
        if (!voulu) return
        if (dejaRelie) evenement("coupe", null)
        fil.postDelayed({ chercher() }, 1_500)
    }

    private val lecture = object : Runnable {
        override fun run() {
            if (canal == null) return
            ecrire(Protocole.LECTURE)
            fil.postDelayed(this, 1_000)
        }
    }

    private fun ecrire(d: ByteArray) {
        val c = canal ?: return
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        c.value = d
        gatt?.writeCharacteristic(c)
    }

    private val retour = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, statut: Int, etat: Int) {
            fil.post {
                if (g !== gatt) return@post
                if (etat == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
                else if (etat == BluetoothProfile.STATE_DISCONNECTED) relancer()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, statut: Int) {
            fil.post {
                if (g !== gatt) return@post
                val c = g.getService(uuid("fff0"))?.getCharacteristic(uuid("fff6"))
                val reglage = c?.getDescriptor(uuid("2902"))
                if (c == null || reglage == null) {
                    relancer()
                    return@post
                }
                canal = c
                g.setCharacteristicNotification(c, true)
                reglage.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(reglage)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, statut: Int) {
            fil.post { if (g === gatt) ecrire(Protocole.SALUTATION) }
        }

        @Deprecated("Remplacé dans Android 13, mais toujours appelé")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val d = c.value?.copyOf() ?: return
            fil.post { if (g === gatt) recevoir(d) }
        }
    }

    private fun recevoir(d: ByteArray) {
        derniereTrame = SystemClock.elapsedRealtime()
        when {
            Protocole.estCode(d) -> ecrire(Protocole.reponse(d))
            Protocole.estAccepte(d) -> {
                dejaRelie = true
                evenement("connecte", null)
                fil.removeCallbacks(lecture)
                fil.post(lecture)
            }
            else -> Protocole.mesure(d)?.let { evenement("mesure", it) }
        }
    }

    private fun uuid(court: String) = UUID.fromString("0000$court-0000-1000-8000-00805f9b34fb")
}
