package com.glowhoo.glowhooreader.drive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** まとめて進めている作業の進み具合。total 件のうち done 件が済んだ */
data class Batch(val done: Int, val total: Int) {
    /** 今取りかかっているのが何件目か（「2/5」の 2） */
    val current: Int get() = minOf(done + 1, total)
}

/**
 * 待っている・進めているものの集まりの移り変わりから、ひとまとまりの作業の「何件目／全部で何件」を数える。
 * 集まりが空になったら、次からは新しいまとまりとして数え直す
 */
class BatchCounter {
    private val seen = HashSet<String>()
    private val _state = MutableStateFlow<Batch?>(null)
    val state: StateFlow<Batch?> = _state

    @Synchronized
    fun update(active: Set<String>) {
        if (active.isEmpty()) {
            seen.clear()
            _state.value = null
            return
        }
        seen += active
        _state.value = Batch(seen.size - active.size, seen.size)
    }
}
