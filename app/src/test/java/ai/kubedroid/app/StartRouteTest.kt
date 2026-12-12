package ai.kubedroid.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Device A5: the app forced Permissions -> Continue -> Pre-flight on
 * every launch even when everything was already granted. The initial
 * route must skip straight to Workspace once permissions are granted and
 * the sandbox is bootstrapped.
 */
class StartRouteTest {

    @Test
    fun `missing permissions always start at onboarding`() {
        assertEquals(Route.ONBOARDING, computeStartRoute(permissionsGranted = false, bootstrapped = false))
        assertEquals(Route.ONBOARDING, computeStartRoute(permissionsGranted = false, bootstrapped = true))
    }

    @Test
    fun `granted permissions with incomplete bootstrap start at bootstrap`() {
        assertEquals(Route.BOOTSTRAP, computeStartRoute(permissionsGranted = true, bootstrapped = false))
    }

    @Test
    fun `granted permissions and bootstrapped sandbox land straight in workspace`() {
        assertEquals(Route.WORKSPACE, computeStartRoute(permissionsGranted = true, bootstrapped = true))
    }
}
