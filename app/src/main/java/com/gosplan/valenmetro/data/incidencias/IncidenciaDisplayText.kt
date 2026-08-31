package com.gosplan.valenmetro.data.incidencias

import com.gosplan.valenmetro.model.Incidencia

/**
 * Builds the single-line display text rendered inside an incidencia [android.widget.TextView].
 *
 * This is a pure function extracted from `MainActivity.createIncidenciaTextView`
 * so the rendering contract (prefix + lines + types-or-text fallback) can be
 * verified on the JVM without an Android device.
 *
 * Format:
 * ```
 * <prefix>[ <affectedLines>][ \u2014 <TYPES | text>]
 * ```
 *
 * The suffix after the em dash prefers [Incidencia.incidentTypes] (uppercased)
 * and falls back to [Incidencia.text] only when no types are present. When both
 * are present the types win and the text is suppressed, keeping the label short.
 *
 * @param prefix     Already-resolved label such as "AVISO" (caller resolves the
 *                   Android string resource).
 * @param incidencia The incident whose label is being built.
 */
fun buildIncidenciaDisplayText(prefix: String, incidencia: Incidencia): String {
    val linesLabel = incidencia.affectedLines.joinToString(" ")
    val typesLabel = incidencia.incidentTypes.joinToString(", ").uppercase()
    return buildString {
        append(prefix)
        if (linesLabel.isNotEmpty()) append(" ").append(linesLabel)
        when {
            typesLabel.isNotEmpty()      -> append(" \u2014 ").append(typesLabel)
            incidencia.text.isNotBlank() -> append(" \u2014 ").append(incidencia.text.trim())
        }
    }
}
