package app.sideline.radio.playback

/** Where [PlayerConnection]'s link to the playback service stands. */
internal enum class ControllerLink {
    /** The activity is stopped. Commands are dropped. */
    Released,

    /** A controller is connecting or connected. */
    Open,

    /** The service went away while the activity was started. The next command opens a new controller. */
    Lost,
}

internal enum class LinkEvent {
    /** The activity started. */
    Connect,

    /** The activity stopped. */
    Release,

    /** Media3 reported that the controller is disconnected. */
    Disconnected,

    /** A screen issued a playback command. */
    Command,
}

/**
 * Every transition of the link. Pure: [PlayerConnection] opens or releases the controller when
 * the result differs from the state it had.
 */
internal fun ControllerLink.after(event: LinkEvent): ControllerLink = when (this) {
    ControllerLink.Released -> when (event) {
        LinkEvent.Connect -> ControllerLink.Open

        // Media3 reports our own release as a disconnect, after the link is already Released.
        LinkEvent.Release, LinkEvent.Disconnected, LinkEvent.Command -> ControllerLink.Released
    }

    ControllerLink.Open -> when (event) {
        LinkEvent.Connect, LinkEvent.Command -> ControllerLink.Open
        LinkEvent.Release -> ControllerLink.Released
        LinkEvent.Disconnected -> ControllerLink.Lost
    }

    ControllerLink.Lost -> when (event) {
        LinkEvent.Connect, LinkEvent.Command -> ControllerLink.Open
        LinkEvent.Release -> ControllerLink.Released
        LinkEvent.Disconnected -> error("Disconnected is not valid while Lost: there is no controller to disconnect")
    }
}
