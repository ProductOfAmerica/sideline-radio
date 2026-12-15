package app.sideline.radio.rules

/** Thrown by a state machine for an event its current state does not allow. */
fun invalidTransition(state: Any, event: Any): Nothing = error("${nameOf(event)} is not valid in ${nameOf(state)}")

private fun nameOf(value: Any): String = if (value is Enum<*>) "${value.javaClass.simpleName}.${value.name}" else value.javaClass.name.substringAfterLast('.')
