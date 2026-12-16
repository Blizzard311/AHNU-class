package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.webkit.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** On a disconnected disposable API 29+ emulator only. No account or live website required. */
public final class PortalProbe extends Instrumentation {
    private MainActivity screen;
    private WebView web;
    private final StringBuilder log=new StringBuilder();
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private View find(View v,String text){
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(text))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View found=find(g.getChildAt(i),text);if(found!=null)return found;}
        }
        return null;
    }
    private WebView webIn(View v){
        if(v instanceof WebView)return (WebView)v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){WebView t=webIn(g.getChildAt(i));if(t!=null)return t;}
        }
        return null;
    }
    private View dialogItem(String label){
        for(View v: WindowInspector.getGlobalWindowViews()){
            if(v==screen.getWindow().getDecorView())continue;
            View t=find(v,label);if(t!=null)return t;
        }
        return null;
    }
    private void check(boolean result,String label){
        if(!result)throw new AssertionError(label);
        log.append(label).append(" OK\n");android.util.Log.i("AHNU-class",label+" OK");
    }
    private boolean until(BooleanSupplier done,int attempts)throws Exception{
        for(int i=0;i<attempts;i++){
            boolean[] result={false};
            runOnMainSync(()->result[0]=done.getAsBoolean());
            if(result[0])return true;
            Thread.sleep(250);
        }
        return false;
    }
    @Override public void onStart(){
        Bundle out=new Bundle();
        try{
            screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(()->{
                find(screen.ui.panel,"教务登录").performClick();
                web=webIn(screen.getWindow().getDecorView());
                if(web==null)return;
            });
            check(web!=null,"created WebView");
            check(until(()->Portal.DIRECT.equals(web.getUrl())||Portal.DIRECT.equals(web.getOriginalUrl()),40),"student login https");
            check(until(()->web.getWebChromeClient()!=null && web.getSettings().getJavaScriptEnabled()
                &&find(screen.getWindow().getDecorView(),"统一身份认证")!=null,8),"SSO choice and JS enabled");
            runOnMainSync(()->{
                web.stopLoading();
                web.getSettings().setBlockNetworkLoads(true);
                web.loadDataWithBaseURL(Portal.DIRECT,
                    "<!doctype html><meta name=viewport content='width=device-width'><button id='btn' onclick=\"alert('LOCAL_DIALOG');this.innerText='DONE'\">READY</button>",
                    "text/html","utf-8",null);
            });
            AtomicReference<String> value=new AtomicReference<>("");
            boolean observed=until(()->{
                if(dialogItem("内置网页暂时不可用")!=null)return true;
                if("true".equals(value.get()))return true;
                if(web.isAttachedToWindow())web.evaluateJavascript("!!document.getElementById('btn')",value::set);
                return false;
            },240);
            check(observed,"local page or fallback");
            if("true".equals(value.get())){
                runOnMainSync(()->web.evaluateJavascript("document.getElementById('btn').click()",null));
                check(until(()->dialogItem("LOCAL_DIALOG")!=null,90),"offline JS alert displayed");
                runOnMainSync(()->dialogItem("LOCAL_DIALOG").getRootView().findViewById(android.R.id.button1).performClick());
                check(until(()->{
                    web.evaluateJavascript("document.getElementById('btn').innerText",value::set);
                    return "\"DONE\"".equals(value.get());
                },80),"continued after acknowledgment");
            }else{
                check(until(()->screen.ui.panel.getVisibility()==View.VISIBLE && dialogItem("内置网页暂时不可用")!=null,30),
                    "renderer unavailable, native home and error message visible");
            }
            out.putString("status",log.toString());finish(Activity.RESULT_OK,out);
        }catch(Throwable t){
            out.putString("error",log+android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,out);
        }
    }
}
