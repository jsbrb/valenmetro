package com.gosplan.valenmetro.data.incidencias

import android.content.Context
import android.util.Log
import com.gosplan.valenmetro.model.Incidencia
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Appends every incident and its classification decision to an audit file.
 *
 * ## Why this exists
 *
 * The `/incidencias/parse` fallback endpoint destroys all structured metadata
 * (no `ai_classification`, no timestamps — see `network/dto/IncidenciasParseDto.kt`),
 * which makes misclassifications hard to
 * diagnose from the UI alone. This logger records the raw incident fields and
 * the exact classification decision so a developer (or the user, on request)
 * can inspect what the classifier saw and why it hid/showed an incident.
 *
 * ## Output
 *
 * Writes to app-specific external storage —
 * `context.getExternalFilesDir(null)/incident_audit.log` (resolved to
 * `/Android/data/com.gosplan.valenmetro/files/incident_audit.log`). This
 * directory requires NO runtime permissions and is cleared on uninstall.
 * The file is append-only: every refresh adds lines.
 *
 * Each entry is one grep-friendly line, e.g.:
 * ```
 * 2026-07-25T17:06:19 | source=PARSE | lines=[L1] | types=[] | stopped=false delayed=false | isIncident=null | decision=HIDDEN_N4_TEXT | text=Alerta per calor de nivell groc en el litoral norte
 * ```
 *
 * ## Failure handling
 *
 * I/O failures are swallowed and reported to Logcat (tag `IncidentAudit`).
 * Auditing is observability-only — it MUST NEVER crash the app or block the
 * incidencias refresh.
 */
interface IncidentAuditLogger {

    /**
     * Records one incident alongside its classification decision.
     *
     * @param incidencia The raw, pre-classification incident.
     * @param decision   The stable decision code from [classifyDetailed]
     *                   (e.g. `"HIDDEN_N4_TEXT"`, `"GLOBAL_BANNER"`).
     * @param endpoint   The source endpoint that produced the incident
     *                   (`"V2"`, `"PARSE"`), or null if unknown/cached.
     */
    fun log(incidencia: Incidencia, decision: String, endpoint: String?)
}

/**
 * No-op [IncidentAuditLogger]. Used as the default when the feature is off or
 * in unit tests that do not care about auditing.
 */
object NoopIncidentAuditLogger : IncidentAuditLogger {
    override fun log(incidencia: Incidencia, decision: String, endpoint: String?) {
        // Intentionally empty.
    }
}

/**
 * File-backed [IncidentAuditLogger] implementation.
 *
 * @param context  Any Android context; the application context is extracted to
 *                 avoid leaking activity references.
 * @param fileName Name of the audit file inside the external files dir.
 */
class FileIncidentAuditLogger(
    context: Context,
    private val fileName: String = DEFAULT_FILE_NAME
) : IncidentAuditLogger {

    private val appContext = context.applicationContext

    /** Monitor held around every append so concurrent refreshes serialize. */
    private val lock = Any()

    override fun log(incidencia: Incidencia, decision: String, endpoint: String?) {
        val entry = formatEntry(incidencia, decision, endpoint)
        // getExternalFilesDir can theoretically return null on exhausted
        // storage; in that case there is nowhere to write — log and give up.
        val dir = try {
            appContext.getExternalFilesDir(null)
        } catch (e: Exception) {
            Log.w(TAG, "Could not resolve external files dir", e)
            null
        } ?: return

        val file = File(dir, fileName)

        synchronized(lock) {
            try {
                file.appendText(entry + System.lineSeparator(), Charsets.UTF_8)
            } catch (e: IOException) {
                Log.w(TAG, "Failed to write incident audit entry", e)
            } catch (e: Exception) {
                // Defensive: never let auditing escape into the caller.
                Log.w(TAG, "Unexpected error writing incident audit entry", e)
            }
        }
    }

    private fun formatEntry(
        incidencia: Incidencia,
        decision: String,
        endpoint: String?
    ): String {
        val timestamp = LocalDateTime.now().format(TIMESTAMP_FORMAT)
        val lines = incidencia.affectedLines.joinToString(",", "[", "]")
        val types = incidencia.incidentTypes.joinToString(",", "[", "]")
        val isIncident = incidencia.aiClassification?.isIncident?.toString() ?: "null"
        val source = endpoint ?: "unknown"
        val preview = incidencia.text.take(MAX_TEXT_PREVIEW).replace('\n', ' ')

        return "$timestamp | source=$source | lines=$lines | types=$types | " +
            "stopped=${incidencia.stopped} delayed=${incidencia.delayed} | " +
            "isIncident=$isIncident | decision=$decision | text=$preview"
    }

    private companion object {
        private const val TAG = "IncidentAudit"
        private const val DEFAULT_FILE_NAME = "incident_audit.log"
        private const val MAX_TEXT_PREVIEW = 80

        /** Local ISO-8601 timestamp without fractional seconds, e.g. 2026-07-25T17:06:19. */
        private val TIMESTAMP_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
    }
}
