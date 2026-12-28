package com.duascontas.pokeidle

internal class StartupQueue {
    private val started=mutableSetOf<Int>()
    var loading:Int?=null
        private set
    fun take(selected:Int, includeHunt:Boolean=false):Int? {
        if(loading!=null)return null
        val candidates=listOf(selected)+(1..4).toList()+(if(includeHunt)listOf(9) else emptyList())
        val next=candidates.firstOrNull { (it in 1..4 || it==9) && it !in started } ?: return null
        started.add(next);loading=next
        return next
    }
    fun finish(id:Int):Boolean {
        if(loading!=id)return false
        loading=null
        return true
    }
}
