package com.eigenlux.roamer.chat

import java.util.UUID

class DeliveryLedger(private val store: Store) {
    enum class State { RESERVED, UNKNOWN, CONFIRMED, RETRY }

    interface Store {
        fun read(key: String): Record?
        fun write(key: String, record: Record): Boolean
    }

    class Record(
        @JvmField val day: String,
        @JvmField val window: String,
        @JvmField val token: String,
        @JvmField val state: State,
        @JvmField val attempts: Int,
        @JvmField val retryAt: Long
    )

    @Synchronized
    fun reserve(key: String?, day: String?, window: String?, now: Long): Record? {
        if (key == null || day == null || !day.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) ||
            window == null || now < 0
        ) return null
        val previous = store.read(key)
        var attempts = 1
        if (previous != null) {
            val sameWindow = previous.window == window
            val retry = sameWindow && previous.state == State.RETRY && previous.attempts < 3 && now >= previous.retryAt
            if (!retry && (sameWindow || previous.day >= day)) return null
            if (retry) attempts = previous.attempts + 1
        }
        val next = Record(day, window, UUID.randomUUID().toString(), State.RESERVED, attempts, 0L)
        // The durable reservation must precede SDK dispatch, including after a process restart.
        return if (store.write(key, next)) next else null
    }

    @Synchronized
    fun finish(key: String, attempt: Record, state: State, now: Long) {
        val current = store.read(key)
        if (current == null || current.token != attempt.token || current.state == State.CONFIRMED) return
        if (state == State.RETRY && current.state == State.UNKNOWN) return
        val retryAt = if (state == State.RETRY) now + 300_000L else 0L
        if (!store.write(key, Record(current.day, current.window, current.token, state, current.attempts, retryAt))) {
            throw IllegalStateException("Delivery state was not persisted")
        }
    }
}
