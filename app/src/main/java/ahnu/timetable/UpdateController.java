package ahnu.timetable;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.*;

/** Network and APK verification never occupy the calendar/portal worker. */
final class UpdateController {
    static final int SOURCES=53;
    private static final long DAY=86400000L;
    private final MainActivity a;
    private final SharedPreferences prefs;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> job;
    private int generation;
    private AlertDialog progress;
    private ProgressBar meter;
    private Runnable pending;
    private boolean automatic;
    final String current;
    final long build;
    final boolean debug;

    UpdateController(MainActivity activity){
        a=activity;
        prefs=a.getSharedPreferences("app_updates",Context.MODE_PRIVATE);
        debug=a.getPackageName().endsWith(".dev");
        String version;
        long code;
        try{
            android.content.pm.PackageInfo info=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
            version=info.versionName;
            code=info.getLongVersionCode();
        }catch(PackageManager.NameNotFoundException e){version="";code=0;}
        current=version;
        build=code;
        String saved=prefs.getString("version","");
        if(!saved.isEmpty()){
            try{if(!AppUpdate.apk(a).isFile()||AppUpdate.compare(saved,current)<=0)forget();}
            catch(IOException e){forget();}
        }
    }
    boolean enabled(){return !debug&&prefs.getBoolean("enabled",true);}
    void toggle(){
        boolean enable=!enabled();
        prefs.edit().putBoolean("enabled",enable).apply();
        if(!enable&&automatic){cancel();pending=null;}
        a.ui.redraw();
        if(enable)resume();
    }
    String cached(){
        return !debug&&AppUpdate.apk(a).isFile()?prefs.getString("version",""):"";
    }
    private void forget(){
        prefs.edit().remove("version").remove("digest").remove("size").apply();
        AppUpdate.apk(a).delete();
    }
    void resume(){
        showPending();
        long now=System.currentTimeMillis(),last=prefs.getLong("lastCheck",0);
        if(enabled()&&job==null&&pending==null&&(now<last||now-last>=DAY))check(true);
    }
    void showPending(){
        if(pending==null||!a.readyForPrompt())return;
        Runnable show=pending;pending=null;show.run();
    }
    void check(boolean background){
        if(job!=null){
            if(automatic&&!background){
                automatic=false;
                progress("正在检查更新",false);
            }
            return;
        }
        pending=null;
        prefs.edit().putLong("lastCheck",System.currentTimeMillis()).apply();
        run(background?null:"正在检查更新",false,token->{
            AppUpdate.Candidate update=AppUpdate.latest(a);
            return ()->{
                if(update==null){if(!automatic)say("当前已是最新版本 · "+current);return;}
                boolean downloaded=update.version.equals(cached())&&update.digest.equals(prefs.getString("digest",""));
                String size=String.format(Locale.CHINA,"%.2f MB",update.size/1048576d);
                String message="当前版本 "+current+"  ·  "+size+
                    (update.notes.isEmpty()?"":"\n\n"+update.notes)+"\n\n"+
                    (debug?"当前是开发版，正式包无法覆盖此版本。":
                        downloaded?"已下载。核对签名后将打开系统安装器。":"在应用内下载并校验安装包，安装需由你在系统中确认。");
                AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle("发现新版本 "+update.version)
                    .setMessage(message).setNegativeButton("稍后",null);
                if(!debug)dialog.setPositiveButton(downloaded?"安装":"下载",(d,w)->{
                    if(downloaded)install();else download(update);
                });
                dialog.show();
            };
        });
    }
    private void download(AppUpdate.Candidate update){
        run("正在下载更新",true,token->{
            AppUpdate.download(a,update,percent->a.runOnUiThread(()->{
                if(token!=generation||meter==null)return;
                meter.setProgress(percent);
                progress.setTitle(percent==100?"正在验证安装包":"正在下载更新 · "+percent+"%");
            }));
            prefs.edit().putString("version",update.version).putString("digest",update.digest).putLong("size",update.size).apply();
            return ()->{a.ui.updateReady();install();};
        });
    }
    void install(){
        String version=cached();
        if(version.isEmpty()){a.ui.updateReady();say("请重新检查并下载更新");return;}
        if(!canInstall()){
            new AlertDialog.Builder(a).setTitle("允许安装更新")
                .setMessage("请在系统设置中允许 AHNU-class 安装应用。返回后将核对安装包并打开系统安装器。")
                .setNegativeButton("稍后",null).setPositiveButton("去设置",(d,w)->{
                    try{a.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+a.getPackageName())),SOURCES);}
                    catch(ActivityNotFoundException|SecurityException e){say("请在系统设置中允许安装来自此来源的应用");}
                }).show();
            return;
        }
        run("正在核对安装签名",false,token->{
            try{AppUpdate.verifyCached(a,version,prefs.getString("digest",""),prefs.getLong("size",0));}
            catch(Exception e){
                if(!Thread.currentThread().isInterrupted())forget();
                throw e;
            }
            return ()->{
                Uri uri=UpdatePackageProvider.uri(a);
                Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                view.setClipData(ClipData.newRawUri(a.getString(R.string.app_name),uri));
                try{a.startActivity(view);}
                catch(ActivityNotFoundException|SecurityException e){say("系统安装器不可用，请检查安装权限");}
            };
        });
    }
    private boolean canInstall(){
        try{return a.getPackageManager().canRequestPackageInstalls();}
        catch(SecurityException e){return false;}
    }
    void permissionResult(){
        if(canInstall())install();
        else say("未授予安装权限。可以稍后在设置里安装已下载更新。");
    }
    private void say(String text){Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
    private void progress(String title,boolean horizontal){
        meter=horizontal?new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal):new ProgressBar(a);
        int pad=Math.round(a.getResources().getDisplayMetrics().density*24);
        meter.setPadding(pad,pad,pad,pad);
        progress=new AlertDialog.Builder(a).setTitle(title).setView(meter)
            .setOnCancelListener(d->cancel()).setNegativeButton("取消",(d,w)->cancel()).show();
        progress.setCanceledOnTouchOutside(false);
    }
    private void dismiss(){
        if(progress!=null)progress.dismiss();
        meter=null;progress=null;job=null;
    }
    private void cancel(){
        generation++;
        if(job!=null)job.cancel(true);
        dismiss();
    }
    void destroy(){cancel();pending=null;worker.shutdownNow();}
    private interface Work {Runnable execute(int token)throws Exception;}
    private void run(String title,boolean horizontal,Work task){
        if(job!=null)return;
        automatic=title==null;
        if(!automatic)progress(title,horizontal);
        int token=++generation;
        job=worker.submit(()->{
            Runnable result;
            try{result=task.execute(token);}
            catch(Exception e){
                String message=e.getMessage();
                result=()->{
                    if(automatic)return;
                    a.ui.updateReady();
                    String reason=e instanceof IOException&&message!=null&&message.matches(".*[\u4e00-\u9fff].*")
                        ?message:"操作未完成，请检查网络后重试";
                    new AlertDialog.Builder(a).setTitle("更新未完成").setMessage(reason)
                        .setNegativeButton("关闭",null).setPositiveButton("重新检查",(d,w)->check(false)).show();
                };
            }
            Runnable complete=result;
            a.runOnUiThread(()->{
                if(token!=generation||a.isDestroyed()||a.isFinishing())return;
                dismiss();
                pending=complete;
                showPending();
            });
        });
    }
}
