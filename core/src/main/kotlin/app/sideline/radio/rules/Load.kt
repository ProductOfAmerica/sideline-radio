package app.sideline.radio.rules

import app.sideline.radio.data.api.UnreadableResponse
import java.io.IOException
import java.net.UnknownHostException

/**
 * What a screen has of data it fetches: none yet, all of it, or a failure to show. Once it has
 * the data, a failed request keeps it; see [next].
 */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Loaded<T>(val value: T, val lastRefresh: LastRefresh) : Load<T>
    data class Failed(val reason: String) : Load<Nothing>
}

/** How the newest finished request for a list already on screen ended. */
enum class LastRefresh {
    /** It answered, or none has finished yet: a saved list's request may still be under way. */
    Ok,

    /** It failed. The list stays as it was and may be out of date. */
    Failed,
}

/** Whether the newest finished request left this list without what it asked for: nothing to show, or a list that may be out of date. */
val Load<*>.couldNotLoad: Boolean
    get() = when (this) {
        Load.Loading -> false
        is Load.Loaded -> lastRefresh == LastRefresh.Failed
        is Load.Failed -> true
    }

/**
 * Whether a list that [missed] its answer is owed one more try: the network has come back since it was last asked for,
 * which was [askedAt] of its [returns].
 */
fun owedRetry(missed: Boolean, askedAt: Int, returns: Int): Boolean = missed && returns > askedAt

/** What changes a [Load]. */
sealed interface LoadEvent<out T> {
    /** The copy kept on this device, shown while the request runs. */
    data class Saved<T>(val value: T) : LoadEvent<T>
    data class Arrived<T>(val value: T) : LoadEvent<T>
    data class LoadFailed(val reason: String) : LoadEvent<Nothing>
}

fun <T> Load<T>.next(event: LoadEvent<T>): Load<T> = when (this) {
    Load.Loading -> when (event) {
        is LoadEvent.Saved -> Load.Loaded(event.value, LastRefresh.Ok)
        is LoadEvent.Arrived -> Load.Loaded(event.value, LastRefresh.Ok)
        is LoadEvent.LoadFailed -> Load.Failed(event.reason)
    }

    is Load.Loaded -> when (event) {
        // A saved copy only stands in before the first answer.
        is LoadEvent.Saved -> invalidTransition(this, event)

        is LoadEvent.Arrived -> Load.Loaded(event.value, LastRefresh.Ok)

        is LoadEvent.LoadFailed -> copy(lastRefresh = LastRefresh.Failed)
    }

    is Load.Failed -> when (event) {
        is LoadEvent.Saved -> invalidTransition(this, event)
        is LoadEvent.Arrived -> Load.Loaded(event.value, LastRefresh.Ok)
        is LoadEvent.LoadFailed -> Load.Failed(event.reason)
    }
}

/** What a request's failure is, as far as the listener is told. */
enum class RequestFailure {
    /** No name lookup worked: the phone is offline, or its network reaches nothing. */
    NoConnection,

    /** The service did not answer in time, refused, or answered with an error status. */
    NoAnswer,

    /** It answered with something the models cannot be read from: see [UnreadableResponse]. */
    Unreadable,
}

fun requestFailure(exception: IOException): RequestFailure = when (exception) {
    is UnknownHostException -> RequestFailure.NoConnection
    is UnreadableResponse -> RequestFailure.Unreadable
    else -> RequestFailure.NoAnswer
}

/** The words a failed list shows for [failure]. */
fun reasonFor(failure: RequestFailure): String = when (failure) {
    RequestFailure.NoConnection -> "No internet connection"
    RequestFailure.NoAnswer -> "The service is not answering right now"
    RequestFailure.Unreadable -> "The service sent something this app cannot read"
}

fun <T, R> Load<T>.map(transform: (T) -> R): Load<R> = when (this) {
    Load.Loading -> Load.Loading
    is Load.Loaded -> Load.Loaded(transform(value), lastRefresh)
    is Load.Failed -> this
}

/** As [app.sideline.radio.rules.map] does for a [Load], for the event that changes one. */
fun <T, R> LoadEvent<T>.map(transform: (T) -> R): LoadEvent<R> = when (this) {
    is LoadEvent.Saved -> LoadEvent.Saved(transform(value))
    is LoadEvent.Arrived -> LoadEvent.Arrived(transform(value))
    is LoadEvent.LoadFailed -> this
}
