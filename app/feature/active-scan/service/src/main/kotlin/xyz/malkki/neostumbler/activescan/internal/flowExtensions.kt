package xyz.malkki.neostumbler.activescan.internal

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch

internal fun <A, B, C> Flow<A>.combineWithLatestFrom(
    other: Flow<B>,
    combiner: (A, B?) -> C,
): Flow<C> = channelFlow {
    var otherValue: B? = null

    launch { other.collect { otherValue = it } }

    collect { send(combiner.invoke(it, otherValue)) }
}

internal fun <T> Flow<T>.pairwise(): Flow<Pair<T, T>> =
    scan(Pair<T?, T?>(null, null)) { pair, value -> pair.second to value }
        .mapNotNull { (maybeA, maybeB) -> maybeA?.let { a -> maybeB?.let { b -> a to b } } }
