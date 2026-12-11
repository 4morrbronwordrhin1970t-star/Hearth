package com.sal7one.hearth.desktop.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

object DesktopWorkspaceInputs {
    suspend fun text(path:Path,limit:Int):String=withContext(Dispatchers.IO){
        require(limit in 1..12000)
        require(Files.isRegularFile(path)){"Choose a text file"}
        require(Files.size(path)<=limit.toLong()*4+3){"Text exceeds the workspace limit"}
        val text=Files.newBufferedReader(path,Charsets.UTF_8).use{reader->
            val buffer=CharArray(limit+2);var count=0
            while(count<buffer.size){val read=reader.read(buffer,count,buffer.size-count);if(read<0)break;count+=read}
            String(buffer,0,count).removePrefix("\uFEFF")
        }
        require(text.length<=limit){"Text exceeds the workspace limit"}
        text
    }
}
