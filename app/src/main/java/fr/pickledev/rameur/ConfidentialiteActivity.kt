package fr.pickledev.rameur

import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity

class ConfidentialiteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            setPadding(48, 160, 48, 48)
            textSize = 18f
            text = "Rameur écrit dans Santé Connect la durée, la distance et les calories de tes séances. " +
                "L'appli ne lit aucune donnée de santé.\n\nLes séances sont aussi envoyées au Google Sheet " +
                "que tu as relié, et nulle part ailleurs."
        })
    }
}
