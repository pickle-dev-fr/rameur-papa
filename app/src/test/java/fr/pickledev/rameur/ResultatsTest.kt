package fr.pickledev.rameur

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultatsTest {
    @Test fun `un fichier vide reçoit l'en-tête`() = assertEquals("Id,Coups\na,1\n", Resultats.ajouter("", "a", "Id,Coups", "a,1"))
    @Test fun `les lignes déjà là sont conservées`() =
        assertEquals("Id,Coups\na,1\nb,2\n", Resultats.ajouter("Id,Coups\r\na,1".replace("\r", ""), "b", "Id,Coups", "b,2"))
    @Test fun `une séance n'est pas ajoutée deux fois`() = assertNull(Resultats.ajouter("Id,Coups\na,1\n", "a", "Id,Coups", "a,1"))
}
