package ai.kubedroid.feature.settings

/**
 * Settings sub-route navigation (device report PART 2: "kill the single
 * scroll wall"). Pure state — unit-tested without Compose: the hub opens
 * exactly one dedicated page, Back always returns to the hub, and the
 * hub itself is the root (Back there is handled by the caller to close
 * Settings entirely).
 */
enum class SettingsRoute {
    HUB,
    APPEARANCE,
    PROVIDERS,
    /** P1.6-b4: dedicated per-provider auth page (login + API key). */
    PROVIDER_AUTH,
    EXTENSIONS,
    SANDBOX,
    APKS,
    ABOUT,
}

data class SettingsNavState(val route: SettingsRoute = SettingsRoute.HUB) {

    /** Opens [target] from the hub; ignores nested pushes. */
    fun open(target: SettingsRoute): SettingsNavState =
        if (route == SettingsRoute.HUB && target != SettingsRoute.HUB) {
            copy(route = target)
        } else {
            this
        }

    /** Back from a sub-page returns to the hub; from the hub it is a no-op. */
    fun back(): SettingsNavState =
        if (route == SettingsRoute.HUB) this else SettingsNavState(SettingsRoute.HUB)

    val onSubPage: Boolean get() = route != SettingsRoute.HUB
}
