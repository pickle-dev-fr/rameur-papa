package fr.pickledev.rameur

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MiseAJourTest {
    @Test
    fun litLeNumeroDeVersion() {
        assertEquals(12, MiseAJour.numero("v1.12"))
        assertNull(MiseAJour.numero("v2.0"))
        assertNull(MiseAJour.numero("essai"))
    }
}
