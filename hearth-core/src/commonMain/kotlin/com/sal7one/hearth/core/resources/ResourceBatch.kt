package com.sal7one.hearth.core.resources

data class ResourceTransfer(val id:String,val bytes:Long,val installationBytes:Long,
    val installationGroup:String=id) {
    init { require(id.isNotBlank() && installationGroup.isNotBlank() && bytes>0 && installationBytes>=0) }
}
data class ResourceBatch(val transfers:List<ResourceTransfer>,val remainingBytes:Long,val installationBytes:Long) {
    fun required(customFolder:Boolean,reserve:Long=64L*1024*1024):Long =
        safeAdd(safeAdd(if(customFolder)0 else remainingBytes,installationBytes),reserve)
    companion object {
        private fun safeAdd(a:Long,b:Long):Long { require(a>=0 && b>=0);return if(a>Long.MAX_VALUE-b)Long.MAX_VALUE else a+b }
        fun plan(transfers:List<ResourceTransfer>,present:Set<String>,active:Set<String>,downloaded:Map<String,Long>):ResourceBatch {
            val unique=transfers.groupBy{it.id}.map{(id,items)->
                require(items.map{it.bytes}.distinct().size==1){"Conflicting asset identity: $id"}
                require(items.groupBy{it.installationGroup}.values.all{group->group.distinct().size==1}){"Conflicting installation identity: $id"}
                items.first()
            }
            val pending=unique.filter{it.id !in present && it.id !in active}
            val outstanding=unique.filter{it.id !in present}
            val remaining=outstanding.fold(0L){total,t->safeAdd(total,t.bytes-(downloaded[t.id] ?: 0L).coerceIn(0,t.bytes))}
            val outstandingIds=outstanding.map{it.id}.toSet()
            val installation=transfers.filter{it.id in outstandingIds}.groupBy{it.installationGroup}.values.fold(0L){total,group->safeAdd(total,group.maxOf{it.installationBytes})}
            return ResourceBatch(pending,remaining,installation)
        }
    }
}
