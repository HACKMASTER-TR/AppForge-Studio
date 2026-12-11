// Candidate-only archive verification using the already admitted JDK 17.
// No dependency on Python, network, external ZIP extraction or new packages.
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

class R547ExpoArchiveCheck {
    static final long PAGE=16384, LIMIT=256L*1024*1024;
    static final Pattern APK=Pattern.compile("lib/(arm64-v8a|x86_64)/[^/]+\\.so");
    static final Pattern AAB=Pattern.compile("[^/]+/lib/(arm64-v8a|x86_64)/[^/]+\\.so");
    static void require(boolean ok,String message) throws IOException {if(!ok)throw new IOException(message);}
    static ByteBuffer le(byte[] b){return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);}
    static int u16(ByteBuffer b,int at){return Short.toUnsignedInt(b.getShort(at));}
    static long u32(ByteBuffer b,int at){return Integer.toUnsignedLong(b.getInt(at));}
    static byte[] exact(InputStream in,int n)throws IOException {
        byte[] b=in.readNBytes(n);require(b.length==n,"truncated input");return b;
    }
    static String quote(String s){
        StringBuilder b=new StringBuilder("\"");
        for(char ch:s.toCharArray()){
            if(ch=='"'||ch=='\\')b.append('\\').append(ch);
            else if(ch<32)b.append(String.format(Locale.ROOT,"\\u%04x",(int)ch));
            else b.append(ch);
        }return b.append('"').toString();
    }
    static String loads(InputStream in,long size,int machine)throws IOException {
        require(size>=64&&size<=LIMIT,"native size out of bounds");
        byte[] h=exact(in,64);ByteBuffer b=le(h);
        require(Arrays.equals(Arrays.copyOf(h,7),new byte[]{127,69,76,70,2,1,1}),"not little-endian ELF64");
        require(u16(b,16)==3&&u16(b,18)==machine&&u32(b,20)==1,"ELF type/machine/version mismatch");
        long off=b.getLong(32);int count=u16(b,56);
        require(u16(b,52)==64&&u16(b,54)==56&&count>0&&count<4096&&off>=64&&off<=size-56L*count,"invalid program header table");
        in.skipNBytes(off-64);
        List<String> rows=new ArrayList<>();
        for(int i=0;i<count;i++){
            ByteBuffer p=le(exact(in,56));
            if(u32(p,0)!=1)continue;
            long pos=p.getLong(8),va=p.getLong(16),fs=p.getLong(32),ms=p.getLong(40),al=p.getLong(48);
            require(pos>=0&&fs>=0&&pos<=size&&fs<=size-pos&&Long.compareUnsigned(fs,ms)<=0,"PT_LOAD range invalid");
            require(Long.compareUnsigned(va+ms,va)>=0,"PT_LOAD virtual range overflow");
            require(al>=PAGE&&(al&(al-1))==0&&Long.remainderUnsigned(pos,al)==Long.remainderUnsigned(va,al),"PT_LOAD alignment/congruence invalid: "+al);
            rows.add("{\"alignment\":"+al+",\"offset\":"+pos+",\"vaddr\":"+Long.toUnsignedString(va)+"}");
        }
        require(!rows.isEmpty(),"no PT_LOAD");return "["+String.join(",",rows)+"]";
    }
    static String integrity(ZipFile zip,ZipEntry e,boolean hash)throws Exception {
        require(e.getSize()>=0&&e.getCrc()>=0,"missing ZIP size/CRC");
        if(hash)require(e.getSize()>0&&e.getSize()<=LIMIT,"native size out of bounds");
        CRC32 crc=new CRC32();MessageDigest sha=hash?MessageDigest.getInstance("SHA-256"):null;
        long n=0;byte[] buf=new byte[65536];
        try(InputStream in=zip.getInputStream(e)){
            for(int k;(k=in.read(buf))!=-1;){n=Math.addExact(n,k);require(n<=e.getSize(),"ZIP size mismatch");crc.update(buf,0,k);if(hash)sha.update(buf,0,k);}
        }
        require(n==e.getSize()&&crc.getValue()==e.getCrc(),"ZIP CRC/size mismatch: "+e.getName());
        return hash?HexFormat.of().formatHex(sha.digest()):"";
    }
    static void audit(Path file,Path report,Path zipalign)throws Exception {
        String filename=file.getFileName().toString();
        boolean apk=filename.endsWith(".apk");
        require(apk||filename.endsWith(".aab"),"APK/AAB required");
        require(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&Files.size(file)>0,"invalid archive");
        Pattern pattern=apk?APK:AAB;
        List<String> libs=new ArrayList<>();Set<String> names=new HashSet<>();
        String prefix=apk?"":"base/";
        boolean hbc=false,hermes=false;
        try(ZipFile zip=new ZipFile(file.toFile())){
            Enumeration<? extends ZipEntry> entries=zip.entries();
            while(entries.hasMoreElements()){
                ZipEntry e=entries.nextElement();String name=e.getName();
                require(names.add(name),"duplicate ZIP entry: "+name);
                Matcher m=pattern.matcher(name);boolean nativeLib=m.matches();
                String sha=integrity(zip,e,nativeLib);
                if(nativeLib){
                    try(InputStream in=zip.getInputStream(e)){
                        String segments=loads(in,e.getSize(),m.group(1).equals("arm64-v8a")?183:62);
                        libs.add("{\"name\":"+quote(name)+",\"sha256\":"+quote(sha)+",\"loads\":"+segments+"}");
                    }
                }
                if(name.equals(prefix+"assets/index.android.bundle")){
                    try(InputStream in=zip.getInputStream(e)){
                        byte[] b=exact(in,12);
                        require(HexFormat.of().formatHex(b,0,8).equals("c61fbc03c103191f")&&le(b).getInt(8)==99,"Hermes bytecode header/version mismatch");
                        hbc=true;
                    }
                }
                if(name.equals(prefix+"lib/arm64-v8a/libhermesvm.so")||name.equals(prefix+"lib/arm64-v8a/libhermes.so"))hermes=true;
            }
        }
        require(!libs.isEmpty(),"no valid 64-bit native library");require(hbc&&hermes,"Hermes bundle/runtime missing");
        if(apk){
            require(zipalign!=null&&Files.isExecutable(zipalign),"zipalign missing");
            require(new ProcessBuilder(zipalign.toString(),"-c","-P","16","-v","4",file.toString()).inheritIO().start().waitFor()==0,"zipalign rejected APK");
        }
        String json="{\"kind\":"+quote(apk?"apk":"aab")+",\"file\":"+quote(filename)+",\"libraries\":["+String.join(",",libs)+"],\"errors\":[],\"zipAlignment\":"+quote(apk?"PASS":"NOT_RUN")+",\"bundleConfig\":"+quote(apk?"NOT_RUN":"PENDING_BUNDLETOOL_VERIFICATION")+"}\n";
        Files.writeString(report,json,StandardOpenOption.CREATE_NEW);
        System.out.println("R545_ELF16K=PASS "+filename+" count="+libs.size());
        System.out.println("APPFORGE_R547_EXPO_ZIP_CRC_HERMES=PASS "+filename+" HBC=99");
    }
    public static void main(String[] args)throws Exception {
        if(args.length==1&&args[0].equals("--preflight")){
            require(Runtime.version().feature()>=17,"JDK 17 required");
            require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new byte[0])).equals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),"SHA256 unavailable");
            System.out.println("APPFORGE_R547_EXPO_ARCHIVE_PREFLIGHT=PASS");return;
        }
        require(args.length==3||args.length==4,"usage: audit archive report [zipalign]");
        require(args[0].equals("audit"),"unknown command");
        audit(Path.of(args[1]),Path.of(args[2]),args.length==4?Path.of(args[3]):null);
    }
}
