package com.appforge.research.r540.txn4;
import com.appforge.studio.build.L2sRebase;
import java.nio.file.*;
import java.util.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
public final class L2sRebaseTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    private static void reject(Path target,Path old)throws Exception{
        try{L2sRebase.rebase(target,Arrays.asList(old));throw new AssertionError("accepted invalid group");}
        catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("r540-rebase-test-").toRealPath();
        try{
            Path old=Files.createDirectory(base.resolve("old")), root=Files.createDirectory(base.resolve("clone"));
            Path store=Files.createDirectory(root.resolve(".l2s")), original=Files.createDirectory(old.resolve(".l2s"));
            String name=".l2s.42";
            Files.write(original.resolve(name),"source".getBytes(StandardCharsets.UTF_8));
            Files.write(store.resolve(name),"clone".getBytes(StandardCharsets.UTF_8));
            Files.createFile(store.resolve(name+".0002"));
            Path a=Files.createSymbolicLink(root.resolve("a"),original.resolve(name));
            Path b=Files.createSymbolicLink(root.resolve("b"),original.resolve(name));
            Path ordinary=Files.createSymbolicLink(root.resolve("ordinary"),Paths.get("/usr/bin/example"));
            Map<String,String> unrelated=new LinkedHashMap<>();
            unrelated.put("root-link","/");
            unrelated.put("root-child-link","/bin");
            unrelated.put("device-link","/dev/null");
            unrelated.put("relative-link","../usr/bin");
            unrelated.put("relative-leaf","local-file");
            unrelated.put("guest-proc-link","/proc");
            for(Map.Entry<String,String> e:unrelated.entrySet())
                Files.createSymbolicLink(root.resolve(e.getKey()),Paths.get(e.getValue()));
            Path bad=Files.createSymbolicLink(root.resolve("bad"),base.resolve("foreign/.l2s/"+name));
            reject(root,old);check(Files.readSymbolicLink(a).equals(original.resolve(name)));
            Files.delete(bad);
            Files.createSymbolicLink(bad,original.resolve(".l2s.999"));
            reject(root,old);check(Files.readSymbolicLink(a).equals(original.resolve(name)));
            Files.delete(bad);
            Files.createFile(store.resolve(name+".0001"));
            reject(root,old);check(Files.readSymbolicLink(a).equals(original.resolve(name)));
            Files.delete(store.resolve(name+".0001"));
            check(L2sRebase.rebase(root,Arrays.asList(old))==2);
            check(Files.readSymbolicLink(a).equals(store.resolve(name)));
            check(Files.readSymbolicLink(b).equals(store.resolve(name)));
            check(Files.readSymbolicLink(ordinary).equals(Paths.get("/usr/bin/example")));
            for(Map.Entry<String,String> e:unrelated.entrySet())
                check(Files.readSymbolicLink(root.resolve(e.getKey())).equals(Paths.get(e.getValue())));
            Files.write(a,"updated".getBytes(StandardCharsets.UTF_8));
            check(new String(Files.readAllBytes(b),StandardCharsets.UTF_8).equals("updated"));
            check(new String(Files.readAllBytes(original.resolve(name)),StandardCharsets.UTF_8).equals("source"));
            check(L2sRebase.rebase(root,Arrays.asList(old))==0);
            Path moved=base.resolve("moved");Files.move(root,moved,StandardCopyOption.ATOMIC_MOVE);
            check(L2sRebase.rebase(moved,Arrays.asList(root,old))==2);
            check(new String(Files.readAllBytes(moved.resolve("b")),StandardCharsets.UTF_8).equals("updated"));
            for(Map.Entry<String,String> e:unrelated.entrySet())
                check(Files.readSymbolicLink(moved.resolve(e.getKey())).equals(Paths.get(e.getValue())));
            System.out.println("R540_ORDINARY_SYMLINK_PRESERVATION=PASS");
            System.out.println("R540_L2S_REBASE_CONTRACT=PASS");
        }finally{
            try(Stream<Path> s=Files.walk(base)){for(Path p:s.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}
        }
    }
}
