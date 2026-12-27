package com.eigenlux.roamer.ui

/**
 * Coalesces rapid edits on the UI thread, without delaying switches or navigation.
 */
class TypedEdits(private val queue: Queue) : Runnable {
    interface Queue {
        fun post(task: Runnable, delayMs: Long): Boolean
        fun remove(task: Runnable)
    }

    private var pending: Runnable? = null

    fun changed(writer: Runnable) {
        val current = pending
        if (current != null) {
            if (current === writer) queue.remove(this)
            else flush()
        }
        pending = writer
        if (!queue.post(this, 200)) run()
    }

    fun flush() {
        if (pending == null) return
        queue.remove(this)
        run()
    }

    override fun run() {
        val writer = pending ?: return
        pending = null
        writer.run()
    }
}
