package com.gosplan.valenmetro.network.dto

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Test

/**
 * Unit tests for DTO-to-domain mappers and DTO deserialization.
 *
 * Covers:
 * - [PrevisionDto] → [Train] mapping (line normalization, seconds→minutes)
 * - [IncidenciaV2Dto] → [Incidencia] mapping (text sourcing, null handling)
 * - [IncidenciaParseDto] → [Incidencia] mapping (localized content)
 * - Unknown-field tolerance (lenient JSON parsing)
 * - [EstadoParadaDto] gate logic (open/closed station)
 */
@OptIn(ExperimentalSerializationApi::class)
class DtoMappingTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    // ─── PrevisionDto → Train ─────────────────────────────────────────────

    @Test
    fun `previsionDto maps to Train with line as string`() {
        val dto = PrevisionDto(
            line = 3,
            destino = "Rafelbunyol",
            seconds = 300,
            hora = "14:05",
            vehicle = 1001
        )
        val train = dto.toTrain()

        assertThat(train.line).isEqualTo("3")
        assertThat(train.destination).isEqualTo("Rafelbunyol")
        assertThat(train.minutes).isEqualTo(5)  // 300/60 = 5
        assertThat(train.seconds).isEqualTo(300)  // raw seconds passed through for countdown
        assertThat(train.arrivalTime).isEqualTo("14:05")
        assertThat(train.trainId).isEqualTo(1001)
        assertThat(train.routeColor).isEmpty()  // real-time carries no color
    }

    @Test
    fun `previsionDto seconds less than 60 floors to zero minutes`() {
        val dto = PrevisionDto(line = 1, destino = "Test", seconds = 45, hora = "00:00")
        assertThat(dto.toTrain().minutes).isEqualTo(0)
    }

    @Test
    fun `previsionDto zero seconds gives zero minutes`() {
        val dto = PrevisionDto(line = 1, destino = "Test", seconds = 0, hora = "00:00")
        assertThat(dto.toTrain().minutes).isEqualTo(0)
    }

    @Test
    fun `previsionDto null vehicle maps to null trainId`() {
        val dto = PrevisionDto(line = 1, destino = "Test", seconds = 120, hora = "00:02", vehicle = null)
        assertThat(dto.toTrain().trainId).isNull()
    }

    @Test
    fun `previsionResponseDto toTrains maps all predictions preserving order`() {
        val response = PrevisionResponseDto(
            previsiones = listOf(
                PrevisionDto(line = 3, destino = "A", seconds = 120, hora = "14:02"),
                PrevisionDto(line = 5, destino = "B", seconds = 600, hora = "14:10")
            )
        )
        val trains = response.toTrains()
        assertThat(trains).hasSize(2)
        assertThat(trains[0].line).isEqualTo("3")
        assertThat(trains[0].minutes).isEqualTo(2)
        assertThat(trains[1].line).isEqualTo("5")
        assertThat(trains[1].minutes).isEqualTo(10)
    }

    @Test
    fun `empty previsionResponseDto maps to empty train list`() {
        val response = PrevisionResponseDto(previsiones = emptyList())
        assertThat(response.toTrains()).isEmpty()
    }

    // ─── Unknown field tolerance ──────────────────────────────────────────

    @Test
    fun `previsionDto tolerates unknown fields in JSON`() {
        val jsonStr = """
            {
                "line": 3,
                "destino": "Rafelbunyol",
                "seconds": 300,
                "hora": "14:05",
                "future_field": "ignored",
                "another_new_field": 42
            }
        """.trimIndent()
        val dto = json.decodeFromString(PrevisionDto.serializer(), jsonStr)
        assertThat(dto.line).isEqualTo(3)
        assertThat(dto.destino).isEqualTo("Rafelbunyol")
        assertThat(dto.seconds).isEqualTo(300)
    }

    @Test
    fun `incidenciaV2Dto tolerates unknown fields in JSON`() {
        val jsonStr = """
            {
                "active": true,
                "stopped": false,
                "delayed": true,
                "affected_lines": ["L1", "L4"],
                "future_status_field": "something",
                "ai_classification": null
            }
        """.trimIndent()
        val dto = json.decodeFromString(IncidenciaV2Dto.serializer(), jsonStr)
        assertThat(dto.active).isTrue()
        assertThat(dto.affectedLines).containsExactly("L1", "L4")
    }

    @Test
    fun `estadoParadaDto tolerates unknown fields`() {
        val jsonStr = """
            {
                "abierta": true,
                "estado": "OK",
                "id_parada": "20",
                "predicciones_count": 5,
                "new_api_field": "value"
            }
        """.trimIndent()
        val dto = json.decodeFromString(EstadoParadaDto.serializer(), jsonStr)
        assertThat(dto.abierta).isTrue()
        assertThat(dto.prediccionesCount).isEqualTo(5)
    }

    @Test
    fun `incidenciasV2ResponseDto tolerates unknown top-level and nested fields`() {
        val jsonStr = """
            {
                "success": true,
                "timestamp": "2026-01-01T00:00:00Z",
                "data": {
                    "ai_classification_enabled": true,
                    "by_incidents": [],
                    "new_summary_field": {}
                },
                "new_top_field": 123
            }
        """.trimIndent()
        val dto = json.decodeFromString(IncidenciasV2ResponseDto.serializer(), jsonStr)
        assertThat(dto.success).isTrue()
        assertThat(dto.data.byIncidents).isEmpty()
    }

    @Test
    fun `incidenciasParseDto tolerates unknown fields`() {
        val jsonStr = """
            {
                "id": "abc",
                "linea_fgv": "L1",
                "langs": {"ES": {"titulo": "Test"}},
                "new_field": true
            }
        """.trimIndent()
        val dto = json.decodeFromString(IncidenciaParseDto.serializer(), jsonStr)
        assertThat(dto.lineaFgv).isEqualTo("L1")
        assertThat(dto.langs?.es?.titulo).isEqualTo("Test")
    }

    // ─── IncidenciaV2Dto → Incidencia ─────────────────────────────────────

    @Test
    fun `incidenciaV2Dto maps all fields to domain Incidencia`() {
        val dto = IncidenciaV2Dto(
            active = true,
            stopped = false,
            delayed = true,
            affectedLines = listOf("L1", "L4"),
            incidentTypes = listOf("Retrasos"),
            sources = listOf("Twitter"),
            start = IncidenciaEventDto(createdAt = "2026-01-01T00:00:00Z", text = "Retrasos en L1")
        )
        val inc = dto.toIncidencia()

        assertThat(inc.active).isTrue()
        assertThat(inc.stopped).isFalse()
        assertThat(inc.delayed).isTrue()
        assertThat(inc.affectedLines).containsExactly("L1", "L4")
        assertThat(inc.incidentTypes).containsExactly("Retrasos")
        assertThat(inc.text).isEqualTo("Retrasos en L1")
        assertThat(inc.startTimestamp).isEqualTo("2026-01-01T00:00:00Z")
    }

    @Test
    fun `incidenciaV2Dto start text blank falls back to latest update`() {
        val dto = IncidenciaV2Dto(
            active = true,
            start = IncidenciaEventDto(text = ""),
            updates = listOf(
                IncidenciaEventDto(text = "First update"),
                IncidenciaEventDto(text = "Latest update")
            )
        )
        assertThat(dto.toIncidencia().text).isEqualTo("Latest update")
    }

    @Test
    fun `incidenciaV2Dto start null and no updates gives empty text`() {
        val dto = IncidenciaV2Dto(active = true, start = null, updates = emptyList())
        assertThat(dto.toIncidencia().text).isEmpty()
    }

    @Test
    fun `incidenciaV2Dto ai_classification null maps to null domain field`() {
        val dto = IncidenciaV2Dto(active = true, aiClassification = null)
        assertThat(dto.toIncidencia().aiClassification).isNull()
    }

    @Test
    fun `incidenciaV2Dto ai_classification present maps for forward compatibility`() {
        val dto = IncidenciaV2Dto(
            active = true,
            aiClassification = AiClassificationDto(
                isIncident = true,
                severity = 3,
                severityText = "High",
                keywords = listOf("delay")
            )
        )
        val ai = dto.toIncidencia().aiClassification
        assertThat(ai).isNotNull()
        assertThat(ai!!.isIncident).isTrue()
        assertThat(ai.severity).isEqualTo(3)
        assertThat(ai.severityText).isEqualTo("High")
        assertThat(ai.keywords).containsExactly("delay")
    }

    @Test
    fun `incidenciasV2ResponseDto toIncidencias maps all entries`() {
        val response = IncidenciasV2ResponseDto(
            data = IncidenciasV2DataDto(
                byIncidents = listOf(
                    IncidenciaV2Dto(active = true, affectedLines = listOf("L1")),
                    IncidenciaV2Dto(active = true, affectedLines = listOf("L3"))
                )
            )
        )
        val list = response.toIncidencias()
        assertThat(list).hasSize(2)
        assertThat(list[0].affectedLines).containsExactly("L1")
        assertThat(list[1].affectedLines).containsExactly("L3")
    }

    // ─── IncidenciaParseDto → Incidencia ──────────────────────────────────

    @Test
    fun `incidenciaParseDto maps to domain Incidencia with ES content`() {
        val dto = IncidenciaParseDto(
            lineaFgv = "L3",
            langs = IncidenciaParseLangsDto(
                es = IncidenciaParseLangContentDto(
                    titulo = "Retrasos",
                    descripcion = "Servicio con retrasos en línea 3"
                )
            )
        )
        val inc = dto.toIncidencia()

        assertThat(inc.active).isTrue()   // parse defaults to active
        assertThat(inc.stopped).isFalse() // parse format doesn't distinguish
        assertThat(inc.delayed).isFalse()
        assertThat(inc.affectedLines).containsExactly("L3")
        assertThat(inc.text).isEqualTo("Retrasos: Servicio con retrasos en línea 3")
    }

    @Test
    fun `incidenciaParseDto null langs gives empty text but preserves lineaFgv`() {
        val dto = IncidenciaParseDto(lineaFgv = "L1", langs = null)
        val inc = dto.toIncidencia()
        assertThat(inc.text).isEmpty()
        assertThat(inc.affectedLines).containsExactly("L1")
    }

    @Test
    fun `incidenciaParseDto null lineaFgv gives empty affected lines`() {
        val dto = IncidenciaParseDto(lineaFgv = null)
        assertThat(dto.toIncidencia().affectedLines).isEmpty()
    }

    @Test
    fun `incidenciaParseDto ES titulo only without descripcion`() {
        val dto = IncidenciaParseDto(
            lineaFgv = "L5",
            langs = IncidenciaParseLangsDto(
                es = IncidenciaParseLangContentDto(titulo = "Solo título", descripcion = null)
            )
        )
        val inc = dto.toIncidencia()
        // Only the title should appear, no trailing ": "
        assertThat(inc.text).isEqualTo("Solo título")
    }

    @Test
    fun `incidenciasParseResponseDto toIncidencias maps all entries`() {
        val response = IncidenciasParseResponseDto(
            incidenciasAlexbadi = listOf(
                IncidenciaParseDto(lineaFgv = "L1"),
                IncidenciaParseDto(lineaFgv = "L3")
            )
        )
        val list = response.toIncidencias()
        assertThat(list).hasSize(2)
        assertThat(list[0].affectedLines).containsExactly("L1")
        assertThat(list[1].affectedLines).containsExactly("L3")
    }

    // ─── EstadoParadaDto gate logic ───────────────────────────────────────

    @Test
    fun `estadoParadaDto station closed has abierta false and no parada`() {
        val jsonStr = """{"abierta": false, "estado": "Cerrada", "predicciones_count": 0}"""
        val dto = json.decodeFromString(EstadoParadaDto.serializer(), jsonStr)
        assertThat(dto.abierta).isFalse()
        assertThat(dto.prediccionesCount).isEqualTo(0)
        assertThat(dto.parada).isNull()
    }

    @Test
    fun `estadoParadaDto station open has predictions and parada data`() {
        val jsonStr = """
            {
                "abierta": true,
                "estado": "OK",
                "id_parada": "20",
                "parada": {
                    "id": "20",
                    "nombre": "Colón",
                    "lineas": ["3", "5", "9"],
                    "zonas": ["A"]
                },
                "predicciones_count": 7
            }
        """.trimIndent()
        val dto = json.decodeFromString(EstadoParadaDto.serializer(), jsonStr)
        assertThat(dto.abierta).isTrue()
        assertThat(dto.prediccionesCount).isEqualTo(7)
        assertThat(dto.parada?.nombre).isEqualTo("Colón")
        assertThat(dto.parada?.lineas).containsExactly("3", "5", "9")
    }

    @Test
    fun `estadoParadaDto default values are safe for closed-station case`() {
        val dto = EstadoParadaDto()
        assertThat(dto.abierta).isFalse()
        assertThat(dto.prediccionesCount).isEqualTo(0)
        assertThat(dto.parada).isNull()
        assertThat(dto.estado).isEmpty()
    }
}
