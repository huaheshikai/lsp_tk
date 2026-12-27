package com.eigenlux.roamer.media

import java.util.BitSet
import java.util.Collections

/** The displayed order is also the save order, even after selecting in reverse. */
class PhotoSelection(items: List<DownloadModels.Item>) {
    val photos: List<DownloadModels.Item>
    private val checked = BitSet()

    init {
        if (!available(items)) throw IllegalArgumentException("No carousel previews")
        photos = Collections.unmodifiableList(ArrayList(items))
    }

    fun toggle(index: Int) {
        if (index in photos.indices) checked.flip(index)
    }

    fun toggleAll() {
        if (all()) checked.clear() else checked.set(0, photos.size)
    }

    fun all(): Boolean = count() == photos.size
    fun has(index: Int): Boolean = index >= 0 && checked.get(index)
    fun count(): Int = checked.cardinality()

    fun selected(): List<DownloadModels.Item> {
        val result = ArrayList<DownloadModels.Item>(count())
        var i = checked.nextSetBit(0)
        while (i >= 0) {
            result.add(photos[i])
            i = checked.nextSetBit(i + 1)
        }
        return Collections.unmodifiableList(result)
    }

    companion object {
        @JvmStatic
        fun available(items: List<DownloadModels.Item>?): Boolean {
            if (items == null || items.size < 2 || items.size > 100) return false
            for (i in items.indices) {
                val item = items[i]
                if (item.kind != DownloadFormat.Kind.PHOTO || item.previews.isEmpty() ||
                    item.photoNumber != i + 1 || item.photoTotal != items.size
                ) return false
            }
            return true
        }
    }
}
