package com.appforge.studio.build
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test
class R545NodeTreeTest {
    @Test fun relativeBinLinksRoundTrip(){
        val base=Files.createTempDirectory("r545-node-tree").toFile().canonicalFile
        try{
            val tree=File(base,"node_modules").apply{mkdir()}
            val pkg=File(tree,"demo").apply{mkdir()}
            File(pkg,"cli.js").writeText("cli")
            val bin=File(tree,".bin").apply{mkdir()}
            Files.createSymbolicLink(File(bin,"demo").toPath(),Paths.get("../demo/cli.js"))
            val mirror=File(base,"mirror")
            R545NodeTree.snapshot(tree,mirror)
            val dest=File(base,"restored")
            R545NodeTree.materialize(mirror,dest)
            assertEquals("cli",File(dest,".bin/demo").readText())
            assertTrue(Files.isSymbolicLink(File(dest,".bin/demo").toPath()))
        }finally{base.deleteRecursively()}
    }
    @Test fun rejectsEscape(){
        val base=Files.createTempDirectory("r545-node-tree").toFile().canonicalFile
        try{
            File(base,"outside").writeText("keep")
            val tree=File(base,"node_modules").apply{mkdir()}
            val bin=File(tree,".bin").apply{mkdir()}
            Files.createSymbolicLink(File(bin,"escape").toPath(),Paths.get("../../outside"))
            assertThrows(IllegalArgumentException::class.java){R545NodeTree.snapshot(tree,File(base,"mirror"))}
            assertEquals("keep",File(base,"outside").readText())
        }finally{base.deleteRecursively()}
    }
}
