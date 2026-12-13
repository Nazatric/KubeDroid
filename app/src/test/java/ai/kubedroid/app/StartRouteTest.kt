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

    // Device 00:00–00:03: COMPLETE bootstrap without a persisted engine
    // evaluated bootstrapped=false, so every cold launch fell into
    // BOOTSTRAP → onDone → PREFLIGHT ("Enter workspace" tap required).
    @Test
    fun `complete phase without engine still counts as bootstrapped`() {
        assertEquals(true, bootstrappedFrom(enginePresent = false, phaseComplete = true))
        assertEquals(
            Route.WORKSPACE,
            computeStartRoute(
                permissionsGranted = true,
                bootstrapped = bootstrappedFrom(enginePresent = false, phaseComplete = true),
            ),
        )
    }

    @Test
    fun `engine alone counts as bootstrapped`() {
        assertEquals(true, bootstrappedFrom(enginePresent = true, phaseComplete = false))
    }

    @Test
    fun `neither engine nor complete phase keeps the bootstrap route`() {
        assertEquals(false, bootstrappedFrom(enginePresent = false, phaseComplete = false))
        assertEquals(
            Route.BOOTSTRAP,
            computeStartRoute(
                permissionsGranted = true,
                bootstrapped = bootstrappedFrom(enginePresent = false, phaseComplete = false),
            ),
        )
    }
}
