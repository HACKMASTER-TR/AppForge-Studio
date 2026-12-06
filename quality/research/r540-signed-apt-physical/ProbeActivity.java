package com.appforge.research.r540.signedaptphysical3;
import com.appforge.studio.build.R540SignedAptPhysicalBridge;
import com.appforge.studio.terminal.R540TermuxLaunchContract;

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
        start=new Button(this);start.setText("R540 imzalı APT fiziksel testi");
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
    private Result relocateCheck(List<String> base,Path root,Path temp,String... args)throws Exception{
        List<String> cmd=new ArrayList<>(base);
        cmd.addAll(Arrays.asList("/bin/sh","/tmp/r540-debs/relocate-check.sh"));
        cmd.addAll(Arrays.asList(args));
        Result result=exec(cmd,root,temp,120);
        need(result.rc==0&&Arrays.asList(result.output.split("\\R")).contains("R540_RELOCATE_"+args[0].toUpperCase(Locale.ROOT)+"=PASS"),"relocation "+args[0]+" rc="+result.rc+" "+result.output);
        return result;
    }
    private Path seedSignedInputs(Path root,Path temp,Path debs,Map<String,String> sums)throws Exception{
        need(sha(getAssets().open("signed-input.zip")).equals(sums.get("signed-input.zip")),"signed input digest");
        Path store=root.resolve("opt/appforge-device/apt-snapshot-v1/arm64-20261018T000000Z");
        Path lists=Files.createDirectories(store.resolve("lists"));
        Path archives=Files.createDirectories(store.resolve("archives"));
        Path work=Files.createDirectory(temp.resolve("signed-workspace"));
        Path runtime=Files.createDirectory(work.resolve("runtime"));
        Files.createDirectories(root.resolve("workspace"));
        Set<String> expected=new HashSet<>();
        for(String suite:new String[]{"noble","noble-updates","noble-security","noble-backports"}){
            String prefix="lists/snapshot.ubuntu.com_ubuntu_20261018T000000Z_dists_"+suite+"_";
            expected.add(prefix+"InRelease");
            for(String component:new String[]{"main","restricted","universe","multiverse"})
                expected.add(prefix+component+"_binary-arm64_Packages");
        }
        for(String script:new String[]{"apt-snapshot-lock.sh","apt-snapshot-profile.tsv","apt-module-packages-v1.tsv","signed-probe.sh"})
            expected.add("runtime/"+script);
        long total=0;
        try(ZipInputStream z=new ZipInputStream(getAssets().open("signed-input.zip"))){
            ZipEntry e;byte[] buf=new byte[65536];
            while((e=z.getNextEntry())!=null){
                String name=e.getName();
                need(expected.remove(name)&&!e.isDirectory(),"unexpected signed input "+name);
                Path target=name.startsWith("lists/")?lists.resolve(name.substring(6)):runtime.resolve(name.substring(8));
                long size=0;
                try(OutputStream o=Files.newOutputStream(target,StandardOpenOption.CREATE_NEW)){
                    int n;while((n=z.read(buf))!=-1){size+=n;total+=n;need(size<=128L*1024*1024&&total<=1024L*1024*1024,"signed input limit");o.write(buf,0,n);}
                }
            }
        }
        need(expected.isEmpty(),"missing signed inputs");
        // The actual signed-cache admission will seed archives, not this fixture extractor.
        need(Files.list(archives).count()==0,"unexpected preseeded archives");
        return work;
    }
    private void runProbe(){
        StringBuilder log=new StringBuilder("R540_ANDROID_TERMUX_SIGNED_APT_V3\nSOURCE="+SOURCE+"\nSDK="+Build.VERSION.SDK_INT+"\nABI="+Arrays.toString(Build.SUPPORTED_ABIS)+"\n");
        Path root=null;
        Path temp=null;
        Path libs=null;
        Path shmDir=null;
        Path runHome=null;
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
            verifiedNative=R540TermuxLaunchContract.verifyNative(nativeDir.getCanonicalFile(),libs.toFile(),assetText("native-libs.tsv"));
            log.append("NATIVE_INPUTS=PASS\n").append(assetText("termux-packages.json")).append("\n");
            log.append("R540_SHARED_NATIVE_CONTRACT=PASS\n");
            need(sha(getAssets().open("fixture.zip")).equals(sums.get("fixture.zip")),"fixture digest mismatch");
            need(sha(getAssets().open("fixture.json")).equals(sums.get("fixture.json")),"manifest digest mismatch");
            log.append("PACKAGED_INPUTS=PASS\n");
            runHome=Files.createTempDirectory(getNoBackupFilesDir().toPath(),"r540-stable-run-").toRealPath();
            temp=Files.createTempDirectory(getNoBackupFilesDir().toPath(),"r540-temp-").toRealPath();
            stable=R540SignedAptPhysicalBridge.create(this,runHome.toFile(),temp.toFile(),verifiedNative);
            root=stable.getRoot().toPath();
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
            Path signedWork=seedSignedInputs(root,temp,debs,sums);
            log.append("R540_SIGNED_INPUTS_STAGED=PASS\n");
            stable.begin(log);
            stable.authorizeSignedCache(debs.toFile(),log);
            Result capability=exec(Arrays.asList("--version"),root,temp,60);
            log.append("CAPABILITY_EXIT=").append(capability.rc).append("\n").append(capability.output).append("\n");
            need(capability.rc==0,"version probe failed");
            log.append("LINK2SYMLINK=ENABLED\n");
            List<String> base=Collections.emptyList();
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
            install.addAll(Arrays.asList("/bin/sh","/workspace/runtime/signed-probe.sh"));
            R540SignedAptPhysicalBridge.Result signedResult=stable.executeSignedApt(signedWork.toFile(),log);
            Result transaction=new Result(signedResult.getRc(),signedResult.getOutput());
            log.append("APT_EXIT=").append(transaction.rc).append("\n").append(transaction.output).append("\n");
            need(transaction.rc==0&&Arrays.asList(transaction.output.split("\\R")).contains("R540_SIGNED_APT_GUEST=PASS"),"physical package transaction failed");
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
            Files.createDirectories(root.resolve("workspace"));
            Path work=Files.createDirectory(temp.resolve("workspace-test"));
            Result workTest=exec(Arrays.asList("/bin/sh","-c","set -eu; test \"$PWD\" = /workspace; printf '%s' offline-workspace > proof.txt; echo R540_TERMUX_WORKSPACE=PASS"),root,temp,60,work.toFile());
            log.append("WORKSPACE_EXIT=").append(workTest.rc).append("\n").append(workTest.output).append("\n");
            need(workTest.rc==0&&workTest.output.contains("R540_TERMUX_WORKSPACE=PASS")&&
                new String(Files.readAllBytes(work.resolve("proof.txt")),java.nio.charset.StandardCharsets.UTF_8).equals("offline-workspace"),"workspace bind failed");
            relocateCheck(base,root,temp,"seed");
            relocateCheck(base,root,temp,"verify","original");
            stable.finish(log);
            log.append("R540_ANDROID_PROBE=PASS\n");
        }catch(Throwable e){log.append("R540_ANDROID_PROBE=FAIL\nERROR=").append(e.toString()).append("\n");
            java.io.StringWriter trace=new java.io.StringWriter();
            e.printStackTrace(new java.io.PrintWriter(trace));
            log.append("R87_FAILURE_TRACE_BEGIN\n").append(trace.toString()).append("R87_FAILURE_TRACE_END\n");
        }
        finally{
            if(stable!=null)try{stable.close();}catch(Exception e){log.append("STABLE_CLOSE=FAIL\n");}
            stable=null;
            if(libs!=null)try{erase(libs);}catch(Exception e){log.append("LIBS_CLEANUP=FAIL\n");}
            if(runHome!=null)try{erase(runHome);}catch(Exception e){log.append("FIXTURE_CLEANUP=FAIL\n");}
            if(temp!=null)try{erase(temp);}catch(Exception e){log.append("TMPDIR_CLEANUP=FAIL\n");}
            log.append("PRODUCTION_ACTIVATION=NO\n");String text=log.toString();
            runOnUiThread(()->{latest=text;report.setText(text);start.setEnabled(true);((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("R540 research",text));});}
    }
    private static class Result{int rc;String output;Result(int r,String o){rc=r;output=o;}}
    private R540TermuxLaunchContract.VerifiedNative verifiedNative;
    private R540SignedAptPhysicalBridge stable;
    private Result exec(List<String> cmd,Path root,Path temp,long timeoutSeconds)throws Exception{
        return exec(cmd,root,temp,timeoutSeconds,null);
    }
    private Result exec(List<String> cmd,Path root,Path temp,long timeoutSeconds,File workspace)throws Exception{
        need(stable!=null && stable.getRoot().toPath().equals(root),"not the candidate root");
        R540SignedAptPhysicalBridge.Result result=stable.execute(cmd,timeoutSeconds,workspace);
        return new Result(result.getRc(),result.getOutput());
    }
}
