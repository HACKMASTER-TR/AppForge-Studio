// R543 research launcher. Signed footer compatibility is not signature trust; not release admitted.
using System;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Collections.Generic;

internal static class Launcher {
    static readonly byte[] Footer = Encoding.ASCII.GetBytes("APPFORGE-EXE-V1!");
    static readonly byte[] ArchiveMagic = Encoding.ASCII.GetBytes("AFHOSTZIP01!");
    static readonly byte[] PayloadMagic = Encoding.ASCII.GetBytes("AFEXEP01");
    const long MaxZip = 1024L * 1024 * 1024;
    const long MaxExtract = 2L * 1024 * 1024 * 1024;
    static void Require(bool ok, string message) { if (!ok) throw new InvalidDataException(message); }
    static byte[] Read(FileStream stream, long offset, int count) {
        Require(offset >= 0 && offset <= stream.Length - count, "Invalid offset");
        byte[] data = new byte[count]; stream.Position = offset;
        int n = 0; while (n < count) { int k = stream.Read(data, n, count-n); Require(k>0,"Unexpected EOF"); n+=k; }
        return data;
    }
    static bool Equal(byte[] a, byte[] b) {
        if (a.Length != b.Length) return false;
        int diff=0; for(int i=0;i<a.Length;i++) diff |= a[i]^b[i]; return diff==0;
    }
    static long BigLength(byte[] data) {
        Require(data.Length==8 && data[0]<128,"Invalid length");
        long result=0; foreach(byte b in data) result=(result<<8)|b; return result;
    }
    static void CopyBounded(Stream source, Stream dest, long count) {
        byte[] buffer=new byte[1024*1024];
        while(count>0) { int n=source.Read(buffer,0,(int)Math.Min(buffer.Length,count)); Require(n>0,"Truncated archive"); dest.Write(buffer,0,n); count-=n; }
    }
    static void Extract(string zip, string root) {
        string prefix=Path.GetFullPath(root)+Path.DirectorySeparatorChar;
        var seen=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        long total=0; int count=0;
        using(var archive=ZipFile.OpenRead(zip)) {
            foreach(var entry in archive.Entries) {
                Require(++count<=20000,"Entry count limit");
                string name=entry.FullName.Replace('\\','/');
                bool directory=name.EndsWith("/",StringComparison.Ordinal);
                name=name.TrimEnd('/');
                Require(name.Length>0 && !name.StartsWith("/") && name.IndexOf(':')<0,"Unsafe path");
                foreach(string part in name.Split('/')) {
                    Require(part.Length>0 && part!="." && part!=".." && !part.EndsWith(".") && !part.EndsWith(" ") &&
                        part.IndexOfAny(Path.GetInvalidFileNameChars())<0,"Unsafe path component");
                    string device=part.Split('.')[0].ToUpperInvariant();
                    Require(device!="CON" && device!="PRN" && device!="AUX" && device!="NUL" &&
                        !System.Text.RegularExpressions.Regex.IsMatch(device, "^(COM|LPT)[0-9]$"),"Reserved path");
                }
                int attrs=entry.ExternalAttributes;
                Require((attrs & 0x400)==0 && ((attrs>>16)&0xf000)!=0xa000,"Link entry");
                string dest=Path.GetFullPath(Path.Combine(root,name.Replace('/',Path.DirectorySeparatorChar)));
                Require(dest.StartsWith(prefix,StringComparison.OrdinalIgnoreCase) && seen.Add(dest),"Duplicate or escaping path");
                if(directory) { Require(entry.Length==0,"Directory data"); Directory.CreateDirectory(dest); continue; }
                Require(entry.Length>=0 && entry.Length<=MaxExtract-total,"Archive expansion limit"); total+=entry.Length;
                Directory.CreateDirectory(Path.GetDirectoryName(dest));
                using(var input=entry.Open()) using(var output=new FileStream(dest,FileMode.CreateNew,FileAccess.Write,FileShare.None)) {
                    CopyBounded(input,output,entry.Length);
                    Require(input.ReadByte()==-1,"Entry length mismatch");
                }
            }
        }
    }
    static string Sha(string path) {
        using(var stream=File.OpenRead(path)) using(var sha=SHA256.Create())
            return BitConverter.ToString(sha.ComputeHash(stream)).Replace("-","").ToLowerInvariant();
    }
    static long ProjectEnd(FileStream input) {
        long physical=input.Length;
        Require(Equal(Read(input,0,2),new byte[]{0x4d,0x5a}),"MZ header");
        long pe=BitConverter.ToUInt32(Read(input,0x3c,4),0);
        Require(pe>=64 && pe<=physical-24,"PE offset");
        Require(Equal(Read(input,pe,4),new byte[]{0x50,0x45,0,0}),"PE signature");
        int size=BitConverter.ToUInt16(Read(input,pe+20,2),0);
        long optional=pe+24;
        Require(size>=2 && optional<=physical-size,"Optional header");
        int magic=BitConverter.ToUInt16(Read(input,optional,2),0);
        int directory=magic==0x20b?112:magic==0x10b?96:0;
        Require(directory!=0 && size>=directory+40,"Security directory");
        Require(BitConverter.ToUInt32(Read(input,optional+directory-4,4),0)>=5,"Directory count");
        long offset=BitConverter.ToUInt32(Read(input,optional+directory+32,4),0);
        long length=BitConverter.ToUInt32(Read(input,optional+directory+36,4),0);
        long logical=physical;
        int maxPad=0;
        if(offset!=0 || length!=0) {
            Require(offset>=optional+size && offset%8==0 && length>=8 && length==physical-offset,"Certificate table bounds");
            long cursor=offset;
            while(cursor<physical) {
                Require(physical-cursor>=8,"Certificate record header");
                long record=BitConverter.ToUInt32(Read(input,cursor,4),0);
                Require(record>=8 && record<=physical-cursor,"Certificate record length");
                long aligned=(record+7)&~7L;
                Require(aligned<=physical-cursor,"Certificate record alignment");
                cursor+=aligned;
            }
            logical=offset; maxPad=7;
        }
        for(int pad=0;pad<=maxPad;pad++) {
            long end=logical-pad;
            if(end<Footer.Length+8) continue;
            bool zero=true;
            if(pad>0) foreach(byte b in Read(input,end,pad)) if(b!=0) zero=false;
            if(zero && Equal(Read(input,end-Footer.Length,Footer.Length),Footer)) return end;
        }
        throw new InvalidDataException("Project footer missing");
    }
    static int Main() {
        string root=null;
        try {
            string self=Path.GetFullPath(Assembly.GetExecutingAssembly().Location);
            string temp=Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            Require(!String.IsNullOrWhiteSpace(temp),"Local application data unavailable");
            // Each invocation owns a fresh private work directory; no shared cache.
            root=Path.Combine(temp,"AppForgeStudio","ResearchLauncher-"+Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(root);
            Console.WriteLine("R543_LAUNCH_ROOT="+root);
            string zip=Path.Combine(root,"runtime.zip");
            using(var input=new FileStream(self,FileMode.Open,FileAccess.Read,FileShare.Read)) {
                long end=ProjectEnd(input);
                long payload=BigLength(Read(input,end-Footer.Length-8,8));
                Require(payload>=12 && payload<=512L*1024*1024,"Payload limit");
                long payloadStart=end-Footer.Length-8-payload;
                Require(Equal(Read(input,payloadStart,PayloadMagic.Length),PayloadMagic),"Project header");
                long trailer=payloadStart-ArchiveMagic.Length;
                Require(Equal(Read(input,trailer,ArchiveMagic.Length),ArchiveMagic),"Runtime trailer");
                long zipSize=BigLength(Read(input,trailer-8,8));
                Require(zipSize>0 && zipSize<=MaxZip,"Runtime archive size");
                long zipStart=trailer-8-zipSize;
                Require(zipStart>0,"Runtime archive offset");
                input.Position=zipStart;
                using(var output=new FileStream(zip,FileMode.CreateNew,FileAccess.Write,FileShare.None)) CopyBounded(input,output,zipSize);
            }
            Require(String.Equals(Sha(zip),RuntimePin.Sha256,StringComparison.Ordinal),"Runtime archive integrity");
            string runtime=Path.Combine(root,"runtime");
            Directory.CreateDirectory(runtime); Extract(zip,runtime); File.Delete(zip);
            string exe=Path.Combine(runtime,"electron.exe");
            Require(File.Exists(exe) && File.Exists(Path.Combine(runtime,"resources","app.asar")),"Runtime incomplete");
            var info=new ProcessStartInfo(exe);
            info.UseShellExecute=false; info.WorkingDirectory=runtime;
            info.EnvironmentVariables["PORTABLE_EXECUTABLE_FILE"]=self;
            using(var process=Process.Start(info)) { Require(process!=null,"Cannot start runtime"); Console.WriteLine("R543_CHILD_PID="+process.Id); process.WaitForExit(); return process.ExitCode; }
        } catch(Exception e) { Console.Error.WriteLine("R543_LAUNCHER_ERROR="+e.Message); return 1; }
        finally {
            if(root!=null) {
                for(int retry=0;retry<20;retry++) {
                    try { Directory.Delete(root,true); break; }
                    catch(IOException) { System.Threading.Thread.Sleep(250); }
                    catch(UnauthorizedAccessException) { System.Threading.Thread.Sleep(250); }
                }
                if(Directory.Exists(root)) Console.Error.WriteLine("R543_LAUNCH_CLEANUP_FAILED="+root);
            }
        }
    }
}
