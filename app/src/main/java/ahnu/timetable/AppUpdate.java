package ahnu.timetable;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** A user-initiated download from this project's GitHub Releases only. */
final class AppUpdate {
    private static final String REPO="Blizzard311/AHNU-class";
    static final String ASSET="AHNU-class.apk";
    private static final long MAX_APK=100L*1024*1024;
    private static final int MAX_JSON=4*1024*1024;
    static File apk(Context c){return new File(c.getCacheDir(),"ahnu-verified-update.apk");}
    static final class Candidate {
        final String version,download,digest;
        final long size;
        Candidate(String version,String download,String digest,long size){
            this.version=version;this.download=download;this.digest=digest;this.size=size;
        }
    }
    static Candidate latest(Context c)throws Exception{
        HttpsURLConnection h=connect("https://api.github.com/repos/"+REPO+"/releases/latest");
        try{
            if(h.getResponseCode()==404)throw new IOException("没有可匿名访问的正式版本");
            require(h.getResponseCode()==200,"暂时无法检查更新，请稍后再试");
            JSONObject release;
            try(InputStream in=h.getInputStream()){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                transfer(in,bytes,MAX_JSON,null);
                release=new JSONObject(bytes.toString(StandardCharsets.UTF_8.name()));
            }
            String tag=release.optString("tag_name");
            require(!release.optBoolean("draft")&&!release.optBoolean("prerelease")&&tag.matches("v[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}"),"发布版本号无法识别");
            String current=installed(c).versionName, next=tag.substring(1);
            if(compare(next,current)<=0)return null;
            JSONArray assets=release.getJSONArray("assets");
            for(int i=0;i<assets.length();i++){
                JSONObject asset=assets.getJSONObject(i);
                if(!ASSET.equals(asset.optString("name")))continue;
                String expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+ASSET;
                long size=asset.optLong("size");
                String digest=asset.optString("digest").toLowerCase(Locale.ROOT);
                require(expected.equals(asset.optString("browser_download_url"))&&digest.matches("sha256:[a-f0-9]{64}")&&size>0&&size<=MAX_APK,
                    "安装包下载地址、大小或 SHA-256 缺失");
                return new Candidate(next,expected,digest.substring(7),size);
            }
            throw new IOException("新版尚未附上正式安装包");
        }finally{h.disconnect();}
    }
    static void download(Context c,Candidate candidate)throws Exception{
        File target=apk(c), temp=File.createTempFile("ahnu-update-", ".apk",c.getCacheDir());
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            HttpsURLConnection h=connect(candidate.download);
            try{
                require(h.getResponseCode()==200,"安装包下载失败");
                try(InputStream in=h.getInputStream();OutputStream out=new FileOutputStream(temp)){
                    require(transfer(in,out,candidate.size,digest)==candidate.size,"安装包下载未完成");
                }
            }finally{h.disconnect();}
            StringBuilder hex=new StringBuilder();
            for(byte x:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",x&255));
            require(candidate.digest.equals(hex.toString()),"安装包校验失败，未安装");
            verify(c,temp,candidate.version);
            if(target.exists())require(target.delete(),"无法更新下载缓存");
            require(temp.renameTo(target),"无法保存安装包");
        }finally{temp.delete();}
    }
    static void verify(Context c,File file,String expected)throws Exception{
        PackageInfo old=installed(c);
        PackageInfo next=c.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
        require(next!=null&&old.packageName.equals(next.packageName)&&old.getLongVersionCode()<next.getLongVersionCode()
            &&(expected==null||expected.equals(next.versionName))&&old.signingInfo!=null&&next.signingInfo!=null,
            "安装包不是当前应用的较新正式版本");
        Signature[] a=old.signingInfo.getApkContentsSigners(), b=next.signingInfo.getApkContentsSigners();
        require(a!=null&&b!=null&&a.length>0&&a.length==b.length&&Arrays.asList(a).containsAll(Arrays.asList(b)),
            "安装包签名与已安装版本不一致");
    }
    private static PackageInfo installed(Context c)throws Exception{
        return c.getPackageManager().getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
    }
    static int compare(String a,String b)throws IOException{
        require(a!=null&&b!=null&&a.matches("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}")
            &&b.matches("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}"),"当前版本无法比较");
        String[] x=a.split("\\."),y=b.split("\\.");
        for(int i=0;i<3;i++){int v=Integer.compare(Integer.parseInt(x[i]),Integer.parseInt(y[i]));if(v!=0)return v;}
        return 0;
    }
    private static HttpsURLConnection connect(String address)throws Exception{
        URL url=new URL(address);
        for(int i=0;i<5;i++){
            String host=url.getHost().toLowerCase(Locale.ROOT);
            require("https".equals(url.getProtocol())&&url.getUserInfo()==null&&(url.getPort()==-1||url.getPort()==443)
                &&(host.equals("api.github.com")||host.equals("github.com")||host.equals("release-assets.githubusercontent.com")||host.equals("objects.githubusercontent.com")),
                "下载跳转到了不受信任的地址");
            HttpsURLConnection h=(HttpsURLConnection)url.openConnection();
            h.setInstanceFollowRedirects(false);h.setConnectTimeout(12000);h.setReadTimeout(20000);
            h.setRequestProperty("User-Agent","AHNU-class");
            int status;
            try{status=h.getResponseCode();}catch(Exception e){h.disconnect();throw e;}
            if(status<300||status>=400)return h;
            String next=h.getHeaderField("Location");h.disconnect();
            require(next!=null,"更新地址不可用");
            url=new URL(url,next);
        }
        throw new IOException("更新地址跳转过多");
    }
    private static long transfer(InputStream in,OutputStream out,long limit,MessageDigest digest)throws IOException{
        byte[] buffer=new byte[16384];long total=0;int n;
        while((n=in.read(buffer))!=-1){
            total+=n;require(total<=limit,"下载文件超出允许大小");
            out.write(buffer,0,n);if(digest!=null)digest.update(buffer,0,n);
        }
        return total;
    }
    private static void require(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
}
