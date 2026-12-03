package hieu9779.automate.core.detection.cache

import android.util.LruCache
import hieu9779.automate.core.detection.model.GrayImage

class TemplateCache(maxSize: Int = 20) {

    private val cache = LruCache<String, GrayImage>(maxSize)

    fun get(key: String): GrayImage? {
        return cache.get(key)
    }

    fun put(key: String, image: GrayImage) {
        cache.put(key, image)
    }

    fun clear() {
        cache.evictAll()
    }

    fun size(): Int {
        return cache.size()
    }
}
