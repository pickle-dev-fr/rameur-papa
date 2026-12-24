package fr.pickledev.rameur

/** Mesure lue sur la console. Les compteurs repartent de zéro à chaque connexion. */
data class Mesure(val coups: Int, val metres: Int, val kcal: Double, val cadence: Int)

/**
 * Protocole du Skandika Venn, relevé entre Kinomap et la console (service fff0, canal fff6).
 * Ne jamais lire fff5 : ce canal protégé déclenche une demande de code PIN.
 */
object Protocole {
    val SALUTATION = octets(0xff, 0xaa, 0xec)
    val LECTURE = octets(0xff, 0xfd, 0x09, 0x06, 0xec)

    fun octets(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun ByteArray.o(i: Int) = this[i].toInt() and 0xff
    private fun ByteArray.u16(i: Int) = (o(i) shl 8) or o(i + 1)

    fun estCode(d: ByteArray) = d.size == 6 && d.o(0) == 0xfc && d.o(5) == 0xec
    fun estAccepte(d: ByteArray) = d.contentEquals(octets(0xfc, 0xaa, 0xec))

    /** Réponse attendue : 6 × code + 0x123456, sur 32 bits. */
    fun reponse(d: ByteArray): ByteArray {
        val code = (d.o(1).toLong() shl 24) or (d.o(2).toLong() shl 16) or (d.o(3).toLong() shl 8) or d.o(4).toLong()
        val r = 6 * code + 0x123456
        return octets(
            0xff, 0xbb, ((r shr 24) and 0xff).toInt(), ((r shr 16) and 0xff).toInt(),
            ((r shr 8) and 0xff).toInt(), (r and 0xff).toInt(), 0xec,
        )
    }

    fun mesure(d: ByteArray): Mesure? {
        if (d.size != 18 || d.o(0) != 0xfc || d.o(1) != 0xac || d.o(17) != 0xec) return null
        val somme = (1..15).sumOf { d.o(it) } and 0xff
        if (somme != d.o(16)) return null
        return Mesure(d.u16(5), d.u16(7) * 10, d.u16(10) / 10.0, d.u16(12))
    }
}
