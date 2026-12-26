package org.hydrogenoid.desktop

import org.hydrogenoid.core.HydrogenoidVersion
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** « --version » dit de quel commit vient le programme : c'est ce qui permet de comparer une copie installée à GitHub. */
class VersionTest {
    @AfterTest
    fun forget() {
        HydrogenoidVersion.commit = ""
    }

    private fun printedVersion(): String {
        val before = System.out
        val out = ByteArrayOutputStream()
        System.setOut(PrintStream(out, true, "UTF-8"))
        try {
            assertEquals(0, Cli.run(arrayOf("--version")))
        } finally {
            System.setOut(before)
        }
        return out.toString("UTF-8").trim()
    }

    @Test
    fun theVersionNamesItsCommit() {
        assertEquals("Hydrogenoid ${HydrogenoidVersion.NAME}", printedVersion(), "commit inconnu")
        HydrogenoidVersion.commit = "f8d3da2"
        assertEquals("Hydrogenoid ${HydrogenoidVersion.NAME} (f8d3da2)", printedVersion())
    }

    @Test
    fun theBuildWritesTheCommit() {
        // Vide seulement sans git : archive des sources, ou programme « git » absent.
        val commit = builtCommit()
        assertTrue(commit.isEmpty() || Regex("[0-9a-f]{7,40}(\\+local)?").matches(commit), "« $commit »")
    }
}
