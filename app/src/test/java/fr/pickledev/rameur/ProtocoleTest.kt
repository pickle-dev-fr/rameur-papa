package fr.pickledev.rameur

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trames réelles, capturées entre Kinomap et le rameur le 24/12/2026. */
class ProtocoleTest {
    private fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun repondAuxDeuxCodesCaptures() {
        assertArrayEquals(hex("ff bb 81 31 d1 48 ec"), Protocole.reponse(hex("fc 15 85 44 d3 ec")))
        assertArrayEquals(hex("ff bb 69 6c eb c2 ec"), Protocole.reponse(hex("fc 11 8f 1e 92 ec")))
    }

    @Test
    fun distingueLeCodeDeLAccord() {
        assertTrue(Protocole.estCode(hex("fc 15 85 44 d3 ec")))
        assertTrue(Protocole.estAccepte(hex("fc aa ec")))
    }

    @Test
    fun decodeUneMesure() {
        assertEquals(
            Mesure(19, 130, 5.1, 24),
            Protocole.mesure(hex("fc ac 09 00 3b 00 13 00 0d 00 00 33 00 18 00 11 6c ec")),
        )
    }

    @Test
    fun refuseUneSommeFausse() {
        assertNull(Protocole.mesure(hex("fc ac 09 00 3b 00 13 00 0d 00 00 33 00 18 00 11 6d ec")))
    }
}
