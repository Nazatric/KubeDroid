package ai.kubedroid.feature.onboarding

/**
 * Pure onboarding state machine: decides which cards are blocking, what the
 * primary action of each card is, and when Continue unlocks. No Android
 * types in here so it can be unit tested on the JVM.
 */
object OnboardingGate {

    val required: Set<PermissionKind> = setOf(
        PermissionKind.NOTIFICATIONS,
        PermissionKind.BATTERY_OPTIMIZATION,
    )

    fun isRequired(kind: PermissionKind): Boolean = kind in required

    /** Required permissions that are not granted yet, in display order. */
    fun missingRequired(states: Map<PermissionKind, Grant>): List<PermissionKind> =
        listOf(PermissionKind.NOTIFICATIONS, PermissionKind.BATTERY_OPTIMIZATION)
            .filter { states[it] != Grant.GRANTED }

    fun canContinue(states: Map<PermissionKind, Grant>): Boolean =
        missingRequired(states).isEmpty()

    /** What the card's primary button should do right now. */
    fun primaryAction(kind: PermissionKind, grant: Grant): CardAction = when (grant) {
        Grant.GRANTED -> CardAction.NONE
        Grant.PENDING -> CardAction.REQUEST
        Grant.DENIED -> CardAction.OPEN_SETTINGS
    }

    /** Short status line shown next to the state glyph. */
    fun statusTextKey(kind: PermissionKind, grant: Grant): StatusKey = when (grant) {
        Grant.GRANTED -> StatusKey.GRANTED
        Grant.PENDING -> if (isRequired(kind)) StatusKey.REQUIRED else StatusKey.OPTIONAL
        Grant.DENIED -> StatusKey.DENIED
    }

    /** Human label used in "Missing: …" sentences. */
    fun labelOf(kind: PermissionKind): String = when (kind) {
        PermissionKind.NOTIFICATIONS -> "status notifications"
        PermissionKind.BATTERY_OPTIMIZATION -> "battery exemption"
        PermissionKind.OVERLAY -> "floating preview"
    }
}

enum class CardAction { NONE, REQUEST, OPEN_SETTINGS }

enum class StatusKey { GRANTED, REQUIRED, OPTIONAL, DENIED }
