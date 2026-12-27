package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.TextView;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Synthetic HTTPS inside a disposable instrumented process. The Android package checks and installer are real. */
public class UpdateFlowProbe extends Instrumentation {
    static final String PKG="io.github.blizzard311.kexu.mobile.lab";
    static final String ROOT="https://github.com/Blizzard311/AHNU-class/releases/download/v0.6.6/AHNU-class.apk";
    static final String API="https://api.github.com/repos/Blizzard311/AHNU-class/releases/latest";
    static final String LINK="https://release-assets.githubusercontent.com/ahnu-test/candidate.apk";
    String phase;
    @Override public void onCreate(Bundle args){super.onCreate(args);phase=args.getString("phase","download");start();}
    static void check(boolean ok,String cause){if(!ok)throw new AssertionError(cause);}
    void status(String message){Bundle b=new Bundle();b.putString("step",message);sendStatus(1,b);}
    private void saveTerm(Context c)throws Exception{
        Schedule term=Schedule.parse("英语\n91234567 公共基础课程\n总课时(4)已安排课时(4)\n授课教师:陈老师\n"+
            "1,3周 周三 第一节~第二节 赭山校区 教学楼1206 陈老师",java.time.LocalDate.of(2026,8,31));
        check(term.rows.size()==2,"sample timetable");
        check(c.getSharedPreferences("local_course",0).edit()
            .putString("copy",LocalTimetable.encode(term)).putBoolean("pending",true)
            .putStringSet("enabled",Collections.singleton("91234567"))
            .putStringSet("skipped",Collections.singleton(ExportSelection.key(term.rows.get(0))))
            .commit(),"store previous timetable");
        PlannerStore.before(c,15);
        PlannerStore.systemClock(c,true);
        PlannerStore.wake(c,true,"45");
        check(Alerts.setMode(c,Alerts.MANUAL,2)&&Alerts.setMode(c,Alerts.LESSON,1),"save alert modes");
    }
    private void checkTerm(Context c)throws Exception{
        SharedPreferences local=c.getSharedPreferences("local_course",0);
        Schedule term=LocalTimetable.decode(local.getString("copy",null),null);
        check(term.rows.size()==2&&term.monday.equals(java.time.LocalDate.of(2026,8,31)),"lost timetable");
        check(local.getStringSet("enabled",Collections.emptySet()).equals(Collections.singleton("91234567"))
            &&local.getStringSet("skipped",Collections.emptySet()).equals(Collections.singleton("91234567/1/3/1")),
            "changed export choices");
        Planner.Settings settings=PlannerStore.settings(c);
        Planner.Edit exam=settings.edits.get("manual:lab");
        check(exam!=null&&"保留测试".equals(exam.title)&&Planner.MID.equals(exam.type),"saved exam missing");
        check(PlannerStore.read(c).entries.size()==3,"expected two classes and one exam");
        check(PlannerStore.systemClock(c)&&"45".equals(settings.morning)&&settings.before==15,"changed clock choice");
        check(Alerts.requestedMode(c,Alerts.MANUAL)==2&&Alerts.requestedMode(c,Alerts.LESSON)==1,"changed alert modes");
    }
    static byte[] read(InputStream from)throws Exception{
        try(InputStream in=from){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] chunk=new byte[8192];int n;
            while((n=in.read(chunk))!=-1)out.write(chunk,0,n);
            return out.toByteArray();
        }
    }
    static String digest(byte[] data)throws Exception{
        StringBuilder out=new StringBuilder();
        for(byte value:MessageDigest.getInstance("SHA-256").digest(data))out.append(String.format(Locale.ROOT,"%02x",value&255));
        return out.toString();
    }
    static final class Fake extends HttpsURLConnection {
        final byte[] payload;final String redirect;
        Fake(URL url,byte[] data,String dest){super(url);payload=data;redirect=dest;}
        public void connect(){} public boolean usingProxy(){return false;} public void disconnect(){}
        public int getResponseCode(){return redirect!=null?302:200;}
        public String getHeaderField(String key){return "Location".equals(key)?redirect:null;}
        public InputStream getInputStream(){return new ByteArrayInputStream(payload);}
        public String getCipherSuite(){return "offline";}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
    }
    void offline(byte[] apk)throws Exception{
        JSONObject asset=new JSONObject().put("name","AHNU-class.apk").put("browser_download_url",ROOT)
            .put("digest","sha256:"+digest(apk)).put("size",apk.length);
        byte[] response=new JSONObject().put("tag_name","v0.6.6").put("draft",false).put("prerelease",false)
            .put("assets",new JSONArray().put(asset)).toString().getBytes(StandardCharsets.UTF_8);
        URL.setURLStreamHandlerFactory(proto->!"https".equals(proto)?null:new URLStreamHandler(){
            protected URLConnection openConnection(URL url)throws IOException{
                if(API.equals(url.toString()))return new Fake(url,response,null);
                if(ROOT.equals(url.toString()))return new Fake(url,null,LINK);
                if(LINK.equals(url.toString()))return new Fake(url,apk,null);
                throw new IOException("unexpected URL");
            }
        });
    }
    static View find(View view,String text){
        if(view instanceof TextView&&text.contentEquals(((TextView)view).getText())||
            text.contentEquals(String.valueOf(view.getContentDescription())))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View found=find(group.getChildAt(i),text);
                if(found!=null)return found;
            }
        }
        return null;
    }
    void waitFor(String label,boolean click){
        long end=SystemClock.elapsedRealtime()+150000;
        do{
            boolean[] done={false};
            runOnMainSync(()->{
                for(View window:WindowInspector.getGlobalWindowViews()){
                    View row=find(window,label);
                    if(row==null)continue;
                    if(click){
                        while(!row.isClickable()&&row.getParent() instanceof View)row=(View)row.getParent();
                        if(!row.performClick())continue;
                    }
                    done[0]=true;return;
                }
            });
            if(done[0]){status(label);return;}
            SystemClock.sleep(500);
        }while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError("missing "+label);
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            check(Build.FINGERPRINT.contains("sdk_")&&PKG.equals(c.getPackageName()),"SDK lab only");
            byte[] candidate=read(getContext().getAssets().open("candidate.apk"));
            offline(candidate);
            String version=c.getPackageManager().getPackageInfo(PKG,0).versionName;
            SharedPreferences prefs=c.getSharedPreferences("app_updates",0);
            if("download".equals(phase)){
                check("0.6.5".equals(version),"install older APK");
                prefs.edit().clear().commit();
                saveTerm(c);
                long time=System.currentTimeMillis()+86400000;
                PlannerStore.save(c,new Planner.Edit("manual:lab",Planner.MID,"保留测试","","",time,time+3600000,-1));
                checkTerm(c);
            }
            MainActivity screen=(MainActivity)startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            status("started AHNU-class "+version);
            if("download".equals(phase)){
                check(!c.getPackageManager().canRequestPackageInstalls(),"start without unknown source access");
                waitFor("发现新版本 0.6.6",false);
                waitFor("下载",true);
                waitFor("允许安装更新",false);
                waitFor("稍后",true);
                check("0.6.6".equals(screen.updates.cached()),"verified candidate saved");
                AppUpdate.verifyCached(c,"0.6.6",digest(candidate),candidate.length);
                check(Arrays.equals(candidate,read(c.getContentResolver().openInputStream(UpdatePackageProvider.uri(c)))),"installer read URI");
                try{
                    c.getContentResolver().openFileDescriptor(UpdatePackageProvider.uri(c),"w");
                    throw new AssertionError("write access");
                }catch(FileNotFoundException expected){}
                waitFor("设置",true);
                waitFor("安装已下载更新",false);
                result.putString("status","PASS automatic prompt, download, real package signature, read-only URI, deferred install");
            }else if("install".equals(phase)){
                check(c.getPackageManager().canRequestPackageInstalls(),"allow installation from the lab app first");
                waitFor("设置",true);
                waitFor("安装已下载更新",true);
                long until=SystemClock.elapsedRealtime()+120000;
                boolean opened=false;
                while(SystemClock.elapsedRealtime()<until){
                    if(screen.isDestroyed()||!screen.hasWindowFocus()){
                        android.view.accessibility.AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
                        if(root!=null&&"com.android.packageinstaller".contentEquals(root.getPackageName())){
                            opened=true;break;
                        }
                    }
                    SystemClock.sleep(1000);
                }
                check(opened,"installer not open");
                result.putString("status","PASS Android package installer open");
            }else if("verify".equals(phase)){
                check("0.6.6".equals(version),"expected updated app");
                waitFor("写入日历",false);
                checkTerm(c);
                check(screen.updates.cached().isEmpty()&&!AppUpdate.apk(c).exists(),"installer not cleaned up");
                result.putString("status","PASS 0.6.6, retained timetable, export choices, exam, clock and notification modes, cleared APK");
            }else throw new AssertionError("unknown phase");
            code=Activity.RESULT_OK;
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finish(code,result);
    }
}
