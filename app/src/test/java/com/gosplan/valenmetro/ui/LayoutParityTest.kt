package com.gosplan.valenmetro.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

/**
 * Tests that layout variants (portrait/landscape) declare the same view IDs.
 *
 * This catches a class of bugs where a feature is added to one orientation
 * but not the other, causing crashes on rotation (e.g., findViewById returning
 * null for a lateinit non-null property).
 *
 * The test compares `layout/` vs `layout-land/` for all layout files that exist
 * in both directories.
 */
class LayoutParityTest {

    /**
     * Extracts all `android:id="@+id/xxx"` values from an XML file.
     */
    private fun extractIds(file: File): Set<String> {
        val content = file.readText()
        val idPattern = Regex("""android:id="@\+id/(\w+)"""")
        return idPattern.findAll(content).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun `portrait and landscape layouts declare the same view IDs`() {
        // Resolve the layout directories relative to the test classpath.
        // In Gradle, src/main/res is accessible via the project's resource path.
        val resDir = File("src/main/res")
        val layoutDir = File(resDir, "layout")
        val layoutLandDir = File(resDir, "layout-land")

        assertThat(layoutDir.exists()).isTrue()
        assertThat(layoutLandDir.exists()).isTrue()

        // Find all layout files that exist in both directories
        val portraitFiles = layoutDir.listFiles()?.filter { it.extension == "xml" } ?: emptyList()
        val landFiles = layoutLandDir.listFiles()?.filter { it.extension == "xml" } ?: emptyList()

        val portraitNames = portraitFiles.map { it.name }.toSet()
        val landNames = landFiles.map { it.name }.toSet()

        val commonFiles = portraitNames.intersect(landNames)
        assertThat(commonFiles).isNotEmpty()

        // For each common file, compare IDs
        val mismatches = mutableListOf<String>()
        for (fileName in commonFiles) {
            val portraitFile = File(layoutDir, fileName)
            val landFile = File(layoutLandDir, fileName)

            val portraitIds = extractIds(portraitFile)
            val landIds = extractIds(landFile)

            val onlyInPortrait = portraitIds - landIds
            val onlyInLand = landIds - portraitIds

            if (onlyInPortrait.isNotEmpty() || onlyInLand.isNotEmpty()) {
                mismatches.add(
                    buildString {
                        appendLine("$fileName:")
                        if (onlyInPortrait.isNotEmpty()) {
                            appendLine("  - IDs solo en portrait: ${onlyInPortrait.joinToString(", ")}")
                        }
                        if (onlyInLand.isNotEmpty()) {
                            appendLine("  - IDs solo en land: ${onlyInLand.joinToString(", ")}")
                        }
                    }
                )
            }
        }

        com.google.common.truth.Truth.assertWithMessage(
            "Layout variants have different IDs (this causes crashes on rotation):\n${mismatches.joinToString("\n")}"
        ).that(mismatches).isEmpty()
    }
}
