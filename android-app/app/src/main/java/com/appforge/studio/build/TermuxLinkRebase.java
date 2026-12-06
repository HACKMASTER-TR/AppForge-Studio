package com.appforge.studio.build;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Stream;

/** Exact central two-hop format of pinned Termux PRoot. Disposable quiescent
 * research roots only. No live tree repair, no production seal changes.
 * All links and counts are checked before the first write. */
public final class TermuxLinkRebase {
    private static final LinkOption NF=LinkOption.NOFOLLOW_LINKS;
    private static final Pattern INTERMEDIATE=Pattern.compile("\\.l2s\\..+[0-9]{4}");
    private static final Pattern COUNT=Pattern.compile("(?:[0-9]{4}|[1-9][0-9]{4,8})");
    private static void require(boolean ok,String why)throws IOException {
        if(!ok)throw new IOException(why);
    }
    private static boolean reserved(Path p){
        return p!=null&&p.getFileName()!=null&&p.getFileName().toString().startsWith(".l2s.");
    }
    private static Path checkedTarget(Path target,Set<Path> stores,Path local)throws IOException {
        require(target.isAbsolute()&&target.equals(target.normalize())&&stores.contains(target.getParent())&&reserved(target),"foreign or noncanonical Termux link: "+target);
        return local.resolve(target.getFileName());
    }
    public static int rebase(Path root,Collection<Path> oldRoots)throws IOException{
        return inspect(root,oldRoots,null);
    }
    /** Read-only validation of every local member, intermediate and count.
     * Returned paths are valid only while the candidate is quiescent. */
    public static Map<Path,Path> validatedLocalMembers(Path root)throws IOException{
        Map<Path,Path> members=new LinkedHashMap<>();
        require(inspect(root,Collections.emptyList(),members)==0,"local validation must not edit links");
        return Collections.unmodifiableMap(members);
    }
    private static int inspect(Path root,Collection<Path> oldRoots,Map<Path,Path> members)throws IOException{
        require(root.isAbsolute()&&root.equals(root.normalize())&&root.equals(root.toRealPath())&&Files.isDirectory(root,NF),"noncanonical root");
        Path local=root.resolve(".l2s");
        require(Files.isDirectory(local,NF)&&local.equals(local.toRealPath()),"missing private central store");
        Set<Path> stores=new HashSet<>();
        stores.add(local);
        for(Path old:oldRoots){
            require(old.isAbsolute()&&old.equals(old.normalize())&&!old.equals(old.getRoot()),"invalid prior root");
            stores.add(old.resolve(".l2s"));
        }
        Map<Path,Path> intermediates=new HashMap<>();
        Map<Path,Integer> counts=new HashMap<>();
        Set<Path> finals=new HashSet<>();
        Map<Path,Path> edits=new LinkedHashMap<>();
        List<Path> storeEntries;
        try(Stream<Path> s=Files.list(local)){storeEntries=Arrays.asList(s.sorted().toArray(Path[]::new));}
        for(Path p:storeEntries){
            if(!Files.isSymbolicLink(p))continue;
            String name=p.getFileName().toString();
            require(INTERMEDIATE.matcher(name).matches()&&!name.endsWith("0000"),"invalid intermediate "+name);
            Path target=Files.readSymbolicLink(p);
            Path dest=checkedTarget(target,stores,local);
            String end=dest.getFileName().toString();
            require(end.startsWith(name+"."),"invalid backing chain "+p);
            String suffix=end.substring(name.length()+1);
            require(COUNT.matcher(suffix).matches(),"invalid link count "+p);
            int count=Integer.parseInt(suffix);
            require(count>0&&Files.isRegularFile(dest,NF)&&finals.add(dest),"invalid/shared backing "+dest);
            intermediates.put(p,dest);
            counts.put(p,count);
            if(!target.equals(dest))edits.put(p,dest);
        }
        for(Path p:storeEntries)require(intermediates.containsKey(p)||finals.contains(p),"unowned store entry "+p);
        Map<Path,Integer> actual=new HashMap<>();
        try(Stream<Path> s=Files.walk(root)){
            for(Path p:s.sorted().toArray(Path[]::new)){
                if(p.startsWith(local)||!Files.isSymbolicLink(p))continue;
                Path target=Files.readSymbolicLink(p);
                boolean candidate=reserved(target)||(target.getParent()!=null&&".l2s".equals(Objects.toString(target.getParent().getFileName(),"")));
                if(!candidate)continue;
                Path dest=checkedTarget(target,stores,local);
                require(intermediates.containsKey(dest),"member without intermediate "+p);
                actual.put(dest,actual.getOrDefault(dest,0)+1);
                if(members!=null)members.put(p,intermediates.get(dest));
                if(!target.equals(dest))edits.put(p,dest);
            }
        }
        require(members!=null||!intermediates.isEmpty(),"no central groups");
        require(actual.equals(counts),"Termux link count mismatch expected="+counts+" actual="+actual);
        if(members!=null)require(edits.isEmpty(),"local validation cannot rewrite links");
        // Each temp path is created next to its link and atomically replaced.
        // A failed disposable copy is discarded, never activated.
        for(Map.Entry<Path,Path> e:edits.entrySet()){
            Path link=e.getKey(), tmp=link.resolveSibling(".r540-termux-rebase-"+UUID.randomUUID());
            try{
                Files.createSymbolicLink(tmp,e.getValue());
                Files.move(tmp,link,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }finally{Files.deleteIfExists(tmp);}
        }
        for(Map.Entry<Path,Path> e:intermediates.entrySet())require(Files.readSymbolicLink(e.getKey()).equals(e.getValue()),"intermediate mismatch");
        for(Map.Entry<Path,Path> e:edits.entrySet())require(Files.readSymbolicLink(e.getKey()).equals(e.getValue()),"projection mismatch");
        return edits.size();
    }
    public static void main(String[] args)throws Exception{
        require(args.length>=2,"root and old root required");
        List<Path> prior=new ArrayList<>();
        for(int i=1;i<args.length;i++)prior.add(Paths.get(args[i]));
        System.out.println("R540_TERMUX_REBASED="+rebase(Paths.get(args[0]),prior));
    }
}
