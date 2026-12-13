package ahnu.timetable;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import android.view.inspector.WindowInspector;
import java.util.function.BooleanSupplier;

/**
 * Native route wiring only. Offline SDK emulator, no credentials, site traffic or fabricated
 * login state. Simulates only the Android notification that a home URL became visible.
 */
public final class SessionProbe extends Instrumentation {
    private MainActivity screen;
    private final Bundle report=new Bundle();
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private boolean await(BooleanSupplier ready) throws Exception{
        for(int i=0;i<100;i++){
            boolean[] done={false};
            runOnMainSync(()->done[0]=ready.getAsBoolean());
            if(done[0])return true;
            Thread.sleep(180);
        }
        return false;
    }
    private static View look(View v,String text){
        if(v==null)return null;
        if(text==null && v instanceof WebView)return v;
        if(text!=null && (text.contentEquals(String.valueOf(v.getContentDescription())) ||
                (v instanceof TextView && text.contentEquals(((TextView)v).getText()))))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                View found=look(g.getChildAt(i),text);if(found!=null)return found;
            }
        }
        return null;
    }
    private View find(String text){return look(screen.getWindow().getDecorView(),text);}
    private View dialog(String text){
        for(View v:WindowInspector.getGlobalWindowViews()){
            if(v==screen.getWindow().getDecorView())continue;
            View res=look(v,text);if(res!=null)return res;
        }
        return null;
    }
    private void tap(String text) throws Exception{
        if(!await(()->find(text)!=null))throw new AssertionError("missing button "+text);
        runOnMainSync(()->{
            View button=find(text);
            while(button!=null&&!button.isClickable()&&button.getParent() instanceof View)button=(View)button.getParent();
            if(button!=null)button.performClick();
        });
    }
    private void route(String expected)throws Exception{
        String[] state={"no view"};
        if(!await(()->{
            WebView browser=(WebView)find(null);
            if(browser==null)return false;
            if(Portal.DIRECT.equals(browser.getUrl()))state[0]="student form";
            else if(Portal.STUDENT.equals(browser.getUrl()))state[0]="SSO";
            else if(Portal.HOME.equals(browser.getUrl()))state[0]="home";
            else state[0]="waiting for navigation";
            return expected.equals(browser.getOriginalUrl())||expected.equals(browser.getUrl());
        }))throw new AssertionError("route "+expected+" last observed "+state[0]);
        Bundle b=new Bundle();b.putString("route",expected);sendStatus(1,b);
    }
    @Override public void onStart(){
        int code=Activity.RESULT_CANCELED;
        try{
            if(!Build.FINGERPRINT.contains("sdk_")||
              android.provider.Settings.Global.getInt(getTargetContext().getContentResolver(),
                    android.provider.Settings.Global.AIRPLANE_MODE_ON,0)!=1)throw new IllegalStateException("Disconnected SDK emulator only");
            SharedPreferences prefs=getTargetContext().getSharedPreferences("options",0);
            prefs.edit().remove("studentHomeSeen").commit();
            screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            tap("教务登录");route(Portal.DIRECT);
            runOnMainSync(()->{
                WebView web=(WebView)find(null);
                web.stopLoading();
                web.getWebViewClient().onPageCommitVisible(web,Portal.HOME+"?example=offline-marker");
                // Close in the same UI turn. An artificial stop of the offline login
                // page must not race our simulated commit of a different location.
                find("关闭教务网页").performClick();
            });
            if(!prefs.getBoolean("studentHomeSeen",false)||prefs.getAll().toString().contains("offline-marker"))
                throw new AssertionError("only boolean persists");
            if(!await(()->find(null)==null))throw new AssertionError("web still open");
            tap("教务登录");route(Portal.HOME);
            tap("关闭教务网页");
            tap("从教务系统导入");route(Portal.STUDENT);
            tap("关闭教务网页");tap("设置");tap("清除教务网页登录状态");
            if(!await(()->dialog("清除")!=null))throw new AssertionError("clear dialogue");
            runOnMainSync(()->dialog("清除").performClick());
            if(!await(()->!prefs.getBoolean("studentHomeSeen",false)))throw new AssertionError("clear hint");
            Thread.sleep(1500);
            tap("返回");
            tap("教务登录");route(Portal.DIRECT);
            tap("关闭教务网页");
            code=Activity.RESULT_OK;
            report.putString("status","PASS first direct, simulated home visible, reopen home, SSO unchanged, clear then direct");
        }catch(Throwable t){report.putString("error",android.util.Log.getStackTraceString(t));}
        finish(code,report);
    }
}
