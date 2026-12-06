package com.appforge.research.r540.txn4;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Research only. Caller owns a stopped disposable clone and excludes all
 * writers. Never call on active/rollback roots. Preflight all links before
 * touching any. On partial I/O failure discard clone, never publish it. */
public final class L2sRebase {
    private static final LinkOption NF=LinkOption.NOFOLLOW_LINKS;
    private static void need(boolean ok,String message)throws IOException {
        if(!ok)throw new IOException(message);
    }
    private static Path absolute(Path p)throws IOException{
        need(p.isAbsolute()&&p.equals(p.normalize()),"noncanonical root");
        return p;
    }
    private static boolean dataName(String n){
        if(!n.matches("\\.l2s\\.(0|[1-9][0-9]{0,19})"))return false;
        try{return Long.toUnsignedString(Long.parseUnsignedLong(n.substring(5))).equals(n.substring(5));}
        catch(NumberFormatException e){return false;}
    }
    private static void validateBacking(Path store,String name)throws IOException{
        need(dataName(name),"invalid backing name");
        Path data=store.resolve(name);
        need(Files.isRegularFile(data,NF),"missing/nonregular backing: "+name);
        int markers=0;
        try(DirectoryStream<Path> ds=Files.newDirectoryStream(store)){
            for(Path p:ds){
                String n=p.getFileName().toString();
                if(n.startsWith(name+".")){
                    need(n.substring(name.length()+1).matches("[0-9]{4}") &&
                         !n.endsWith(".0000") && Files.isRegularFile(p,NF),
                         "invalid group marker: "+n);
                    markers++;
                }
            }
        }
        need(markers==1,"missing/ambiguous group marker: "+name);
    }
    public static int rebase(Path target,List<Path> allowedOldRoots)throws IOException{
        target=absolute(target);
        need(Files.isDirectory(target,NF),"target is not a real directory");
        Path real=target.toRealPath();
        Set<Path> prefixes=new HashSet<>();
        prefixes.add(target.resolve(".l2s"));
        prefixes.add(real.resolve(".l2s"));
        for(Path p:allowedOldRoots)prefixes.add(absolute(p).resolve(".l2s"));
        Path store=real.resolve(".l2s");
        need(Files.isDirectory(store,NF),"missing or symlink store");
        Map<Path,Path> edits=new LinkedHashMap<>();
        Set<String> validated=new HashSet<>();
        try(Stream<Path> walk=Files.walk(real)){
            for(Path p:walk.toArray(Path[]::new)){
                if(!Files.isSymbolicLink(p))continue;
                Path old=Files.readSymbolicLink(p);
                // Ordinary guest links such as /bin or /dev/null are not
                // store members. A filesystem root has no filename.
                Path parent=old.getParent();
                if(!old.isAbsolute()||parent==null||
                   !".l2s".equals(Objects.toString(parent.getFileName(),"")))continue;
                need(!p.startsWith(store),"unexpected symlink within store");
                need(old.equals(old.normalize())&&prefixes.contains(old.getParent()),"unknown store prefix: "+old);
                String name=old.getFileName().toString();
                if(validated.add(name))validateBacking(store,name);
                Path next=store.resolve(name);
                if(!old.equals(next))edits.put(p,next);
            }
        }
        for(Map.Entry<Path,Path> e:edits.entrySet()){
            Path p=e.getKey(),next=e.getValue();
            Path tmp=p.resolveSibling(".r540-rebase-"+UUID.randomUUID());
            try{
                Files.createSymbolicLink(tmp,next);
                Files.move(tmp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }finally{Files.deleteIfExists(tmp);}
            need(Files.readSymbolicLink(p).equals(next)&&Files.isRegularFile(next,NF),"rebase verification failed");
        }
        // Never follow an old link or modify its backing/source tree.
        return edits.size();
    }
    public static void main(String[] args)throws Exception{
        need(args.length>=2,"usage: target old-root...");
        Path target=Paths.get(args[0]);
        List<Path> old=new ArrayList<>();
        for(int i=1;i<args.length;i++)old.add(Paths.get(args[i]));
        int count=rebase(target,old);
        need(count>0,"no stale links repaired");
        System.out.println("R540_L2S_REBASED="+count);
    }
}
