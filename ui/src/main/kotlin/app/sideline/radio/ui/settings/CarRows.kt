package app.sideline.radio.ui.settings

/** One "Open drive mode when connected to [name]" row under Settings' "Drive mode" row; [isCar] is its switch. */
internal data class CarRow(val name: String, val isCar: Boolean)

/**
 * The rows under "Drive mode": the marked [car] first and always on, whether or not it is in [connected], then each
 * other connected Bluetooth output, off, by name so a reconnect does not reorder them. Empty when nothing is marked
 * and nothing is connected, where the page says how to get a row instead.
 */
internal fun carRows(car: String?, connected: Set<String>): List<CarRow> =
    listOfNotNull(car?.let { CarRow(it, isCar = true) }) + (connected - setOfNotNull(car)).sorted().map { CarRow(it, isCar = false) }
