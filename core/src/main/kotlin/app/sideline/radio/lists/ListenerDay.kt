package app.sideline.radio.lists

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The day it is where the listener is: its [date], in their [zone]. A list holds the one it was made at, and its rows
 * write their days, starts and dates from it. In this package, which ui/stability_config.conf lists, so that Compose
 * compares it by equals: a row given one made again with its list is not composed again.
 */
data class ListenerDay(val date: LocalDate, val zone: TimeZone) {
    /** The day it is at [now] in [zone]. */
    constructor(now: Instant, zone: TimeZone) : this(now.toLocalDateTime(zone).date, zone)
}
