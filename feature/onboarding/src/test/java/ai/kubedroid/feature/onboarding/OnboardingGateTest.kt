package ai.kubedroid.feature.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingGateTest {

    private fun states(
        notifications: Grant = Grant.PENDING,
        battery: Grant = Grant.PENDING,
        overlay: Grant = Grant.PENDING,
    ) = mapOf(
        PermissionKind.NOTIFICATIONS to notifications,
        PermissionKind.BATTERY_OPTIMIZATION to battery,
        PermissionKind.OVERLAY to overlay,
    )

    @Test
    fun missingRequired_listsBlockingPermissionsInOrder() {
        assertEquals(
            listOf(PermissionKind.NOTIFICATIONS, PermissionKind.BATTERY_OPTIMIZATION),
            OnboardingGate.missingRequired(states()),
        )
        assertEquals(
            listOf(PermissionKind.BATTERY_OPTIMIZATION),
            OnboardingGate.missingRequired(states(notifications = Grant.GRANTED)),
        )
        assertEquals(
            emptyList<PermissionKind>(),
            OnboardingGate.missingRequired(
                states(notifications = Grant.GRANTED, battery = Grant.GRANTED),
            ),
        )
    }

    @Test
    fun overlayIsNeverBlocking() {
        val granted = states(
            notifications = Grant.GRANTED,
            battery = Grant.GRANTED,
            overlay = Grant.PENDING,
        )
        assertTrue(OnboardingGate.canContinue(granted))
        assertFalse(OnboardingGate.isRequired(PermissionKind.OVERLAY))
    }

    @Test
    fun canContinue_requiresBothRequiredPermissions() {
        assertFalse(OnboardingGate.canContinue(states()))
        assertFalse(
            OnboardingGate.canContinue(states(notifications = Grant.GRANTED)),
        )
        assertTrue(
            OnboardingGate.canContinue(
                states(notifications = Grant.GRANTED, battery = Grant.GRANTED),
            ),
        )
    }

    @Test
    fun primaryAction_followsTheGrantState() {
        assertEquals(CardAction.NONE, OnboardingGate.primaryAction(PermissionKind.NOTIFICATIONS, Grant.GRANTED))
        assertEquals(CardAction.REQUEST, OnboardingGate.primaryAction(PermissionKind.NOTIFICATIONS, Grant.PENDING))
        assertEquals(CardAction.OPEN_SETTINGS, OnboardingGate.primaryAction(PermissionKind.NOTIFICATIONS, Grant.DENIED))
        // Battery never shows "Allow" once granted, and a denial there still
        // routes to settings because the dialog will not be shown again.
        assertEquals(CardAction.REQUEST, OnboardingGate.primaryAction(PermissionKind.BATTERY_OPTIMIZATION, Grant.PENDING))
    }

    @Test
    fun statusTextKey_distinguishesRequiredFromOptional() {
        assertEquals(StatusKey.REQUIRED, OnboardingGate.statusTextKey(PermissionKind.NOTIFICATIONS, Grant.PENDING))
        assertEquals(StatusKey.OPTIONAL, OnboardingGate.statusTextKey(PermissionKind.OVERLAY, Grant.PENDING))
        assertEquals(StatusKey.GRANTED, OnboardingGate.statusTextKey(PermissionKind.OVERLAY, Grant.GRANTED))
        assertEquals(StatusKey.DENIED, OnboardingGate.statusTextKey(PermissionKind.NOTIFICATIONS, Grant.DENIED))
    }

    @Test
    fun labels_areHumanReadable() {
        for (kind in PermissionKind.entries) {
            val label = OnboardingGate.labelOf(kind)
            assertTrue("label for $kind must not be blank", label.isNotBlank())
        }
    }
}
