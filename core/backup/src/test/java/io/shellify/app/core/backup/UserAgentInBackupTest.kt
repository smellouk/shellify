package io.shellify.app.core.backup

import io.shellify.app.domain.model.UserAgentMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserAgentInBackupTest {

    @Test
    fun `every choice survives a backup`() {
        UserAgentMode.entries.forEach { assertEquals(it, userAgentFromBackup(it.toBackup())) }
    }

    @Test
    fun `the old default in an older backup is no choice`() = assertNull(userAgentFromBackup("CHROME_MOBILE"))

    @Test
    fun `a missing or unknown value is no choice`() {
        assertNull(userAgentFromBackup(""))
        assertNull(userAgentFromBackup("NETSCAPE"))
    }
}
