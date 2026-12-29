package io.shellify.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DatabaseDumpTest {

    @Test
    fun `plain text is quoted`() {
        assertEquals("'it''s'", DatabaseDump.literal("it's"))
        assertEquals("NULL", DatabaseDump.literal(null))
    }

    @Test
    fun `text with line breaks stays on one line`() {
        val literal = DatabaseDump.literal("a\nb\r\nc")
        assertFalse(literal.contains('\n'))
        assertFalse(literal.contains('\r'))
        assertEquals("replace(replace('a~br.nb~br.r~br.nc','~br.n',char(10)),'~br.r',char(13))", literal)
    }

    @Test
    fun `the marker never occurs in the text itself`() {
        assertEquals("replace(replace('~br.n~br~.n','~br~.n',char(10)),'~br~.r',char(13))", DatabaseDump.literal("~br.n\n"))
    }

    @Test
    fun `an older backup with a line break or a semicolon in a value is split correctly`() {
        val sql = "INSERT 'a;\nb''c;';\nINSERT 'd';\n"
        assertEquals(listOf("INSERT 'a;\nb''c;'", "INSERT 'd'"), DatabaseDump.statements(sql).toList())
    }
}
