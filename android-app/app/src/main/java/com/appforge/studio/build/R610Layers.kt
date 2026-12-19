package com.appforge.studio.build

/** Read-only base plus a private path delta. No shared writable inode. Validate
 * directly against both maps instead of allocating another full merged tree. */
internal object R610Layers {
    fun matches(base:Map<String,RuntimeGenerationStore.Entry>,
                delta:Map<String,RuntimeGenerationStore.Entry>,
                actual:Map<String,RuntimeGenerationStore.Entry>,replace:Boolean,
                check:()->Unit):Boolean{
        if(actual.size!=base.size+(if(replace)0 else delta.size))return false
        for((key,value) in delta){
            check()
            if((key in base)!=replace || actual[key]!=value)return false
        }
        var visited=0
        for((key,value) in base){
            if(visited++ % 256==0)check()
            if((!replace || key !in delta) && actual[key]!=value)return false
        }
        check()
        return true
    }
}
