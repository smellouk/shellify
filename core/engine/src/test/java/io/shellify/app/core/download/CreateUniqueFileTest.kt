package io.shellify.app.core.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CreateUniqueFileTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `existing files are never overwritten`() {
        val names = List(3) { createUniqueFile(temp.root, "report.pdf").name }
        assertEquals(listOf("report.pdf", "report (1).pdf", "report (2).pdf"), names)
    }

    @Test
    fun `name without extension and missing folder work`() {
        val folder = File(temp.root, "Download")
        assertEquals(listOf("LICENSE", "LICENSE (1)"), List(2) { createUniqueFile(folder, "LICENSE").name })
    }
}
