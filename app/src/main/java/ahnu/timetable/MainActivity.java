package ahnu.timetable;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.content.res.Configuration;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** The school site is opened in an isolated WebView without any JavaScript interface. */
public final class MainActivity extends Activity {
    private static final int SAVE=51, PERMS=52;
    private static final String SEEN_HOME="studentHomeSeen";
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private FrameLayout root;
    NativeScreen ui;
    private WebView school;
    private LinearLayout portal;
    private TextView host,readAction,caption;
    private boolean tryingHome;
    private final java.util.concurrent.atomic.AtomicBoolean flushing=new java.util.concurrent.atomic.AtomicBoolean();
    private boolean reading,foreground;
    private int refreshId,readId;
    private final Runnable readTimeout=()->{
        if(reading){
            endRead();say("读取超时，请等待「全部课程」显示完整后重试");
        }
    };
    private final Runnable nextUpdate=()->{
        if(!foreground || isFinishing() || isDestroyed())return;
        ui.advanceClock();
        armClock();
    };
    private void armClock(){
        root.removeCallbacks(nextUpdate);
        if(!foreground)return;
        long now=System.currentTimeMillis();
        root.postDelayed(nextUpdate,Math.max(300,ui.book.nextChange(now)-now+100));
    }
    final CampusArt.Photos photos=new CampusArt.Photos(worker);
    private SharedPreferences prefs,courseFile;
    private String pendingStudent="";
    String greetingName(){return prefs.getString("displayName","");}
    private void forgetName(){pendingStudent="";prefs.edit().remove("displayName").apply();}
    private void acceptName(String raw){
        String clean=raw.trim();
        if(clean.matches("[一-龥㐀-䶿·]{2,12}"))prefs.edit().putString("displayName",clean).apply();
        else forgetName();
    }
    private Schedule schedule;
    private CalendarStore store;
    private Runnable afterPermission;
    private static final String STATE_ICS = "pendingIcsToken";
    private String pendingIcs;
    private PendingIcs icsDrafts;
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if(pendingIcs!=null)out.putString(STATE_ICS,pendingIcs);
    }
    private int jobs;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private String asset(String key){
        try(InputStream in=getAssets().open(key);ByteArrayOutputStream b=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1)b.write(buf,0,n);
            return new String(b.toByteArray(),StandardCharsets.UTF_8);
        }catch(IOException e){throw new IllegalStateException("资源不可用",e);}
    }
    static JSONObject json(Object... args) {
        JSONObject data=new JSONObject();
        try{for(int i=0;i<args.length;i+=2)data.put((String)args[i],args[i+1]);}
        catch(JSONException e){throw new IllegalArgumentException("内容格式有误");}
        return data;
    }
    @SuppressLint("SetJavaScriptEnabled")
    private WebView view(){
        WebView w=new WebView(this);
        w.setSaveEnabled(false);
        w.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        WebSettings s=w.getSettings(); s.setJavaScriptEnabled(true);
        s.setAllowContentAccess(false);s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setGeolocationEnabled(false);s.setDomStorageEnabled(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w,false);
        return w;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        icsDrafts=new PendingIcs(new File(getNoBackupFilesDir(),"ics-exports"));
        if(state!=null)pendingIcs=state.getString(STATE_ICS);
        prefs=getSharedPreferences("options",MODE_PRIVATE);
        store=new CalendarStore(this);
        root=new FrameLayout(this);
        if(Build.VERSION.SDK_INT>=35){
            root.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets p=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime()|WindowInsets.Type.displayCutout());
                v.setPadding(p.left,p.top,p.right,p.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        ui=new NativeScreen(this,root);
        setContentView(root);
        ui.start(prefs.getString("options","{}"));
        bars();
        courseFile=getSharedPreferences("local_course",MODE_PRIVATE);
        String copy=courseFile.getString("copy",null);
        if(copy!=null){
            ui.restoring();
            worker.execute(()->{
                Schedule restored;
                try{restored=LocalTimetable.decode(copy,null);}
                catch(IOException invalid){
                    runOnUiThread(()->{
                        if(isDestroyed()||isFinishing())return;
                        ui.restore(null,courseFile);
                        say("本机课表无法读取，请重新导入。手机日历不受影响。");
                    });
                    return;
                }
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    schedule=restored;ui.restore(restored,courseFile);showDate(getIntent());
                });
            });
        }else showDate(getIntent());
    }
    private void showDate(Intent i){
        if(i!=null&&Alerts.DATE.equals(i.getAction())&&school==null){
            ui.notificationDay(i.getLongExtra("at",0));
        }
    }
    @Override protected void onNewIntent(Intent i){
        super.onNewIntent(i);setIntent(i);showDate(i);
    }
    // Save the parsed term and its first selection atomically. Selection changes
    // are made at the tap, without relying on any shutdown lifecycle callback.
    void remember(String copy,Set<String> enabled,Set<String> skipped,boolean future,boolean pending,boolean guessed,boolean reviewDate){
        SharedPreferences.Editor edit=courseFile.edit();
        if(copy!=null)edit.clear().putString("copy",copy).putBoolean("guessed",guessed).putBoolean("reviewDate",reviewDate);
        edit.putStringSet("enabled",new HashSet<>(enabled)).putStringSet("skipped",new HashSet<>(skipped))
            .putBoolean("future",future).putBoolean("pending",pending).apply();
        if(copy!=null)Alerts.refresh(this);
    }
    boolean hasCopy(){return courseFile!=null&&courseFile.contains("copy");}
    void rearm(){armClock();}
    private void bars(){
        root.setBackgroundColor(ui.bg);
        getWindow().setStatusBarColor(ui.bg);
        getWindow().setNavigationBarColor(ui.bg);
        if(Build.VERSION.SDK_INT>=30){
            int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController ctl=getWindow().getInsetsController();
            if(ctl!=null)ctl.setSystemBarsAppearance(ui.dark?0:mask,mask);
        }else getWindow().getDecorView().setSystemUiVisibility(ui.dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        if(ui!=null){ui.theme();ui.redraw();bars();}
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(ui!=null){refreshHome();ui.permissionsChanged();}
        Alerts.refresh(this);
    }
    @Override protected void onPause(){
        foreground=false;refreshId++;root.removeCallbacks(nextUpdate);persistBrowser();super.onPause();
    }
    void refreshHome(){
        if(!foreground||isDestroyed()||isFinishing())return;
        int seq=++refreshId;
        if(((schedule!=null||hasCopy())&&!ui.readingCalendar())||checkSelfPermission(Manifest.permission.READ_CALENDAR)!=PackageManager.PERMISSION_GRANTED){
            ui.agenda(Agenda.EMPTY,false);armClock();return;
        }
        worker.execute(()->{
            Agenda snapshot;
            try{snapshot=store.agenda();}catch(RuntimeException unavailable){snapshot=null;}
            final Agenda result=snapshot;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing()||!foreground||seq!=refreshId)return;
                ui.agenda(result==null?Agenda.EMPTY:result,result==null);
                armClock();
            });
        });
    }
    void action(JSONObject o) {
        if(isDestroyed() || isFinishing())return;
        try{dispatch(o);}catch(Exception e){fail(e);}
    }
    private void send(String type,JSONObject o){
        runOnUiThread(()->{
            if(!isDestroyed() && !isFinishing()){
                if(type.equals("error")||type.equals("parsed"))endRead();
                ui.receive(type,o,schedule);
                if(type.equals("synced")||type.equals("unchanged")||type.equals("info"))refreshHome();
            }
        });
    }
    private void fail(Throwable e){
        String msg="操作未完成，请核对日历权限和已有事件，也可以导出 ICS";
        if(e instanceof IllegalArgumentException || e instanceof IllegalStateException)msg=e.getMessage();
        else if(e instanceof java.time.DateTimeException)msg="日期或节次时间无效，请检查设置";
        else if(e instanceof IOException)msg="文件保存失败，请重新选择位置";
        send("error",json("message",msg));
    }
    private void say(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void cancel(){send("cancel",json());}
    private void confirm(String title,String message,String ok,Runnable yes){
        boolean[] resolved={false};
        Runnable decline=()->{if(!resolved[0]){resolved[0]=true;cancel();}};
        if("写入日历".equals(ok)){
            ui.writeDialog(title,message,()->{
                if(resolved[0])return;
                resolved[0]=true;
                try{yes.run();}catch(RuntimeException e){fail(e);}
            },decline);
            return;
        }
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("取消",(d,w)->decline.run()).setPositiveButton(ok,(d,w)->{
                if(resolved[0])return;
                resolved[0]=true;
                try{yes.run();}catch(RuntimeException e){fail(e);}
            }).setOnCancelListener(d->decline.run()).show();
    }
    interface Work {void run()throws Exception;}
    // The native screen accepts one submission at a time. Never discard a new
    // action just because a preceding callback finished before its cleanup ran.
    private void task(String label, Work w){
        jobs++;
        FrameLayout shield=new FrameLayout(this);
        Runnable show=()->{
            if(isDestroyed()||isFinishing()||school!=null)return;
            shield.setBackgroundColor(0x44061714);
            shield.setClickable(true);
            LinearLayout status=new LinearLayout(this);
            status.setGravity(Gravity.CENTER_VERTICAL);
            status.setPadding(dp(20),dp(18),dp(20),dp(18));
            android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
            shape.setColor(ui.card);shape.setCornerRadius(dp(20));status.setBackground(shape);
            status.addView(new ProgressBar(this),dp(24),dp(24));
            TextView message=new TextView(this);message.setText(label);
            message.setTextColor(ui.ink);message.setTextSize(15);message.setPadding(dp(14),0,0,0);
            message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            status.addView(message);
            shield.addView(status,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
            root.addView(shield);
        };
        root.postDelayed(show,400);
        worker.execute(()->{
            try{w.run();}catch(Exception e){fail(e);}
            finally{runOnUiThread(()->{
                root.removeCallbacks(show);
                if(shield.getParent()==root)root.removeView(shield);
                jobs--;
            });}
        });
    }
    boolean calendarAccess(){
        return checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED &&
               checkSelfPermission(Manifest.permission.WRITE_CALENDAR)==PackageManager.PERMISSION_GRANTED;
    }
    void openNotificationSettings(String channel){
        Alerts.channels(this);
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(manager.areNotificationsEnabled()){
            Intent i=new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,channel);
            try{startActivity(i);return;}catch(ActivityNotFoundException|SecurityException ignored){}
        }
        openPermission(false);
    }
    void checkAlerts(boolean wake){checkAlerts(wake,false);}
    void checkAlerts(boolean wake,boolean manual){
        Alerts.channels(this);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
            &&(!prefs.getBoolean("askedPost",false)||shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))){
            prefs.edit().putBoolean("askedPost",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},76);
        }else if(!Alerts.enabled(this,wake?Alerts.WAKE:manual?Alerts.MANUAL:Alerts.LESSON)){
            String channel=wake?Alerts.WAKE:manual?Alerts.MANUAL:Alerts.LESSON;
            new AlertDialog.Builder(this).setTitle("开启AHNU class通知")
                .setMessage("设置已保存。请允许通知，并开启对应的通知类别，才能收到提醒或关闭响铃。")
                .setNegativeButton("稍后",null).setPositiveButton("通知设置",(d,w)->openNotificationSettings(channel)).show();
        }else if(wake&&!Alerts.exact(this))askExact();
    }
    private void askExact(){
        new AlertDialog.Builder(this).setTitle("允许闹钟和提醒")
            .setMessage("按上课时间准时响铃需要系统授权。开启后回到AHNU class即可。")
            .setNegativeButton("稍后",null).setPositiveButton("去开启",(d,w)->openPermission(true)).show();
    }
    void openPermission(boolean exact){
        Intent i=exact?new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM",Uri.parse("package:"+getPackageName())):
            new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());
        try{startActivity(i);}catch(ActivityNotFoundException|SecurityException e){say("请从系统设置中打开AHNU class的权限管理");}
    }
    void checkUpdate(){
        if(getPackageName().endsWith(".dev")){say("开发版不检查正式安装包更新");return;}
        task("正在检查更新…",()->{
            try{
                AppUpdate.Candidate update=AppUpdate.latest(this);
                if(update==null){send("info",json("message","当前已是最新版本"));return;}
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    confirm("发现 AHNU class "+update.version,"下载后由系统安装器确认安装。","下载",()->{
                        task("正在下载并验证安装包…",()->{
                            try{
                                AppUpdate.download(this,update);
                                runOnUiThread(()->{
                                    if(!isDestroyed()&&!isFinishing())offerInstall();
                                });
                            }catch(Exception ex){updateFailure(ex);}
                        });
                    });
                });
            }catch(Exception ex){updateFailure(ex);}
        });
    }
    private void updateFailure(Exception ex){
        String message=ex.getMessage();
        send("info",json("message",ex instanceof IOException&&message!=null&&message.matches(".*[\\u4e00-\\u9fff].*")
            ?message:"检查或下载更新失败，请检查网络后重试"));
    }
    void offerInstall(){
        if(!AppUpdate.apk(this).isFile()){say("尚未下载更新");return;}
        if(!getPackageManager().canRequestPackageInstalls()){
            confirm("允许安装更新","在系统设置中允许 AHNU class 安装应用，然后回到设置页点「安装已下载更新」。",
                "去设置",()->{
                    try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+getPackageName())));}
                    catch(ActivityNotFoundException e){say("请在系统设置里允许安装来源");}
                });
            return;
        }
        task("正在核对安装签名…",()->{
            try{
                AppUpdate.verify(this,AppUpdate.apk(this),null);
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    Uri packageUri=UpdatePackageProvider.uri(this);
                    Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(packageUri,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    view.setClipData(ClipData.newRawUri("AHNU class",packageUri));
                    try{startActivity(view);}catch(ActivityNotFoundException|SecurityException e){say("系统安装器不可用，请检查安装权限");}
                });
            }catch(Exception ex){updateFailure(ex);}
        });
    }
    void addToCalendar(Agenda.Item row,String type,String key){
        access(()->task("正在写入手动日程…",()->{
            store.writeManual(row,type,key);
            send("info",json("message","已写入手机日历 · 课序 · 安师大"));
        }));
    }
    private void access(Runnable ready){
        if(calendarAccess()){ready.run();return;}
        afterPermission=ready;
        requestPermissions(new String[]{Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR},PERMS);
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] grants){
        super.onRequestPermissionsResult(req,p,grants);
        if(req==76){
            Alerts.refresh(this);ui.permissionsChanged();
            if(grants.length==0||grants[0]!=0)say("已保留设置。允许通知后，AHNU class才能发送提醒和响铃。");
            else if(!Alerts.exact(this)&&ui.wakeRequested())askExact();
            return;
        }
        if(req!=PERMS)return;
        Runnable f=afterPermission; afterPermission=null;
        if(f==null)return;
        if(grants.length==2 && grants[0]==0 && grants[1]==0)f.run();
        else send("error",json("message","未授权日历。可以导出 ICS，或在系统设置中授予日历权限。"));
    }
    private void dispatch(JSONObject o)throws Exception{
        switch(o.getString("action")){
            case "portal":
                try{openSchool(Portal.entry(o.optBoolean("direct"),prefs.getBoolean(SEEN_HOME,false)));}
                catch(RuntimeException ex){closeSchool();webProblem();}
                break;
            case "forgetName":
                forgetName();ui.redraw();say("已清除本机欢迎语中的姓名");break;
            case "forget":
                confirm("清除登录状态","将清除AHNU class内教务网页的 Cookie 和网站存储，不影响外部浏览器。","清除",()->{
                    prefs.edit().remove(SEEN_HOME).apply();
                    forgetName();ui.redraw();
                    WebStorage.getInstance().deleteAllData();
                    CookieManager.getInstance().removeAllCookies(ok->{
                        persistCookies(CookieManager.getInstance());
                        send("info",json("message","已清除教务网页登录状态"));
                    });
                });break;
            case "prefs": prefs.edit().putString("options",o.getJSONObject("value").toString()).apply();Alerts.refresh(this);break;
            case "readCalendar":
                access(()->send("info",json("message","正在读取AHNU class日历")));break;
            case "clear":schedule=null;courseFile.edit().clear().apply();PlannerStore.clearBound(this);break;
            case "parse":{
                WebView source=school;
                int ticket=readId;
                boolean shift=o.optBoolean("rebase");
                final Schedule prior=schedule;
                task("正在核对课表…",()->{
                    LocalDate first=LocalDate.parse(o.getString("monday"));
                    if(shift&&prior==null)throw new IllegalArgumentException("请先读取课表");
                    Schedule parsed=shift?LocalTimetable.decode(courseFile.getString("copy",null),first):
                            Schedule.parse(o.getString("text"),first);
                    String copy=LocalTimetable.encode(parsed);
                    o.remove("text");
                    o.put("copy",copy);
                    runOnUiThread(()->{
                        if(isDestroyed()||isFinishing())return;
                        if((source!=null&&(source!=school||ticket!=readId))||schedule!=prior){cancel();return;}
                        if(source!=null)closeSchool();
                        Runnable saveParsed=()->{
                            if(isFinishing()||isDestroyed()||schedule!=prior||school!=null){cancel();return;}
                            if(shift)PlannerStore.rebase(this,prior,parsed);
                            else acceptName(o.optString("student"));
                            schedule=parsed;
                            send("parsed",o);
                        };
                        if(!shift&&parsed.needsReplacementConfirmation(prior)){
                            confirm("本次课表可能不完整",
                                "本次读到 "+parsed.courses.size()+" 门，课程或课次可能有变动，也可能没有读全。"+
                                parsed.replacementDetails(prior)+"\n\n取消会保留上次课表和提醒。仍要替换吗？","仍然替换",saveParsed);
                        }else saveParsed.run();
                    });
                });
                break;
            }
            case "remove":
                LocalDate term=LocalDate.parse(o.getString("monday"));
                access(()->task("正在检查本学期日程…",()->{
                    Map<String,Long> matches=store.owned(term);
                    if(matches.isEmpty()){send("info",json("message","这个学期没有AHNU class直接写入的日程"));return;}
                    runOnUiThread(()->{if(!isDestroyed())confirm("移除 "+matches.size()+" 次课？",
                        "仅移除AHNU class直接写入的、首周为 "+term+" 的课程，包含过去的日程。此操作无法撤销。手动导入的 ICS 不受影响。",
                        "确认移除",()->task("正在移除课次…",()->{store.remove(term,matches);send("info",json("message","已移除 "+matches.size()+" 次课"));}));});
                }));break;
            case "sync":case "export":prepare(o);break;
            case "calendar":
                try{
                    long time=o.optLong("time",-1);
                    if(time>0)startActivity(new Intent(Intent.ACTION_VIEW,android.provider.CalendarContract.CONTENT_URI
                            .buildUpon().appendPath("time").appendPath(String.valueOf(time)).build()));
                    else startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR));
                }
                catch(ActivityNotFoundException ex){say("请打开系统日历，勾选「课序 · 安师大」");}
                break;
        }
    }
    private void prepare(JSONObject o)throws Exception{
        Schedule s=schedule;
        if(s==null || !s.monday.toString().equals(o.getString("monday")))throw new IllegalArgumentException("请重新解析课表");
        HashSet<String> ids=new HashSet<>();JSONArray a=o.getJSONArray("ids");
        for(int i=0;i<a.length();i++)ids.add(a.getString(i));
        JSONObject ranges=o.getJSONObject("times");Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
        for(Iterator<String> it=ranges.keys();it.hasNext();){
            String key=it.next();JSONArray pair=ranges.getJSONArray(key);
            times.put(key,new CourseCalendar.TimeRange(pair.getString(0),pair.getString(1)));
        }
        List<Schedule.Event> events=s.chooseByDate(ids,times,o.getInt("reminder"));
        Map<String,Planner.Edit> edits=PlannerStore.settings(this).edits;
        for(int j=0;j<events.size();j++){
            Schedule.Event original=events.get(j);
            Planner.Edit change=edits.get(original.id);
            if(change!=null&&!change.room.isEmpty())events.set(j,new Schedule.Event(original,change.room));
        }
        boolean conflict=Schedule.overlap(events);
        boolean sync="sync".equals(o.getString("action"));
        String warning=conflict?"所选课次有时间重叠，请先核对。\n\n":"";
        LocalDate begin=Agenda.day(events.get(0).start),last=Agenda.day(events.get(events.size()-1).start);
        int reminder=o.getInt("reminder");
        String range=begin.format(java.time.format.DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日"))+
                (begin.equals(last)?"":" 至 "+last.format(java.time.format.DateTimeFormatter.ofPattern(
                    begin.getYear()==last.getYear()?"M 月 d 日":"yyyy 年 M 月 d 日")))+"\n"+
                (reminder<0?"不提醒":"提前 "+reminder+" 分钟提醒");
        if(sync){
            if(calendarAccess())review(s,events,warning+range,false);
            else confirm("写入 "+events.size()+" 次课？",warning+range+
                    "\n\n需要日历权限才能写入。",
                    "写入日历",()->access(()->review(s,events,warning+range,true)));
        }else{
            Runnable export=()->{
                if(pendingIcs!=null){say("请先完成或取消上一次导出");return;}
                try{
                    pendingIcs=icsDrafts.stage(CourseCalendar.ics(events));
                    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("text/calendar").putExtra(Intent.EXTRA_TITLE,"AHNU class-"+s.monday+".ics");
                    startActivityForResult(i,SAVE);
                }catch(Exception e){
                    icsDrafts.discard(pendingIcs);
                    pendingIcs=null;
                    fail(e);
                }
            };
            if(conflict)confirm("仍然导出？",warning+"请确认是否保留冲突的日程。","导出",export);
            else export.run();
        }
    }
    private void review(Schedule s,List<Schedule.Event> events,String range,boolean initialConsent){
        task("正在比对手机日历…",()->{
            CalendarStore.Plan plan=store.inspect(s,events);
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                if(s!=schedule){cancel();return;}
                long oldStart=plan.firstMissing==null?0L:plan.firstMissing.start;
                if(plan.added+plan.changed==0){
                    confirm("所选课次已是最新",plan.details()+"\n\n无需重复写入。",oldStart==0?"完成":"查看旧课",()->
                        send("unchanged",json("oldStart",oldStart)));
                    return;
                }
                Runnable commit=()->task("正在写入日历…",()->{
                    String summary=store.write(s.monday,events,plan);
                    send("synced",json("message",summary,"time",plan.firstChange,
                        "oldStart",oldStart,"oldText",plan.missingDetails()));
                });
                if(initialConsent&&plan.added==events.size()&&plan.missing==0){commit.run();return;}
                String note=plan.changed==0?"":"\n\n已修改的课次将按新课表更新。";
                confirm(plan.changed>0?"确认更新日历？":"写入 "+plan.added+" 次课？",
                        (plan.added==events.size()&&plan.missing==0?"":plan.details()+"\n\n")+range+note,"写入日历",commit);
            });
        });
    }
    void syncAlerts(LocalDate monday,List<Agenda.Item> pending,int minutes){
        access(()->task("正在更新课前提醒…",()->{
            int count=store.updateAlerts(monday,pending,minutes,System.currentTimeMillis());
            send("info",json("message",count==0?"没有需要调整的提醒":"已更新 "+count+" 次课的提醒"));
        }));
    }
    void removeOne(Agenda.Item item){
        confirm("移除这一次课？",item.title+"\n"+item.date+"   "+Agenda.clock(item.start)+"–"+Agenda.clock(item.end)
                +"\n\n只移除这条AHNU class日程。以后重新导入课表时，仍需取消勾选此课次。","确认移除",()->
            access(()->task("正在移除课次…",()->{
                store.removeOne(item);
                send("info",json("message","已移除这一次课"));
            })));
    }
    @Override protected void onActivityResult(int req,int code,Intent data){
        super.onActivityResult(req,code,data);
        if(req!=SAVE)return;
        String token=pendingIcs;pendingIcs=null;
        if(code!=RESULT_OK || data==null || data.getData()==null){
            icsDrafts.discard(token);
            cancel();
            return;
        }
        if(token==null){fail(new IllegalStateException("没有找到待保存的课表，请重新导出"));return;}
        Uri destination=data.getData();
        task("正在保存 ICS…",()->{
            try{
                byte[] bytes=icsDrafts.read(token);
                try(OutputStream out=getContentResolver().openOutputStream(destination,"wt")){
                    if(out==null)throw new IOException();
                    out.write(bytes);
                }
            }finally{icsDrafts.discard(token);}
            send("info",json("message","ICS 已保存，请用日历打开文件后确认导入"));
        });
    }
    private void webProblem(){
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle("内置网页暂时不可用")
            .setMessage("请检查系统 WebView 组件并重试。已有课表预览会保留。")
            .setPositiveButton("知道了",null).show();
    }
    private TextView button(String label,Runnable action){
        TextView t=new TextView(this);t.setText(label);t.setGravity(Gravity.CENTER);
        t.setTextColor(ui.accent);t.setTextSize(14);
        t.setPadding(dp(5),dp(3),dp(5),dp(3));t.setMinHeight(dp(44));t.setFocusable(true);
        t.setOnClickListener(v->action.run());return t;
    }
    // WebView owns the session. Flush its own store off the main thread. Session
    // lifetimes are unchanged, and the application never reads a cookie value.
    private void persistCookies(CookieManager manager){
        if(worker.isShutdown() || !flushing.compareAndSet(false,true))return;
        worker.execute(()->{
            try{manager.flush();}
            catch(RuntimeException ignored){}
            finally{flushing.set(false);}
        });
    }
    private void persistBrowser(){
        if(school==null)return;
        try{persistCookies(CookieManager.getInstance());}catch(RuntimeException ignored){}
    }
    private void noteVisit(String url){
        boolean prior=prefs.getBoolean(SEEN_HOME,false);
        boolean hint=Portal.hintAfter(url,prior);
        if(!Portal.hintAfter(url,true)){
            pendingStudent="";
            if(url!=null&&Uri.parse(url).getPath().startsWith("/student/logout")){forgetName();ui.redraw();}
        }
        if(hint!=prior)prefs.edit().putBoolean(SEEN_HOME,hint).apply();
        if(Portal.isHome(url))persistBrowser();
    }
    private void goEntry(String url){
        if(school==null||reading)return;
        pendingStudent="";tryingHome=Portal.isHome(url);ui.resetRead();school.stopLoading();
        school.loadUrl(url);
    }
    private void openSchool(String entry){
        if(school!=null||jobs>0)return;
        tryingHome=Portal.isHome(entry);
        ui.resetRead();
        portal=new LinearLayout(this);portal.setOrientation(LinearLayout.VERTICAL);portal.setBackgroundColor(ui.bg);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(ui.iconAction("close","关闭教务网页",this::closeSchool),dp(50),-1);
        host=button("加载中",()->{if(school!=null)school.reload();});host.setTextSize(14);
        host.setTextColor(ui.ink);host.setSingleLine(true);host.setContentDescription("学校域名，点击刷新");
        top.addView(host,new LinearLayout.LayoutParams(0,-1,1));
        top.addView(ui.iconAction("help","查看导入步骤",()->ui.guide(true)),dp(46),-1);
        top.addView(ui.iconAction("refresh","刷新网页",()->{if(school!=null)school.reload();}),dp(50),-1);
        portal.addView(top,-1,dp(52));
        ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);portal.addView(progress,-1,dp(3));
        LinearLayout nav=new LinearLayout(this);nav.setBackgroundColor(ui.soft);
        nav.addView(button("统一身份认证",()->goEntry(Portal.STUDENT)),new LinearLayout.LayoutParams(0,-1,1));
        nav.addView(button("教务登录",()->goEntry(Portal.entry(true,prefs.getBoolean(SEEN_HOME,false)))),new LinearLayout.LayoutParams(0,-1,1));
        portal.addView(nav,-1,dp(46));
        caption=new TextView(this);caption.setGravity(Gravity.CENTER);
        caption.setText(tryingHome?"正在返回教务首页…":"正在打开学校页面…");caption.setTextColor(ui.muted);caption.setTextSize(13);
        caption.setPadding(dp(12),dp(8),dp(12),dp(8));caption.setMinHeight(dp(44));
        caption.setOnClickListener(v->ui.guide(true));caption.setFocusable(true);
        caption.setLineSpacing(dp(2),1);
        caption.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        readAction=ui.button("读取课表",16,NativeScreen.WHITE,NativeScreen.PRIMARY,this::readSchool);
        readAction.setVisibility(View.GONE);
        WebView w=school=view();
        w.getSettings().setBuiltInZoomControls(true);w.getSettings().setDisplayZoomControls(false);
        w.getSettings().setUseWideViewPort(true);w.getSettings().setLoadWithOverviewMode(true);
        w.getSettings().setSupportMultipleWindows(false);
        w.setFocusableInTouchMode(true);w.setFocusable(true);
        CookieManager.getInstance().setAcceptCookie(true);
        // Keep Android's built-in, origin-labelled JS alert, confirmation and prompt dialogs.
        w.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView view,int percent){
                if(view!=school)return;
                progress.setProgress(percent);progress.setVisibility(percent<100?View.VISIBLE:View.INVISIBLE);
            }
        });
        w.setWebViewClient(new WebViewClient(){
            private boolean failed,mainFailure;
            void warn(String reason){
                if(school!=w)return;
                failed=true;caption.setText(reason+"。请刷新或切换登录方式。");caption.setTextColor(ui.red);nav.setVisibility(View.VISIBLE);
            }
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                if(school==v){closeSchool();webProblem();}
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                if(!r.isForMainFrame())return false;
                String url=r.getUrl().toString();
                String target=Portal.upgradeStudentLink(url,r.getMethod());
                if(target!=null){
                    v.loadUrl(target);return true;
                }
                if(!Portal.allowed(url)){
                    warn("此跳转不属于学校 HTTPS 页面");return true;
                }
                return false;
            }
            @Override public void onPageStarted(WebView v,String u,android.graphics.Bitmap icon){
                if(school!=w)return;
                endRead();
                if(!Portal.allowed(u)){v.stopLoading();host.setText("地址已拦截");warn("学校页面地址异常");return;}
                failed=false;mainFailure=false;host.setText(Uri.parse(u).getHost());
                caption.setText("正在加载学校页面…");caption.setTextColor(ui.muted);readAction.setVisibility(View.GONE);
            }
            @Override public void onPageCommitVisible(WebView v,String url){
                if(v==school && !mainFailure && Portal.isHome(url))noteVisit(url);
            }
            @Override public void onPageFinished(WebView v,String url){
                if(school!=v || !Portal.allowed(url))return;
                if(v.getUrl()!=null&&!url.equals(v.getUrl()))return;
                String h=Uri.parse(url).getHost();host.setText(h);
                boolean login=!Portal.canRead(url);
                if(!mainFailure){
                    noteVisit(url);
                    tryingHome=false;
                }
                nav.setVisibility(login||failed||url.equals("https://jw.ahnu.edu.cn/")?View.VISIBLE:View.GONE);
                readAction.setVisibility(login||mainFailure?View.GONE:View.VISIBLE);
                if(!failed)caption.setText(login?"登录后点左上角「课程与教材」  ·  查看步骤":Portal.GUIDE);
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError err){
                if(r.isForMainFrame()){mainFailure=true;warn("页面未能加载（错误 "+err.getErrorCode()+"）");}
                else if(r.getUrl().getPath()!=null && r.getUrl().getPath().endsWith(".js"))warn("页面脚本加载失败");
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse res){
                if(r.isForMainFrame()){
                    mainFailure=true;
                    if(v==school && Portal.expired(tryingHome,r.getUrl().toString(),res.getStatusCode())){
                        prefs.edit().remove(SEEN_HOME).apply();
                        goEntry(Portal.DIRECT);
                        return;
                    }
                    warn("学校页面返回 HTTP "+res.getStatusCode());
                }
                else if(r.getUrl().getPath()!=null && r.getUrl().getPath().endsWith(".js"))warn("部分脚本加载失败");
            }
            @Override public void onReceivedSslError(WebView v,SslErrorHandler h,android.net.http.SslError e){
                h.cancel();mainFailure=true;warn("无法验证学校网站证书");
            }
        });
        portal.addView(w,new LinearLayout.LayoutParams(-1,0,1));ui.panel.setVisibility(View.GONE);
        portal.addView(caption,-1,-2);
        LinearLayout.LayoutParams actionParams=new LinearLayout.LayoutParams(-1,-2);
        actionParams.setMargins(dp(20),0,dp(20),dp(12));portal.addView(readAction,actionParams);
        root.addView(portal);w.requestFocus();
        w.loadUrl(entry);
    }
    private void endRead(){
        readId++;reading=false;root.removeCallbacks(readTimeout);
        if(readAction!=null){readAction.setEnabled(true);readAction.setText("读取课表");}
    }
    private void readSchool(){
        if(reading||jobs>0)return;
        WebView w=school;if(w==null || w.getUrl()==null){say("页面仍在加载，请稍候");return;}
        if(!Portal.canRead(w.getUrl())){say("请登录后进入「课程与教材 → 我的课表 → 全部课程」");return;}
        reading=true;readAction.setEnabled(false);readAction.setText("正在读取…");
        String sourceUrl=w.getUrl();
        int ticket=++readId;
        root.postDelayed(readTimeout,12000);
        try{w.evaluateJavascript(asset("collect.js"),raw->{
            if(w!=school||ticket!=readId)return;
            root.removeCallbacks(readTimeout);
            if(!sourceUrl.equals(w.getUrl())){endRead();return;}
            try{
                Object item=new JSONTokener(raw).nextValue();
                if(!(item instanceof String) || ((String)item).isEmpty()){endRead();caption.setText(Portal.GUIDE);ui.guide(true);return;}
                JSONObject result=new JSONObject((String)item);
                if(result.has("student"))pendingStudent=result.optString("student");
                else if(!pendingStudent.isEmpty()&&!result.has("reviewDate"))result.put("student",pendingStudent);
                if(result.optString("text").isEmpty()){endRead();caption.setText("已读到首周日期。请点右上角「全部课程」，再读取课表。");}
                send("collected",result);
            }catch(Exception e){endRead();say("读取失败，请刷新「全部课程」后重试");}
        });}catch(RuntimeException e){endRead();say("读取失败，请刷新页面后重试");}
    }
    private void closeSchool(){
        if(portal==null)return;
        pendingStudent="";persistBrowser();endRead();
        WebView w=school;school=null;readAction=null;host=null;caption=null;
        root.removeView(portal);
        if(w!=null){portal.removeView(w);w.destroy();}
        portal=null;ui.panel.setVisibility(View.VISIBLE);
    }
    @Override public void onBackPressed(){
        if(school!=null){if(Portal.isHome(school.getUrl())||!school.canGoBack())closeSchool();else school.goBack();return;}
        if(!ui.back())moveTaskToBack(true);
    }
    @Override protected void onDestroy(){closeSchool();worker.shutdown();super.onDestroy();}
}
