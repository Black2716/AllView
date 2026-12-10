package com.yg.moduread

import com.yg.moduread.ui.StartupOpenPolicy
import com.yg.moduread.ui.startupOpenPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupOpenPolicyTest {

    @Test
    fun normalColdStartShowsHomeInsteadOfRestoringPersistedSession() {
        assertEquals(StartupOpenPolicy.HOME, startupOpenPolicy(hasExplicitExternalUri = false))
    }

    @Test
    fun explicitExternalOpenTakesPrecedenceAtStartup() {
        assertEquals(StartupOpenPolicy.OPEN_EXTERNAL, startupOpenPolicy(hasExplicitExternalUri = true))
    }
}
