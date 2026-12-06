package com.appforge.research.r540.termux3;
import com.appforge.studio.build.TermuxLinkRebase;

import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.system.Os;
import android.widget.*;
import android.graphics.Color;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipEntry;
import org.json.*;

public final class ProbeActivity extends Activity {
    private TextView report;
    private Button start;
    private String latest="";
    private static final String SOURCE="c0b2d098469a64a88c0a7e240b1a1dc252988cdb";
    private static final long LIMIT=512L*1024*1024;
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24,24,24,24);
        layout.setBackgroundColor(Color.BLACK);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            layout.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets bars=insets.getInsetsIgnoringVisibility(
                    android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(24+bars.left,24+bars.top,24+bars.right,24+bars.bottom);
                return insets;
            });
        }else{
            layout.setFitsSystemWindows(true);
        }
        start=new Button(this);start.setText("Termux PRoot çevrimdışı testi");
        Button copy=new Button(this);copy.setText("Raporu kopyala");
        report=new TextView(this);report.setTextColor(Color.WHITE);
        report.setText("Araştırma APK'sı. AppForge Studio verilerine erişmez. İnternet izni yoktur.");
        ScrollView scroll=new ScrollView(this);scroll.addView(report);
        layout.addView(start);layout.addView(copy);
        layout.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(layout);
        layout.requestApplyInsets();
        start.setOnClickListener(v->{start.setEnabled(false);report.setText("İzole test çalışıyor…");new Thread(this::runProbe).start();});
        copy.setOnClickListener(v->{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("R540 research",latest));});
    }
    private static void need(boolean ok,String error)throws IOException{if(!ok)throw new IOException(error);}
    private static String sha(InputStream in)throws Exception {
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream s=in){byte[] b=new byte[65536];int n;while((n=s.read(b))!=-1)md.update(b,0,n);}
        StringBuilder out=new StringBuilder();for(byte x:md.digest())out.append(String.format(Locale.ROOT,"%02x",x&255));return out.toString();
    }
    private String assetText(String name)throws IOException{
        try(InputStream in=getAssets().open(name); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>8*1024*1024)throw new IOException("metadata size");}
            return out.toString("UTF-8");
        }
    }
    private static Path safe(Path root,String rel)throws IOException {
        need(!rel.isEmpty() && !rel.startsWith("/") && !rel.contains("\\") && !rel.contains("\u0000"),"bad path");
        Path p=root.resolve(rel).normalize();need(p.startsWith(root)&&!p.equals(root),"outside fixture");return p;
    }
    private static void erase(Path dir)throws IOException {
        if(!Files.exists(dir,LinkOption.NOFOLLOW_LINKS))return;
        try(java.util.stream.Stream<Path> stream=Files.walk(dir)){Path[] paths=stream.sorted(Comparator.reverseOrder()).toArray(Path[]::new);for(Path p:paths)Files.deleteIfExists(p);}
    }
    // Raw host inventory never follows symlinks. This detects any mutation
    // of the original root by a copied root, including hidden backing files.
    private static String rawInventory(Path root,Path projected)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(java.util.stream.Stream<Path> stream=Files.walk(root)){
            Path[] entries=stream.sorted().toArray(Path[]::new);
            for(Path p:entries){
                String rel=root.relativize(p).toString();
                String value;
                if(Files.isSymbolicLink(p)){
                    Path target=Files.readSymbolicLink(p);
                    if(projected!=null&&target.isAbsolute()&&root.resolve(".l2s").equals(target.getParent()))
                        target=projected.resolve(".l2s").resolve(target.getFileName());
                    value="L:"+target;
                }
                else if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS))value="D:"+(Os.lstat(p.toString()).st_mode&01777);
                else{
                    need(Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS),"unsupported raw file "+rel);
                    value="F:"+(Os.lstat(p.toString()).st_mode&0777)+":"+Files.size(p)+":"+sha(Files.newInputStream(p));
                }
                md.update((rel+"\u0000"+value+"\u0000").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        StringBuilder out=new StringBuilder();for(byte x:md.digest())out.append(String.format(Locale.ROOT,"%02x",x&255));return out.toString();
    }
    private static void cloneRoot(Path source,Path target)throws Exception{
        List<Path> dirs=new ArrayList<>();
        try(java.util.stream.Stream<Path> stream=Files.walk(source)){
            for(Path p:stream.toArray(Path[]::new)){
                Path dst=target.resolve(source.relativize(p));
                if(Files.isSymbolicLink(p)){
                    Files.createSymbolicLink(dst,Files.readSymbolicLink(p));
                }else if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)){
                    Files.createDirectories(dst);dirs.add(p);
                }else{
                    need(Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS),"unsupported clone file");
                    Files.copy(p,dst,LinkOption.NOFOLLOW_LINKS);
                    Os.chmod(dst.toString(),Os.lstat(p.toString()).st_mode&0777);
                }
            }
        }
        Collections.reverse(dirs);
        for(Path p:dirs)Os.chmod(target.resolve(source.relativize(p)).toString(),Os.lstat(p.toString()).st_mode&01777);
    }
    private Result relocateCheck(List<String> base,Path root,Path temp,String... args)throws Exception{
        List<String> cmd=new ArrayList<>(base);
        cmd.set(cmd.indexOf("-r")+1,root.toString());
        cmd.addAll(Arrays.asList("/bin/sh","/tmp/r540-debs/relocate-check.sh"));
        cmd.addAll(Arrays.asList(args));
        Result result=exec(cmd,root,temp,120);
        need(result.rc==0&&Arrays.asList(result.output.split("\\R")).contains("R540_RELOCATE_"+args[0].toUpperCase(Locale.ROOT)+"=PASS"),"relocation "+args[0]+" rc="+result.rc+" "+result.output);
        return result;
    }
    private void runProbe(){
        StringBuilder log=new StringBuilder("R540_ANDROID_TERMUX_PROOT_V3\nSOURCE="+SOURCE+"\nSDK="+Build.VERSION.SDK_INT+"\nABI="+Arrays.toString(Build.SUPPORTED_ABIS)+"\n");
        Path root=null;
        Path temp=null;
        Path libs=null;
        Path shmDir=null;
        Path clone=null;
        Path moved=null;
        try{
            need(checkSelfPermission(android.Manifest.permission.INTERNET)!=android.content.pm.PackageManager.PERMISSION_GRANTED,"unexpected network permission");
            log.append("INTERNET_PERMISSION=DENIED\n");
            need(Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a"),"ARM64 required");
            Map<String,String> sums=new HashMap<>();
            for(String line:assetText("SHA256SUMS").split("\n")){String[] x=line.trim().split("\\s+");if(x.length==2)sums.put(x[1],x[0]);}
            File nativeDir=new File(getApplicationInfo().nativeLibraryDir);
            File engine=new File(nativeDir,"libtermux-proot.so");
            need(engine.isFile()&&engine.canExecute(),"native launcher missing");
            libs=Files.createTempDirectory(getNoBackupFilesDir().toPath(),"r540-termux-libs-").toRealPath();
            Set<String> names=new HashSet<>();
            for(String row:assetText("native-libs.tsv").split("\n")){
                String[] fields=row.split("\t",-1);
                need(fields.length==3&&fields[0].matches("libtermux-[a-z0-9.-]+\\.so")&&names.add(fields[0])&&fields[2].matches("[a-f0-9]{64}"),"native metadata");
                File lib=new File(nativeDir,fields[0]);
                need(lib.isFile()&&sha(new FileInputStream(lib)).equals(fields[2]),"native digest "+fields[0]);
                if(!fields[1].equals("-")){
                    need(fields[1].matches("lib(?:talloc|android-shmem)\\.so(?:\\.\\d+)*"),"native alias");
                    Files.createSymbolicLink(libs.resolve(fields[1]),lib.toPath());
                }
            }
            need(names.contains("libtermux-proot.so")&&names.contains("libtermux-loader.so"),"native input missing");
            log.append("NATIVE_INPUTS=PASS\n").append(assetText("termux-packages.json")).append("\n");
            nativeSearch=libs.toString()+":"+nativeDir;
            need(sha(getAssets().open("fixture.zip")).equals(sums.get("fixture.zip")),"fixture digest mismatch");
            need(sha(getAssets().open("fixture.json")).equals(sums.get("fixture.json")),"manifest digest mismatch");
            log.append("PACKAGED_INPUTS=PASS\n");
            root=Files.createTempDirectory(getNoBackupFilesDir().toPath(),"r540-probe-").toRealPath();
            temp=Files.createTempDirectory(getNoBackupFilesDir().toPath(),"r540-temp-").toRealPath();
            shmDir=Files.createDirectory(temp.resolve("shm"));
            Os.chmod(shmDir.toString(),0700);
            Files.createDirectory(root.resolve(".l2s"));
            Os.chmod(root.resolve(".l2s").toString(),0700);
            Os.chmod(temp.toString(),0700);
            log.append("PRIVATE_TMPDIR=0700\n");
            JSONArray records=new JSONArray(assetText("fixture.json"));
            Map<String,JSONObject> regular=new HashMap<>();
            List<JSONObject> links=new ArrayList<>();
            List<JSONObject> dirs=new ArrayList<>();
            for(int i=0;i<records.length();i++){
                JSONObject r=records.getJSONObject(i);String rel=r.getString("p");Path p=safe(root,rel);
                if(r.has("link"))links.add(r);
                else if(r.optBoolean("dir")){Files.createDirectories(p);dirs.add(r);}
                else need(regular.put(rel,r)==null,"duplicate");
            }
            long total=0;
            try(ZipInputStream z=new ZipInputStream(getAssets().open("fixture.zip"))){
                ZipEntry e;byte[] b=new byte[65536];
                while((e=z.getNextEntry())!=null){
                    JSONObject r=regular.remove(e.getName());need(r!=null&&!e.isDirectory(),"unexpected zip entry");
                    Path p=safe(root,e.getName());Files.createDirectories(p.getParent());
                    long size=0;
                    try(OutputStream out=Files.newOutputStream(p,StandardOpenOption.CREATE_NEW)){
                        int n;while((n=z.read(b))!=-1){size+=n;total+=n;need(size<=r.getLong("bytes")&&total<=LIMIT,"size limit");out.write(b,0,n);}
                    }
                    need(size==r.getLong("bytes"),"file size");Os.chmod(p.toString(),r.getInt("mode")&0777);
                }
            }
            need(regular.isEmpty(),"missing files");
            for(JSONObject r:links){
                Path p=safe(root,r.getString("p"));String target=r.getString("link");
                need(!target.startsWith("/")&&p.getParent().resolve(target).normalize().startsWith(root),"link outside fixture");
                Files.createDirectories(p.getParent());Os.symlink(target,p.toString());
            }
            for(String d:new String[]{"dev","proc","sys","run","tmp"})Files.createDirectories(root.resolve(d));
            // Owner remains this app UID; retain sticky bits but never setuid/setgid.
            for(JSONObject d:dirs)Os.chmod(safe(root,d.getString("p")).toString(),d.getInt("mode")&01777);
            Os.chmod(root.resolve("tmp").toString(),01777);
            Path debs=root.resolve("tmp/r540-debs");
            Set<String> seen=new HashSet<>();
            long archiveBytes=0;
            for(String row:Files.readAllLines(debs.resolve("plan.tsv"))){
                String[] x=row.split("\\t",-1);
                need(x.length==4 && x[3].matches("[a-f0-9]{64}") && seen.add(x[3]),"invalid plan");
                Path archive=debs.resolve(x[3]+".deb");
                need(Files.isRegularFile(archive,LinkOption.NOFOLLOW_LINKS)&&sha(Files.newInputStream(archive)).equals(x[3]),"archive digest mismatch");
                archiveBytes+=Files.size(archive);
            }
            need(seen.size()==48 && archiveBytes==25022644L,"archive count/size mismatch");
            try(java.util.stream.Stream<Path> files=Files.list(debs)){need(files.filter(p->p.getFileName().toString().endsWith(".deb")).count()==48,"extra archives");}
            log.append("LOCAL_ARCHIVES=48/48 PASS\nARCHIVE_BYTES=").append(archiveBytes).append("\n");
            Result capability=exec(Arrays.asList(engine.getPath(),"--version"),root,temp,60);
            log.append("CAPABILITY_EXIT=").append(capability.rc).append("\n").append(capability.output).append("\n");
            need(capability.rc==0,"version probe failed");
            log.append("LINK2SYMLINK=ENABLED\n");
            List<String> base=Arrays.asList(engine.getPath(),"-0","--link2symlink","--kill-on-exit","-b","/dev/null:/dev/null","-b","/dev/zero:/dev/zero","-b","/dev/random:/dev/random","-b","/dev/urandom:/dev/urandom","-b",shmDir+":/dev/shm","-w","/","-r",root.toString());
            // PRoot needs its private Bionic library path for the host launcher.
            // Give every Linux guest command an independent clean environment.
            base=new ArrayList<>(base);
            base.addAll(Arrays.asList("/usr/bin/env","-i",
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "HOME=/root","USER=root","LOGNAME=root","TMPDIR=/tmp","LC_ALL=C",
                "TERM=dumb","DEBIAN_FRONTEND=noninteractive"));
            for(String tool:new String[]{"usr/bin/env","usr/bin/apt-get","usr/bin/dpkg","usr/bin/dpkg-query"})
                need(Files.isRegularFile(safe(root,tool),LinkOption.NOFOLLOW_LINKS)&&Files.isExecutable(safe(root,tool)),"missing fixture tool "+tool);
            log.append("HOST_FIXTURE_TOOLS=PASS\n");
            List<String> envCheck=new ArrayList<>(base);
            envCheck.addAll(Arrays.asList("/bin/sh","-c",
                "set -eu; printf 'GUEST_PATH=%s\\n' \"$PATH\"; "+
                "test \"$(command -v apt-get)\" = /usr/bin/apt-get; "+
                "test \"$(command -v dpkg)\" = /usr/bin/dpkg; "+
                "test \"$(command -v dpkg-query)\" = /usr/bin/dpkg-query; "+
                "test \"$HOME\" = /root; test \"$TMPDIR\" = /tmp; "+
                "test -z \"${LD_LIBRARY_PATH+x}\"; test -z \"${LD_PRELOAD+x}\"; "+
                "/usr/bin/apt-get --version; /usr/bin/dpkg --version; "+
                "echo R540_TERMUX_GUEST_ENV=PASS"));
            Result guestEnv=exec(envCheck,root,temp,60);
            log.append("GUEST_ENV_EXIT=").append(guestEnv.rc).append("\n").append(guestEnv.output).append("\n");
            need(guestEnv.rc==0&&Arrays.asList(guestEnv.output.split("\\R")).contains("R540_TERMUX_GUEST_ENV=PASS"),"guest environment preflight failed");
            List<String> link=new ArrayList<>(base);link.add("/tmp/r540-debs/link-check");
            Result linked=exec(link,root,temp,60);
            log.append("LINKAT_EXIT=").append(linked.rc).append("\n").append(linked.output).append("\n");
            need(linked.rc==0&&Arrays.asList(linked.output.split("\\R")).contains("R540_PROOT_LINKAT_DIRFD=PASS"),"physical linkat failed");
            List<String> shm=new ArrayList<>(base);
            shm.add("/tmp/r540-debs/shm-probe");
            Result shared=exec(shm,root,temp,60);
            log.append("SHM_EXIT=").append(shared.rc).append("\n").append(shared.output).append("\n");
            boolean shmPass=shared.rc==0&&Arrays.asList(shared.output.split("\\R")).contains("R540_POSIX_SHM=PASS");
            log.append("POSIX_SHM=").append(shmPass?"PASS":"FAIL").append("\n");
            List<String> install=new ArrayList<>(base);
            install.addAll(Arrays.asList("/bin/sh","/tmp/r540-debs/install.sh"));
            Result transaction=exec(install,root,temp,600);
            log.append("APT_EXIT=").append(transaction.rc).append("\n").append(transaction.output).append("\n");
            need(transaction.rc==0&&Arrays.asList(transaction.output.split("\\R")).contains("R540_TXN_48_PACKAGES=PASS"),"physical package transaction failed");
            String[][] hashes={
                {"usr/bin/perl","32b632e848ac6d106042c9628ea5ba3c558791e8bbad3c0b89bd5483e9abcb77"},
                {"usr/lib/aarch64-linux-gnu/perl-base/Fcntl.pm","3f1771fbbfae12cd25acb38f91451791df6625a3eb9d20fc45bf34ae2a2fb7b3"},
                {"usr/lib/aarch64-linux-gnu/perl-base/auto/Fcntl/Fcntl.so","f5a3eccb80264bb18c3a9bc739d32eb64af7e059707aaf1a78c9353fde6174ca"},
                {"usr/lib/aarch64-linux-gnu/perl-base/auto/POSIX/POSIX.so","b5ca35ba9ee9afbda0b39805906ad2c03abf2cb0535c7c3e66034524afb328a3"}
            };
            for(String[] h:hashes)need(sha(Files.newInputStream(safe(root,h[0]))).equals(h[1]),"exact Perl mismatch "+h[0]);
            log.append("EXACT_PERL_BYTES=4/4 PASS\n");
            log.append("R540_ANDROID_48_PACKAGES=PASS\n");
            List<String> fresh=new ArrayList<>(base);
            fresh.addAll(Arrays.asList("/bin/sh","-c","test -z \"$(dpkg --audit)\" && /usr/bin/perl -MFcntl -MPOSIX -MIO::File -MDebconf::Template -MDebconf::Db -e 'print qq(R540_L2S_FRESH_PERL=PASS\\n)'"));
            Result reentry=exec(fresh,root,temp,60);
            log.append("FRESH_EXIT=").append(reentry.rc).append("\n").append(reentry.output).append("\n");
            need(reentry.rc==0&&Arrays.asList(reentry.output.split("\\R")).contains("R540_L2S_FRESH_PERL=PASS"),"fresh process failed");
            need(shmPass,"POSIX shared-memory probe failed");
            log.append("R540_TERMUX_ANDROID_PHYSICAL=PASS\n");
            relocateCheck(base,root,temp,"seed");
            relocateCheck(base,root,temp,"verify","original");
            String before=rawInventory(root,null);
            clone=Files.createTempDirectory(getNoBackupFilesDir().toPath(),"r540-termux-clone-").toRealPath();
            cloneRoot(root,clone);
            need(before.equals(rawInventory(clone,null)),"raw clone mismatch");
            log.append("RAW_CLONE_INVENTORY=PASS\n");
            String expected=rawInventory(root,clone);
            int n=TermuxLinkRebase.rebase(clone,Arrays.asList(root));
            need(n>0&&expected.equals(rawInventory(clone,null)),"exact clone projection mismatch");
            log.append("CLONE_REBASED=").append(n).append("\n");
            relocateCheck(base,clone,temp,"verify","original");
            relocateCheck(base,clone,temp,"mutate");
            relocateCheck(base,clone,temp,"verify","changed");
            need(before.equals(rawInventory(root,null)),"source changed");
            log.append("CLONE_SOURCE_UNCHANGED=PASS\n");
            moved=clone.resolveSibling("r540-termux-moved-"+UUID.randomUUID());
            expected=rawInventory(clone,moved);
            Files.move(clone,moved,StandardCopyOption.ATOMIC_MOVE);
            n=TermuxLinkRebase.rebase(moved,Arrays.asList(clone));
            need(n>0&&expected.equals(rawInventory(moved,null)),"exact move projection mismatch");
            log.append("MOVED_REBASED=").append(n).append("\n");
            relocateCheck(base,moved,temp,"verify","changed");
            need(before.equals(rawInventory(root,null)),"source changed after move");
            need(TermuxLinkRebase.rebase(moved,Arrays.asList(moved))==0,"non-idempotent rebase");
            log.append("RAW_STALE_L2S_LINKS=0\nTERMUX_STORAGE_RELOCATION=PASS\n");
            log.append("R540_ANDROID_PROBE=PASS\n");
        }catch(Exception e){log.append("R540_ANDROID_PROBE=FAIL\nERROR=").append(e.toString()).append("\n");}
        finally{if(moved!=null)try{erase(moved);}catch(Exception e){log.append("MOVED_CLEANUP=FAIL\n");}
            if(clone!=null)try{erase(clone);}catch(Exception e){log.append("CLONE_CLEANUP=FAIL\n");}
            if(libs!=null)try{erase(libs);}catch(Exception e){log.append("LIBS_CLEANUP=FAIL\n");}
            if(root!=null)try{erase(root);}catch(Exception e){log.append("FIXTURE_CLEANUP=FAIL\n");}
            if(temp!=null)try{erase(temp);}catch(Exception e){log.append("TMPDIR_CLEANUP=FAIL\n");}
            log.append("PRODUCTION_ACTIVATION=NO\n");String text=log.toString();
            runOnUiThread(()->{latest=text;report.setText(text);start.setEnabled(true);((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("R540 research",text));});}
    }
    private static class Result{int rc;String output;Result(int r,String o){rc=r;output=o;}}
    private String nativeSearch;
    private Result exec(List<String> cmd,Path root,Path temp,long timeoutSeconds)throws Exception{
        ProcessBuilder pb=new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true);
        pb.environment().remove("LD_PRELOAD");pb.environment().remove("LD_LIBRARY_PATH");
        pb.environment().put("LC_ALL","C");
        pb.environment().put("TMPDIR",temp.toString());
        pb.environment().put("PROOT_TMP_DIR",temp.toString());
        pb.environment().put("PROOT_L2S_DIR",root.resolve(".l2s").toString());
        pb.environment().put("PROOT_LOADER",new File(getApplicationInfo().nativeLibraryDir,"libtermux-loader.so").getPath());
        pb.environment().put("PROOT_LOADER_32",temp.resolve("arm32-not-packaged").toString());
        pb.environment().put("LD_LIBRARY_PATH",nativeSearch);
        pb.environment().remove("PROOT_NO_SECCOMP");
        Process process=pb.start();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        Thread reader=new Thread(()->{try(InputStream in=process.getInputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){synchronized(out){out.write(b,0,n);if(out.size()>131072){byte[] all=out.toByteArray();out.reset();out.write(all,all.length-65536,65536);}}}}catch(IOException ignored){}});
        reader.setDaemon(true);reader.start();
        try{boolean done=process.waitFor(timeoutSeconds,TimeUnit.SECONDS);if(!done)process.destroyForcibly();reader.join(2000);synchronized(out){return new Result(done?process.exitValue():124,out.toString("UTF-8"));}}finally{if(process.isAlive())process.destroyForcibly();}
    }
}
