package com.sal7one.hearth.core.resources

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.Comparator
import java.util.UUID

/** Remove only an explicitly selected app-owned path. Never traverse external/symlink roots. */
object OwnedResourceFiles {
    fun remove(root:Path,file:Path):Boolean{
        val base=root.toAbsolutePath().normalize()
        val target=file.toAbsolutePath().normalize()
        require(target!=base && target.startsWith(base)){"Resource path is outside its private store"}
        var ancestor:Path?=target
        while(ancestor!=null && ancestor.startsWith(base)){
            require(!Files.isSymbolicLink(ancestor)){"Symbolic link in resource path"}
            ancestor=ancestor.parent
        }
        if(!Files.exists(target,LinkOption.NOFOLLOW_LINKS))return false
        require(Files.isDirectory(base) && target.toRealPath().startsWith(base.toRealPath()))
        // Unpublish before removing bytes so scanners cannot admit a partly deleted package.
        val retired=target.resolveSibling(".removed-"+UUID.randomUUID())
        try{Files.move(target,retired,StandardCopyOption.ATOMIC_MOVE)}
        catch(_:java.nio.file.AtomicMoveNotSupportedException){Files.move(target,retired)}
        Files.walk(retired).use{paths->paths.sorted(Comparator.reverseOrder()).forEach{Files.delete(it)}}
        return true
    }
}
