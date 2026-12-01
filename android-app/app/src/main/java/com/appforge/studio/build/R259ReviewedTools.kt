package com.appforge.studio.build

/** Exact byte identities observed in R239's TOOL_ROOT_OTHER groups.
 * A digest is NOT blanket ownership permission: restrict to the isolated
 * tool subtree, regular files, the unchanged registered full tree seal,
 * and the caller's protected evidence exclusion. Never include metadata. */
internal object R259ReviewedTools {
    private val sizes=mapOf(
        "f7605ecd8e5157f1df689951e0f200ff7ccb0b1443e8c4ab35a595cb1ccdc886" to 52710921L,
        "0e14b158c3e11fc5da5e585d01e8a586aa14b6e57f544f9db737745b18201a79" to 135210856L,
        "4ec6a9163036699a296c8ae5a838c774eaa5b91fdc8f97cecbdf8f6d3ce14155" to 33910203L,
        "e4f2d1af4adb39f0f67b4a501a08a93354c2b4f3a116ee4d0813cc87f2db7e51" to 20959065L,
        "e9e3f5021b8ec64169b2e9a49232bbe8b2a23e2dcf31223f982163216b32d30f" to 11281355L,
        "0d81ecc3124536b539bce9aa3fe9621b7f84c9cee371b635a5b31c78b79ab1da" to 8575537L,
        "1e794f3d8536b3ab4e445dc4eec2a760d229473e49b01f49d9d248963569571d" to 7776107L,
        "df9ebef13db0e2d1fd6f9050fef85c23c3c2817bbea388d47635b34623e0f3a4" to 15691120L,
        "24ff3bac5db16e5bcc5fd2a54dc58041fd06db373389cd6442dedb004fe092be" to 5065056L,
        "7145f83b77600559da5654a47823163366bd1c5b0918b634208ff3b8f475dac2" to 14761176L,
        "c48db4f8cd1bfd67f72d59255065fb41bfda43ca2942dac4d9deb897aa126ba4" to 3298629L
    )
    fun category(path:String,sha:String,size:Long):String? {
        R79R86Integrated.category(path)?.let{return it}
        if(sizes[sha]!=size || !path.startsWith("opt/appforge-device/"))return null
        val parts=path.split('/')
        if(parts.size<4||parts.any{!it.matches(Regex("[A-Za-z0-9_.+@=-]{1,180}"))||it=="."||it==".."})return null
        if(parts.drop(2).any{it.startsWith(".")||it in setOf("generations-v4","modules-v3","receipts","ownership","restore-points","workspace","projects","tmp","var","home")})return null
        if(parts.last().endsWith(".json")||parts.last().endsWith(".properties")||parts.last().endsWith(".tsv"))return null
        return "R259_PINNED_TOOL"
    }
    fun reviewed(path:String,sha:String,size:Long):Boolean =
        category(path,sha,size)=="R259_PINNED_TOOL"
}
