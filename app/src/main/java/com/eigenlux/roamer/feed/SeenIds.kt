package com.eigenlux.roamer.feed

/**
 * A fixed set of the newest [capacity] video ids, kept as plain longs: a ring holds them in
 * the order they came, an open-addressing table answers "seen?". Not thread-safe; the caller locks.
 */
class SeenIds(capacity: Int) {
    private val ring: LongArray
    private val table: LongArray
    private val mask: Int
    private var head = 0
    private var size = 0

    init {
        require(capacity >= 1) { "Positive history size required" }
        ring = LongArray(capacity)
        val slots = Integer.highestOneBit(maxOf(1, capacity * 3 / 2 - 1)) shl 1
        table = LongArray(slots)
        mask = slots - 1
    }

    fun size(): Int = size

    fun contains(id: Long): Boolean {
        if (id == 0L) return false
        var slot = slot(id)
        while (true) {
            val value = table[slot]
            if (value == 0L) return false
            if (value == id) return true
            slot = (slot + 1) and mask
        }
    }

    fun add(id: Long): Boolean {
        if (id == 0L || contains(id)) return false
        if (size == ring.size) {
            remove(ring[head])
            ring[head] = id
            head = (head + 1) % ring.size
        } else {
            ring[(head + size) % ring.size] = id
            size++
        }
        insert(id)
        return true
    }

    fun toArray(): LongArray = LongArray(size) { i -> ring[(head + i) % ring.size] }

    fun clear() {
        table.fill(0L)
        head = 0
        size = 0
    }

    private fun insert(id: Long) {
        var slot = slot(id)
        while (table[slot] != 0L) slot = (slot + 1) and mask
        table[slot] = id
    }

    private fun remove(id: Long) {
        var slot = slot(id)
        while (table[slot] != id) {
            if (table[slot] == 0L) return
            slot = (slot + 1) and mask
        }
        var gap = slot
        var next = (gap + 1) and mask
        while (table[next] != 0L) {
            val home = slot(table[next])
            val between = if (gap <= next) home in (gap + 1)..next else home > gap || home <= next
            if (!between) {
                table[gap] = table[next]
                gap = next
            }
            next = (next + 1) and mask
        }
        table[gap] = 0L
    }

    private fun slot(id: Long): Int {
        val mixed = id * -0x61c8864680b583ebL
        return (mixed xor (mixed ushr 32)).toInt() and mask
    }
}
