package app.sideline.radio.data.scores

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The element at [path] inside this one, or null when there is none. */
internal fun JsonElement.at(path: List<String>): JsonElement? = path.fold<String, JsonElement?>(this) { element, step ->
    when (element) {
        is JsonObject -> element[step]
        is JsonArray -> step.toIntOrNull()?.let(element::getOrNull)
        null, is JsonPrimitive -> null
    }
}

/** This element after [op] with [value] at [path], or null when [path] does not lead where [op] can act. */
internal fun JsonElement.patched(op: PatchKind, path: List<String>, value: JsonElement): JsonElement? {
    val step = path.first()
    val rest = path.drop(1)
    return when (this) {
        is JsonObject -> if (rest.isEmpty()) memberPatched(op, step, value) else childPatched(step, rest, op, value)

        is JsonArray -> if (rest.isEmpty()) elementPatched(op, step, value) else childPatched(step, rest, op, value)

        // A primitive (null among them) holds nothing.
        is JsonPrimitive -> null
    }
}

/** This object with the member [key] patched by [op] at [rest] inside it, or null when it holds none there. */
private fun JsonObject.childPatched(key: String, rest: List<String>, op: PatchKind, value: JsonElement): JsonObject? = get(key)?.patched(op, rest, value)?.let { changed -> JsonObject(this + (key to changed)) }

/** This array with the element at the index [step] patched by [op] at [rest] inside it, or null when it holds none there. */
private fun JsonArray.childPatched(step: String, rest: List<String>, op: PatchKind, value: JsonElement): JsonArray? {
    val index = step.toIntOrNull()?.takeIf { it in indices } ?: return null
    val changed = get(index).patched(op, rest, value) ?: return null
    return JsonArray(toMutableList().apply { set(index, changed) })
}

private fun JsonObject.memberPatched(op: PatchKind, key: String, value: JsonElement): JsonObject? = when {
    // Adds the member, or replaces the one there.
    op == PatchKind.Add || (op == PatchKind.Replace && key in this) -> JsonObject(this + (key to value))

    op == PatchKind.Remove && key in this -> JsonObject(this - key)

    else -> null
}

private fun JsonArray.elementPatched(op: PatchKind, step: String, value: JsonElement): JsonArray? {
    // "-" is past the last element, where "add" appends.
    val index = if (step == "-") size else step.toIntOrNull()
    return when {
        index == null -> null
        op == PatchKind.Add && index in 0..size -> JsonArray(toMutableList().apply { add(index, value) })
        op == PatchKind.Replace && index in indices -> JsonArray(toMutableList().apply { set(index, value) })
        op == PatchKind.Remove && index in indices -> JsonArray(toMutableList().apply { removeAt(index) })
        else -> null
    }
}
