package ahnu.timetable;
import android.content.Context;
import android.content.pm.PackageInfo;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

public final class UpdateOfflineTest {
 static final String PKG="io.github.blizzard311.kexu.mobile";
 static final String API="https://api.github.com/repos/Blizzard311/AHNU-class/releases/latest";
 static final String LINK="https://github.com/Blizzard311/AHNU-class/releases/download/v0.6.2/AHNU-class.apk";
 static final String ASSET="https://release-assets.githubusercontent.com/demo/file";
 static int passed;
 interface Checked {void run()throws Exception;}
 static void check(boolean x){if(!x)throw new AssertionError("check "+(passed+1));passed++;}
 static void rejects(Checked attempt)throws Exception{
  try{attempt.run();throw new AssertionError("failure was not rejected");}catch(IOException expected){passed++;}
 }
 static Map<String,Reply> replies=new HashMap<>();
 static class Reply {
  final int code;final String next;final byte[] bytes;
  Reply(int code,String next,byte[] bytes){this.code=code;this.next=next;this.bytes=bytes;}
 }
 static final class Fake extends HttpsURLConnection {
  final Reply reply;
  Fake(URL url,Reply r){super(url);reply=r;}
  public void connect(){} public boolean usingProxy(){return false;} public void disconnect(){}
  public int getResponseCode(){return reply.code;}
  public String getHeaderField(String key){return key.equals("Location")?reply.next:null;}
  public InputStream getInputStream(){return new ByteArrayInputStream(reply.bytes);}
  public String getCipherSuite(){return "offline";}
  public Certificate[] getLocalCertificates(){return null;}
  public Certificate[] getServerCertificates(){return null;}
 }
 static JSONObject asset(String link,String digest,long length)throws JSONException {
  return new JSONObject().put("name","AHNU-class.apk").put("browser_download_url",link).put("digest",digest).put("size",length);
 }
 static void release(String tag,boolean draft,boolean pre,JSONObject... files)throws JSONException{
  var json=new JSONObject().put("tag_name",tag).put("draft",draft).put("prerelease",pre).put("assets",new JSONArray(Arrays.asList(files)));
  replies.put(API,new Reply(200,null,json.toString().getBytes(StandardCharsets.UTF_8)));
 }
 static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
 public static void main(String[] argv)throws Exception {
  URL.setURLStreamHandlerFactory(proto->{
   if(!proto.equals("https"))return null;
   return new URLStreamHandler(){
    protected URLConnection openConnection(URL url)throws IOException{
     Reply r=replies.get(url.toExternalForm());
     if(r==null)throw new AssertionError("Unexpected network destination");
     return new Fake(url,r);
    }
   };
  });
  Context c=new Context(Files.createTempDirectory("ahnu-update-test-").toFile());
  c.pm.old=new PackageInfo(PKG,"0.6.1",9,"test-key");
  c.pm.archive=new PackageInfo(PKG,"0.6.2",10,"test-key");
  byte[] payload=Files.readAllBytes(Path.of(argv[0]));
  String digest="sha256:"+sha(payload);
  JSONObject good=asset(LINK,digest,payload.length);
  release("v0.6.2",false,false,good);
  var next=AppUpdate.latest(c);
  check(next!=null&&next.version.equals("0.6.2")&&next.size==payload.length);
  replies.put(LINK,new Reply(302,ASSET,new byte[0]));
  replies.put(ASSET,new Reply(200,null,payload));
  List<Integer> progress=new ArrayList<>();
  AppUpdate.download(c,next,progress::add);
  check(!progress.isEmpty()&&progress.get(progress.size()-1)==100);
  check(AppUpdate.compare("0.10.0","0.9.9")>0);
  check(AppUpdate.compare("1.0.0","0.99.99")>0);
  check(AppUpdate.compare("1.0.2","1.0.10")<0);
  rejects(()->AppUpdate.compare("1.2.beta","1.2.0"));
  AppUpdate.verifyCached(c,"0.6.2",sha(payload),payload.length);passed++;
  rejects(()->AppUpdate.verifyCached(c,"0.6.2","0".repeat(64),payload.length));
  rejects(()->AppUpdate.verifyCached(c,"0.6.2",sha(payload),payload.length+1));
  c.pm.archive.applicationInfo.minSdkVersion=36;
  rejects(()->AppUpdate.download(c,next));
  c.pm.archive.applicationInfo.minSdkVersion=28;
  rejects(()->AppUpdate.download(c,next,n->Thread.currentThread().interrupt()));
  Thread.interrupted();
  check(Arrays.equals(payload,Files.readAllBytes(AppUpdate.apk(c).toPath())));
  AppUpdate.verify(c,AppUpdate.apk(c),"0.6.2");passed++;
  c.pm.old.versionName="0.6.2";
  check(AppUpdate.latest(c)==null);
  c.pm.old.versionName="0.6.1";
  release("v0.6.2",true,false,good);rejects(()->AppUpdate.latest(c));
  release("v0.6.2",false,true,good);rejects(()->AppUpdate.latest(c));
  release("v0.6.2",false,false);rejects(()->AppUpdate.latest(c));
  release("v0.6.2",false,false,asset(LINK,"",payload.length));rejects(()->AppUpdate.latest(c));
  replies.put(API,new Reply(404,null,new byte[0]));rejects(()->AppUpdate.latest(c));
  release("v0.6.2",false,false,asset("https://example.invalid/file.apk",digest,payload.length));rejects(()->AppUpdate.latest(c));
  replies.put(LINK,new Reply(302,"https://example.invalid/update.apk",new byte[0]));rejects(()->AppUpdate.download(c,next));
  replies.put(LINK,new Reply(302,"http://github.com/bad",new byte[0]));rejects(()->AppUpdate.download(c,next));
  replies.put(LINK,new Reply(302,LINK,new byte[0]));rejects(()->AppUpdate.download(c,next));
  replies.put(LINK,new Reply(200,null,Arrays.copyOf(payload,payload.length+1)));rejects(()->AppUpdate.download(c,next));
  replies.put(LINK,new Reply(200,null,Arrays.copyOf(payload,payload.length-1)));rejects(()->AppUpdate.download(c,next));
  byte[] altered=payload.clone();altered[altered.length-1]^=1;
  replies.put(LINK,new Reply(200,null,altered));rejects(()->AppUpdate.download(c,next));
  replies.put(LINK,new Reply(200,null,payload));
  c.pm.archive=new PackageInfo(PKG,"0.6.2",10,"different-key");rejects(()->AppUpdate.download(c,next));
  c.pm.archive=new PackageInfo("org.example.other","0.6.2",10,"test-key");rejects(()->AppUpdate.download(c,next));
  c.pm.archive=new PackageInfo(PKG,"0.6.2",8,"test-key");rejects(()->AppUpdate.download(c,next));
  c.pm.archive=new PackageInfo(PKG,"0.6.3",10,"test-key");rejects(()->AppUpdate.download(c,next));
  check(Arrays.equals(payload,Files.readAllBytes(AppUpdate.apk(c).toPath())));
  check(Objects.requireNonNull(c.cache.list()).length==1);
  Files.delete(AppUpdate.apk(c).toPath());Files.delete(c.cache.toPath());
  System.out.println("Offline updater checks passed: "+passed);
 }
}
