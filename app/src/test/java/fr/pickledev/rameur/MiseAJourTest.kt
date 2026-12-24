package fr.pickledev.rameur

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiseAJourTest {
    @Test
    fun litLeNumeroDeVersion() {
        assertEquals(12, MiseAJour.numero("v1.12"))
        assertNull(MiseAJour.numero("v2.0"))
        assertNull(MiseAJour.numero("essai"))
    }

    @Test
    fun nAccepteQueLesApkDuCompte() {
        assertTrue(MiseAJour.adresseValable("https://github.com/pickle-dev-fr/skandika-venn-app/releases/download/v1.12/rameur.apk"))
        assertFalse(MiseAJour.adresseValable("https://github.com/quelquun/skandika-venn-app/releases/download/v1.12/rameur.apk"))
        assertFalse(MiseAJour.adresseValable("https://github.com/pickle-dev-fr/../quelquun/releases/download/v1.12/rameur.apk"))
    }
}
