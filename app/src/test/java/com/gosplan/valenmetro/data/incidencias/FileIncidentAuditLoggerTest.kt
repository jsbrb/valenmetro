package com.gosplan.valenmetro.data.incidencias

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.model.AiClassification
import com.gosplan.valenmetro.model.Incidencia
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Robolectric integration tests for [FileIncidentAuditLogger].
 *
 * The logger writes to `getExternalFilesDir(null)`, an Android-framework API,
 * so a plain JVM unit test cannot resolve the path. Robolectric supplies a
 * sandboxed [Context] whose external files dir maps to a temp directory,
 * letting us assert the real append behaviour and line format.
 *
 * **SDK note**: Robolectric 4.11.1 supports up to SDK 34; the project targets
 * SDK 35, so `@Config(sdk = [34])` is required (same as [LocalGtfsDataSourceTest]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileIncidentAuditLoggerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `writes an audit entry line to the external file`() {
        val logger = FileIncidentAuditLogger(context)
        val incidencia = Incidencia(
            active = true,
            stopped = false,
            delayed = false,
            affectedLines = listOf("L1"),
            incidentTypes = emptyList(),
            text = "Alerta per calor de nivell groc en el litoral norte",
            sources = emptyList(),
            startTimestamp = null,
            aiClassification = null,
            sourceEndpoint = "PARSE"
        )

        logger.log(incidencia, decision = "HIDDEN_N4_TEXT", endpoint = "PARSE")

        val logFile = File(context.getExternalFilesDir(null), "incident_audit.log")
        assertThat(logFile.exists()).isTrue()
        val content = logFile.readText()
        assertThat(content).contains("source=PARSE")
        assertThat(content).contains("lines=[L1]")
        assertThat(content).contains("types=[]")
        assertThat(content).contains("stopped=false delayed=false")
        assertThat(content).contains("isIncident=null")
        assertThat(content).contains("decision=HIDDEN_N4_TEXT")
        assertThat(content).contains("text=Alerta per calor de nivell groc en el litoral norte")
    }

    @Test
    fun `appends a new line per log call and truncates text to 80 chars`() {
        val logger = FileIncidentAuditLogger(context)
        val longText = "Retrasos por lluvia en la vía con una descripción " +
            "muy larga que supera los ochenta caracteres para verificar el truncado"

        logger.log(sampleIncident(text = longText), decision = "PER_STOP", endpoint = "V2")
        logger.log(sampleIncident(text = "Otro incidente"), decision = "GLOBAL_BANNER", endpoint = "V2")

        val logFile = File(context.getExternalFilesDir(null), "incident_audit.log")
        val lines = logFile.readLines()
        assertThat(lines).hasSize(2)
        // The first entry's text preview must be at most 80 characters.
        assertThat(lines[0].substringAfter("text=").length).isAtMost(80)
    }

    @Test
    fun `records isIncident value when ai classification is present`() {
        val logger = FileIncidentAuditLogger(context)
        val incidencia = sampleIncident(
            aiClassification = AiClassification(isIncident = false)
        ).copy(sourceEndpoint = "V2")

        logger.log(incidencia, decision = "HIDDEN_N1_AI", endpoint = "V2")

        val content = File(context.getExternalFilesDir(null), "incident_audit.log").readText()
        assertThat(content).contains("isIncident=false")
        assertThat(content).contains("source=V2")
        assertThat(content).contains("decision=HIDDEN_N1_AI")
    }

    @Test
    fun `null endpoint is recorded as unknown`() {
        val logger = FileIncidentAuditLogger(context)
        logger.log(sampleIncident(), decision = "PER_STOP", endpoint = null)

        val content = File(context.getExternalFilesDir(null), "incident_audit.log").readText()
        assertThat(content).contains("source=unknown")
    }

    private fun sampleIncident(
        text: String = "Retrasos en la circulación",
        aiClassification: AiClassification? = null
    ) = Incidencia(
        active = true,
        stopped = false,
        delayed = false,
        affectedLines = listOf("L1"),
        incidentTypes = emptyList(),
        text = text,
        sources = emptyList(),
        startTimestamp = null,
        aiClassification = aiClassification
    )
}
