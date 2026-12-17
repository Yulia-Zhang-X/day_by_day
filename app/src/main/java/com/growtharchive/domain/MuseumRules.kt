package com.growtharchive.domain

/** Symmetric, non-overlapping stream bands. Thickness is proportional to seconds. */
data class StreamBand(val lower:List<Double>,val upper:List<Double>)
fun streamBands(buckets:List<List<Long>>,groups:Int):List<StreamBand>{require(groups>=0&&buckets.all{it.size==groups&&it.all{v->v>=0}});val max=buckets.maxOfOrNull{it.sumOf{v->v.toDouble()}}?.coerceAtLeast(1.0)?:1.0;val cursor=buckets.map{.5-it.sumOf{v->v.toDouble()}/max*.45}.toMutableList();return List(groups){j->val lo=cursor.toList();buckets.forEachIndexed{i,b->cursor[i]+=b[j].toDouble()/max*.9};StreamBand(lo,cursor.toList())}}
fun <T> swapPair(a:T,b:T)=b to a
