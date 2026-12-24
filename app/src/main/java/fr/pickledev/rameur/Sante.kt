package fr.pickledev.rameur

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/** Écriture d'une séance dans Santé Connect. */
class Sante(private val contexte: Context) {
    val permissions = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class),
    )

    fun disponible() = HealthConnectClient.getSdkStatus(contexte) == HealthConnectClient.SDK_AVAILABLE
    private fun client() = HealthConnectClient.getOrCreate(contexte)
    suspend fun autorise() = disponible() && client().permissionController.getGrantedPermissions().containsAll(permissions)

    suspend fun ecrire(s: JSONObject) {
        val debut = Instant.parse(s.getString("debut"))
        val fin = maxOf(Instant.parse(s.getString("fin")), debut.plusSeconds(1))
        val zoneDebut = ZoneId.systemDefault().rules.getOffset(debut)
        val zoneFin = ZoneId.systemDefault().rules.getOffset(fin)

        // Le même identifiant remplace la séance au lieu de la doubler en cas de nouvel envoi.
        fun meta(quoi: String) = Metadata.activelyRecorded(
            clientRecordId = "${s.getString("id")}-$quoi",
            device = Device(type = Device.TYPE_PHONE),
        )

        val donnees = mutableListOf<Record>(
            ExerciseSessionRecord(
                startTime = debut, startZoneOffset = zoneDebut, endTime = fin, endZoneOffset = zoneFin,
                metadata = meta("seance"),
                exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE,
                title = s.getString("titre"),
                notes = "${s.getInt("coups")} coups, ${s.getInt("cadence")} coups/min en moyenne",
            )
        )
        val metres = s.getDouble("metres")
        if (metres > 0) donnees += DistanceRecord(
            startTime = debut, startZoneOffset = zoneDebut, endTime = fin, endZoneOffset = zoneFin,
            distance = Length.meters(metres), metadata = meta("distance"),
        )
        val kcal = s.getDouble("kcal")
        if (kcal > 0) donnees += TotalCaloriesBurnedRecord(
            startTime = debut, startZoneOffset = zoneDebut, endTime = fin, endZoneOffset = zoneFin,
            energy = Energy.kilocalories(kcal), metadata = meta("calories"),
        )
        client().insertRecords(donnees)
    }

    /** Retire ce que [ecrire] a ajouté pour cette séance. Une appli ne peut effacer que ses propres données. */
    suspend fun supprimer(s: JSONObject) {
        val id = s.getString("id")
        client().deleteRecords(ExerciseSessionRecord::class, emptyList(), listOf("$id-seance"))
        if (s.getDouble("metres") > 0) client().deleteRecords(DistanceRecord::class, emptyList(), listOf("$id-distance"))
        if (s.getDouble("kcal") > 0) client().deleteRecords(TotalCaloriesBurnedRecord::class, emptyList(), listOf("$id-calories"))
    }
}
