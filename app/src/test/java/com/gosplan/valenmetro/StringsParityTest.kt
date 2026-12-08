package com.gosplan.valenmetro

import com.google.common.truth.Truth.assertWithMessage
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

/**
 * Structural guard for the bilingual contract: every string declared in
 * `values/strings.xml` (Spanish, the default) must also exist in
 * `values-ca/strings.xml` (Valencian) and vice versa.
 *
 * The in-app language switch delivers both files inside the base module
 * (language splits are disabled on purpose in app/build.gradle.kts), so a
 * missing key silently falls back to Spanish for Valencian users instead of
 * failing loudly. This test is the loud failure.
 *
 * Same file-based pattern as LayoutParityTest: Gradle runs unit tests with
 * the module directory as working directory.
 */
class StringsParityTest {

    private fun extractNames(file: File): Set<String> {
        val content = file.readText()
        val pattern = Regex("""<string name="([^"]+)"""")
        return pattern.findAll(content).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun `spanish and valencian string files declare the same keys`() {
        val esFile = File("src/main/res/values/strings.xml")
        val caFile = File("src/main/res/values-ca/strings.xml")

        assertThat(esFile.exists()).isTrue()
        assertThat(caFile.exists()).isTrue()

        val esNames = extractNames(esFile)
        val caNames = extractNames(caFile)

        val onlyInEs = esNames - caNames
        val onlyInCa = caNames - esNames

        assertWithMessage(
            "Bilingual parity broken — Valencian users would silently see " +
                "Spanish for the keys below:\n" +
                "only in values/: ${onlyInEs.joinToString(", ")}\n" +
                "only in values-ca/: ${onlyInCa.joinToString(", ")}"
        ).that(onlyInEs + onlyInCa).isEmpty()

        // Sanity: the corpus is non-trivial and the counts match exactly.
        assertThat(esNames).isNotEmpty()
        assertThat(caNames).hasSize(esNames.size)
    }
}
