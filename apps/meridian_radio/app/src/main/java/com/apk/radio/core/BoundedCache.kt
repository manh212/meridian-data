package com.apk.radio.core

/** Small synchronized LRU, including cached misses, with a separate weight budget. */
class BoundedCache<K,V>(private val limit: Int, private val maxWeight: Int=Int.MAX_VALUE, private val weigh: (V)->Int={1}) {
    private val values=LinkedHashMap<K,Pair<V,Int>>(16,0.75f,true)
    private var weight=0L
    @Synchronized operator fun get(key: K): V? = values[key]?.first
    operator fun set(key: K,value: V) {put(key,value)}
    @Synchronized fun contains(key: K)=values.containsKey(key)
    @Synchronized fun put(key: K,value: V) {
        values.remove(key)?.let {weight-=it.second}
        val size=weigh(value).coerceAtLeast(1)
        if(size>maxWeight || limit<=0)return
        values[key]=value to size;weight+=size
        while(values.size>limit || weight>maxWeight) {
            val first=values.entries.iterator();val item=first.next();weight-=item.value.second;first.remove()
        }
    }
    @Synchronized fun getOrPut(key: K,create: ()->V): V {
        values[key]?.let {return it.first}
        return create().also {put(key,it)}
    }
    @Synchronized fun clear() {values.clear();weight=0}
    @Synchronized fun size()=values.size
}
