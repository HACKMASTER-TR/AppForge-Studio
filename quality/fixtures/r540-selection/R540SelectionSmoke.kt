package com.appforge.studio.build

import java.io.File
import java.nio.file.Files

fun main() {
    val tmp=Files.createTempDirectory("r540-test-").toFile()
    try {
        val parent=File(tmp,"r540-migration-v1").apply{check(mkdir())}
        val store=R540SelectionStore(parent)
        val a=R540SelectionStore.Ref("stage-00000000-0000-0000-0000-000000000001","a".repeat(64))
        val b=R540SelectionStore.Ref("stage-00000000-0000-0000-0000-000000000002","b".repeat(64))
        val ar=File(parent,a.stage).apply{check(mkdir())}
        val br=File(parent,b.stage).apply{check(mkdir())}
        File(ar,"sentinel").writeText("old")
        File(br,"sentinel").writeText("new")
        var count=0
        fun test(name:String,body:()->Unit){body();count++;println("PASS $name")}
        fun denied(body:()->Unit){check(runCatching(body).isFailure)}
        test("initial legacy"){check(store.read()==R540SelectionStore.State(0,null,null))}
        test("consent denied"){denied{store.select(a,0,false,{})};check(store.read().revision==0L)}
        test("verification denied"){denied{store.select(a,0,true,{error("gate")})};check(store.read().revision==0L)}
        test("first selection"){check(store.select(a,0,true,{check(it==a)}).current==a)}
        test("stale revision"){denied{store.select(b,0,true,{})};check(store.read().current==a)}
        test("failure before atomic rename"){denied{store.select(b,1,true,{}, {error("crash")})};check(store.read().current==a)}
        test("second selection and reopen"){store.select(b,1,true,{});check(R540SelectionStore(parent).read()==R540SelectionStore.State(2,b,a))}
        test("rollback validation failure"){denied{store.rollback(2,true,{error("gate")})};check(store.read().current==b)}
        test("rollback"){check(store.rollback(2,true,{check(it==a)}).current==a);check(store.read().previous==b)}
        test("rehearsal pointer isolated from production"){
            val rehearsal=R540SelectionStore(parent,rehearsal=true)
            check(rehearsal.read()==R540SelectionStore.State(0,null,null))
            val production=store.read()
            rehearsal.select(b,0,true,{check(it==b)})
            check(store.read()==production)
            rehearsal.rollback(1,true,{check(it==null)})
            check(rehearsal.read()==R540SelectionStore.State(2,null,b))
            check(store.read()==production)
        }
        test("roots untouched"){check(File(ar,"sentinel").readText()=="old" && File(br,"sentinel").readText()=="new")}
        test("malformed pointer fails closed"){File(parent,"selection-v1.txt").writeText("bad");denied{store.read()}}
        test("symlink pointer rejected"){val ptr=File(parent,"selection-v1.txt");check(ptr.delete());Files.createSymbolicLink(ptr.toPath(),File(ar,"sentinel").toPath());denied{store.read()};check(File(ar,"sentinel").readText()=="old")}
        println("R540_SELECTION_SMOKE=$count/$count")
    } finally {tmp.deleteRecursively()}
}
