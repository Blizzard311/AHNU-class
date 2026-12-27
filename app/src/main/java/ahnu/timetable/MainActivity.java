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
import android.provider.CalendarContract;
import android.provider.CalendarContract.Events;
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
    UpdateController updates;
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
        root.postDelayed(nextUpdate,Math.max(300,ui.nextRefresh-now+100));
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
    private Runnable afterPermission,deniedPermission;
    private static final String STATE_ICS = "pendingIcsToken";
    private String pendingIcs;
    private String calendarAfterPost;
    private long pendingDate;
    private PendingIcs icsDrafts;
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if(pendingIcs!=null)out.putString(STATE_ICS,pendingIcs);
        if(calendarAfterPost!=null)out.putString("calendarAfterPost",calendarAfterPost);
        out.putLong("pendingDate",pendingDate);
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
        if(state!=null)calendarAfterPost=state.getString("calendarAfterPost");
        prefs=getSharedPreferences("options",MODE_PRIVATE);
        updates=new UpdateController(this);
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
        if(state!=null)pendingDate=state.getLong("pendingDate");
        else if(Alerts.DATE.equals(getIntent().getAction()))pendingDate=getIntent().getLongExtra("at",0);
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
                        ui.restore(null,courseFile);deliverDate();refreshHome();
                        say("本机课表无法读取，请重新导入。手机日历不受影响。");
                    });
                    return;
                }
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    schedule=restored;ui.restore(restored,courseFile);deliverDate();
                });
            });
        }else deliverDate();
    }
    private void deliverDate(){
        if(pendingDate>0&&school==null&&!isDestroyed()&&!isFinishing()&&ui.notificationDay(pendingDate))
            pendingDate=0;
    }
    @Override protected void onNewIntent(Intent i){
        super.onNewIntent(i);setIntent(i);
        if(Alerts.DATE.equals(i.getAction()))pendingDate=i.getLongExtra("at",0);
        deliverDate();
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
        updates.resume();
    }
    @Override protected void onPause(){
        foreground=false;refreshId++;root.removeCallbacks(nextUpdate);persistBrowser();super.onPause();
    }
    void refreshHome(){
        if(!foreground||isDestroyed()||isFinishing())return;
        int seq=++refreshId;
        if((schedule!=null&&!ui.readingCalendar())||checkSelfPermission(Manifest.permission.READ_CALENDAR)!=PackageManager.PERMISSION_GRANTED){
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
                deliverDate();
                if(type.equals("synced")||type.equals("unchanged")||type.equals("info"))refreshHome();
            }
        });
    }
    private void fail(Throwable e){
        String msg="操作未完成，请核对日历权限和已有事件，也可以导出日历文件";
        if(e instanceof IllegalArgumentException || e instanceof IllegalStateException)msg=e.getMessage();
        else if(e instanceof java.time.DateTimeException)msg="日期或节次时间无效，请检查设置";
        else if(e instanceof IOException)msg="文件保存失败，请重新选择位置";
        send("error",json("message",msg));
    }
    private void say(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void cancel(){send("cancel",json());}
    private void confirm(String title,String message,String ok,Runnable yes){
        showConfirmation(title,message,ok,yes,false);
    }
    private void confirmWrite(String title,String message,Runnable yes){
        showConfirmation(title,message,getString(R.string.write_calendar),yes,true);
    }
    private void showConfirmation(String title,String message,String ok,Runnable yes,boolean calendar){
        boolean[] resolved={false};
        Runnable decline=()->{if(!resolved[0]){resolved[0]=true;cancel();}};
        Runnable accept=()->{
            if(resolved[0])return;
            resolved[0]=true;
            try{yes.run();}catch(RuntimeException e){fail(e);}
        };
        if(calendar)ui.writeDialog(title,message,accept,decline);
        else new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("取消",(d,w)->decline.run()).setPositiveButton(ok,(d,w)->accept.run())
            .setOnCancelListener(d->decline.run()).show();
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
                updates.showPending();
            });}
        });
    }
    boolean calendarAccess(){
        return checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED &&
               checkSelfPermission(Manifest.permission.WRITE_CALENDAR)==PackageManager.PERMISSION_GRANTED;
    }
    // Some vendor apps accept only one form of a system intent. Try another form
    // only when Android rejected the first, never after an accepted request.
    static boolean openExternal(Context context,Intent intent){
        if(intent==null)return false;
        try{context.startActivity(intent);return true;}
        catch(ActivityNotFoundException|SecurityException|IllegalArgumentException|IllegalStateException rejected){return false;}
    }
    void openNotificationSettings(String channel){
        Alerts.channels(this);
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(manager.areNotificationsEnabled()&&manager.getNotificationChannel(Alerts.active(this,channel))!=null){
            Intent i=new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,Alerts.active(this,channel));
            if(openExternal(this,i))return;
        }
        openPermission(false);
    }
    private boolean shouldRequestPost(){
        return Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
            &&(!prefs.getBoolean("askedPost",false)||shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS));
    }
    void checkAlerts(boolean wake){checkAlerts(wake,false);}
    void checkAlerts(boolean wake,boolean manual){
        Alerts.channels(this);
        if(shouldRequestPost()){
            prefs.edit().putBoolean("askedPost",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},76);
        }else if(!Alerts.enabled(this,wake?Alerts.WAKE:manual?Alerts.MANUAL:Alerts.LESSON)){
            String channel=wake?Alerts.WAKE:manual?Alerts.MANUAL:Alerts.LESSON;
            new AlertDialog.Builder(this).setTitle("开启 AHNU-class 通知")
                .setMessage("设置已保存。请允许通知，并开启对应的通知类别，才能收到提醒或关闭响铃。")
                .setNegativeButton("稍后",null).setPositiveButton("通知设置",(d,w)->openNotificationSettings(channel)).show();
        }else if(wake&&!Alerts.exact(this))askExact();
    }
    private void askExact(){
        new AlertDialog.Builder(this).setTitle("允许闹钟和提醒")
            .setMessage("按上课时间准时响铃需要系统授权。开启后回到 AHNU-class 即可。")
            .setNegativeButton("稍后",null).setPositiveButton("去开启",(d,w)->openPermission(true)).show();
    }
    void openPermission(boolean exact){
        Intent i=exact?new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM",Uri.parse("package:"+getPackageName())):
            new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());
        if(openExternal(this,i))return;
        if(!exact&&openExternal(this,new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:"+getPackageName())))){
            say("请在应用信息中打开「通知管理」");return;
        }
        say(exact?"请在系统设置中搜索「闹钟和提醒」，允许 AHNU-class 使用":"请从系统设置中开启 AHNU-class 的通知");
    }
    boolean readyForPrompt(){
        return foreground&&!isDestroyed()&&!isFinishing()&&school==null&&jobs==0&&ui.canPrompt()&&hasWindowFocus();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus&&updates!=null)updates.showPending();
    }
    void offerSavedCalendar(String id,boolean notify){
        if(notify&&shouldRequestPost()){
            calendarAfterPost=id;
            checkAlerts(false,true);
            return;
        }
        Planner.Entry entry=ui.manualEntry(id);
        if(entry!=null&&entry.row==null)addToCalendar(entry);
        else say("请打开已保存的安排，选择「添加到日历」");
    }
    void addToCalendar(Planner.Entry entry){
        LinearLayout choices=new LinearLayout(this);
        choices.setOrientation(LinearLayout.VERTICAL);choices.setPadding(dp(20),0,dp(20),0);
        CheckBox note=new CheckBox(this),alarm=new CheckBox(this);
        note.setText("同时写入备注");
        alarm.setText(getString(R.string.new_calendar_reminder,PlanEditor.lead(entry.before)));
        if(!entry.item.description.isEmpty())choices.addView(note);
        if(entry.before>=0)choices.addView(alarm);
        Agenda.Item row=entry.item;
        String time=row.date+"  "+Agenda.clock(row.start)+"–"+Agenda.clock(row.end);
        String hint=entry.before<0?"":Alerts.enabled(this,Alerts.MANUAL)?
            "应用提醒独立生效，开启日历提醒可能收到两次通知。":"应用通知尚未开启，可在「提醒与闹钟」中设置。";
        new AlertDialog.Builder(this).setTitle("添加到日历").setView(choices)
            .setMessage(entry.type+" · "+row.title+"\n"+time+(row.place.isEmpty()?"":"\n"+row.place)+
                "\n\n直接写入「"+CalendarStore.LABEL+"」。"+hint)
            .setPositiveButton("直接写入",(d,w)->{
                Schedule.Event event=entry.calendarEvent(note.isChecked(),alarm.isChecked());
                access(()->reviewManual(event),()->otherCalendar(event,"未授权日历，仍可使用以下方式添加。"));
            })
            .setNeutralButton("其他方式",(d,w)->otherCalendar(entry.calendarEvent(note.isChecked(),alarm.isChecked()),
                "无需日历权限。请只选一种方式，避免重复添加。"))
            .setNegativeButton("取消",null).show();
    }
    private void reviewManual(Schedule.Event event){
        task("正在核对手动日程…",()->{
            try{
                CalendarStore.Plan plan=store.inspectManual(event);
                if(plan.changed==0){
                    if(plan.added>0)store.writeManual(event,plan);
                    manualSaved(event,plan.same>0?"日历中已有这项安排":"已写入手机日历");
                    return;
                }
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    confirm("更新已有日程？",plan.example+"\n\n将替换原日程的标题、时间、地点和备注，保留原有日历提醒。"+
                        (event.description.isEmpty()?"本次未包含备注，原备注将清空。":""),"确认更新",()->
                        task("正在更新手动日程…",()->{
                            try{store.writeManual(event,plan);manualSaved(event,"已更新手机日历");}
                            catch(Exception e){manualFailed(event,e);}
                        }));
                });
            }catch(Exception e){manualFailed(event,e);}
        });
    }
    private void manualSaved(Schedule.Event event,String title){
        runOnUiThread(()->{
            if(isDestroyed()||isFinishing())return;
            new AlertDialog.Builder(this).setTitle(title)
                .setMessage(event.title+"\n"+Agenda.day(event.start)+"  "+Agenda.clock(event.start)+
                    "\n\n请在手机日历中勾选「"+CalendarStore.LABEL+"」。以后修改或删除应用内的安排，不会自动更改手机日历。")
                .setNegativeButton("完成",null).setPositiveButton("查看日历",(d,w)->action(json("action","calendar","time",event.start))).show();
        });
    }
    private void manualFailed(Schedule.Event event,Exception error){
        runOnUiThread(()->{
            if(isDestroyed()||isFinishing())return;
            String reason=error instanceof IllegalStateException?error.getMessage():"手机日历未能完成写入或核对。";
            otherCalendar(event,reason+"\n请先检查手机日历，确定没有这条日程后再使用其他方式。");
        });
    }
    private void otherCalendar(Schedule.Event event,String reason){
        new AlertDialog.Builder(this).setTitle("其他添加方式").setMessage(reason+
            "\n\n打开手机日历后，请核对时间和提醒，再点保存。也可以导出日历文件，稍后导入。")
            .setPositiveButton("打开日历",(d,w)->editInCalendar(event))
            .setNeutralButton("导出文件",(d,w)->exportManual(event)).setNegativeButton("取消",null).show();
    }
    private void editInCalendar(Schedule.Event event){
        Intent insert=new Intent(Intent.ACTION_INSERT,Events.CONTENT_URI)
            .putExtra(Events.TITLE,event.title).putExtra(Events.EVENT_LOCATION,event.location)
            .putExtra(Events.DESCRIPTION,event.description).putExtra(Events.EVENT_TIMEZONE,CalendarStore.TZ)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,event.start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,event.end);
        if(openExternal(this,insert))return;
        // MIME-only editors may expose INSERT, EDIT, or both. setType clears the URI.
        Intent typed=new Intent(insert).setType("vnd.android.cursor.item/event");
        if(openExternal(this,typed)||openExternal(this,new Intent(typed).setAction(Intent.ACTION_EDIT)))return;
        confirm("无法打开手机日历","可以先保存日历文件，再用手机日历打开。",getString(R.string.export_calendar),()->exportManual(event));
    }
    private void exportManual(Schedule.Event event){
        exportIcs(Collections.singletonList(event),"AHNU-class-"+Agenda.day(event.start)+".ics");
    }
    private void access(Runnable ready){
        access(ready,()->send("error",json("message","未授权日历。可以导出日历文件，或在系统设置中授予日历权限。")));
    }
    private void access(Runnable ready,Runnable denied){
        if(calendarAccess()){ready.run();return;}
        afterPermission=ready;deniedPermission=denied;
        requestPermissions(new String[]{Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR},PERMS);
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] grants){
        super.onRequestPermissionsResult(req,p,grants);
        if(req==76){
            Alerts.refresh(this);ui.permissionsChanged();
            if(calendarAfterPost!=null){
                String id=calendarAfterPost;calendarAfterPost=null;
                offerSavedCalendar(id,false);
                return;
            }
            if(grants.length==0||grants[0]!=0)say("已保留设置。允许通知后，AHNU-class 才能发送提醒和响铃。");
            else if(!Alerts.exact(this)&&ui.wakeRequested())askExact();
            return;
        }
        if(req!=PERMS)return;
        Runnable f=calendarAccess()?afterPermission:deniedPermission;
        afterPermission=deniedPermission=null;
        if(f==null)return;
        f.run();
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
                confirm("清除登录状态","将清除首页姓名和应用内的教务登录信息。下次可能需要重新登录。手机浏览器不受影响。","清除",()->{
                    prefs.edit().remove(SEEN_HOME).apply();
                    forgetName();ui.redraw();
                    WebStorage.getInstance().deleteAllData();
                    CookieManager.getInstance().removeAllCookies(ok->{
                        persistCookies(CookieManager.getInstance());
                        send("info",json("message","已清除教务登录状态"));
                    });
                });break;
            case "prefs": prefs.edit().putString("options",o.getJSONObject("value").toString()).apply();Alerts.refresh(this);break;
            case "readCalendar":
                access(()->send("info",json("message","正在读取 AHNU-class 日历")));break;
            case "viewCalendar":
                access(()->{cancel();ui.calendarView(null);});break;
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
                    if(matches.isEmpty()){send("info",json("message","这个学期没有 AHNU-class 直接写入的日程"));return;}
                    runOnUiThread(()->{if(!isDestroyed())confirm("移除 "+matches.size()+" 次课？",
                        "仅移除 AHNU-class 直接写入的、首周为 "+term+" 的课程，包含过去的日程。此操作无法撤销。从文件导入的日程会保留。",
                        "确认移除",()->task("正在移除课次…",()->{store.remove(term,matches);send("info",json("message","已移除 "+matches.size()+" 次课"));}));});
                }));break;
            case "sync":case "export":prepare(o);break;
            case "calendar":
                long time=o.optLong("time",-1);
                if(time>0&&openExternal(this,new Intent(Intent.ACTION_VIEW,CalendarContract.CONTENT_URI
                    .buildUpon().appendPath("time").appendPath(String.valueOf(time)).build())))break;
                if(!openExternal(this,new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)))
                    say("请打开手机日历，勾选「"+CalendarStore.LABEL+"」");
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
                "新增课次"+(reminder<0?"不提醒":"提前 "+reminder+" 分钟提醒")+"，已有日历提醒保持不变。";
        Runnable export=()->exportIcs(events,"AHNU-class-"+s.monday+".ics");
        if(sync){
            if(calendarAccess())review(s,events,warning+range,false);
            else confirmWrite(getString(R.string.write_lessons,events.size())+"？",warning+range+
                    "\n\n需要日历权限才能写入。",()->access(
                        ()->review(s,events,warning+range,true),
                        ()->confirm("未授权日历","没有写入手机日历。可将选中的 "+events.size()+
                            " 次课保存为日历文件，再用手机日历打开。",getString(R.string.export_calendar),export)));
        }else{
            if(conflict)confirm("仍然导出？",warning+"请确认是否保留冲突的日程。","导出",export);
            else export.run();
        }
    }
    private void exportIcs(List<Schedule.Event> events,String fileName){
        if(pendingIcs!=null){cancel();say("请先完成或取消上一次导出");return;}
        try{
            pendingIcs=icsDrafts.stage(CourseCalendar.ics(events));
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/calendar").putExtra(Intent.EXTRA_TITLE,fileName);
            startActivityForResult(i,SAVE);
        }catch(Exception e){
            icsDrafts.discard(pendingIcs);
            pendingIcs=null;
            fail(e instanceof ActivityNotFoundException?new IllegalStateException("未找到系统文件保存工具"):e);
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
                    confirm("所选课次已是最新",plan.details()+"\n\n无需重复写入。",oldStart==0?"完成":"查看旧课程",()->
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
                confirmWrite(plan.changed>0?"确认更新日历？":getString(R.string.write_lessons,plan.added)+"？",
                        (plan.added==events.size()&&plan.missing==0?"":plan.details()+"\n\n")+range+note,commit);
            });
        });
    }
    void reviewAlerts(LocalDate monday,int minutes){
        access(()->inspectAlerts(monday,minutes),()->send("error",json("message",
            "未授予日历读写权限。默认提醒已保留，已有课次没有变化。")));
    }
    private void inspectAlerts(LocalDate monday,int minutes){
        task("正在核对日历提醒…",()->{
            Map<String,CalendarStore.Entry> pending=store.alertChanges(monday,minutes,System.currentTimeMillis());
            if(pending.isEmpty()){send("info",json("message","本学期已有课次的提醒无需调整"));return;}
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                String label=minutes<0?"关闭提醒":"提前 "+minutes+" 分钟提醒";
                new AlertDialog.Builder(this).setTitle("更新已有课程的提醒？")
                    .setMessage("本学期有 "+pending.size()+" 次未开始的课可改为"+label+
                        "。\n\n只更新「"+CalendarStore.LABEL+"」中的课程，保留多个提醒和手动日程。取消不影响默认设置。")
                    .setNegativeButton("取消",(d,w)->cancel()).setOnCancelListener(d->cancel())
                    .setPositiveButton("更新提醒",(d,w)->task("正在更新日历提醒…",()->{
                        int count=store.updateAlerts(monday,pending,minutes,System.currentTimeMillis());
                        send("info",json("message","已更新 "+count+" 次课的提醒"));
                    })).show();
            });
        });
    }
    void removeOne(Agenda.Item item){
        confirm("移除这一次课？",item.title+"\n"+item.date+"   "+Agenda.clock(item.start)+"–"+Agenda.clock(item.end)
                +"\n\n只移除这条 AHNU-class 日程。以后重新导入课表时，仍需取消勾选此课次。","确认移除",()->
            access(()->task("正在移除课次…",()->{
                store.removeOne(item);
                send("info",json("message","已移除这一次课"));
            })));
    }
    @Override protected void onActivityResult(int req,int code,Intent data){
        super.onActivityResult(req,code,data);
        if(req==UpdateController.SOURCES){updates.permissionResult();return;}
        if(req!=SAVE)return;
        String token=pendingIcs;pendingIcs=null;
        if(code!=RESULT_OK || data==null || data.getData()==null){
            icsDrafts.discard(token);
            cancel();
            return;
        }
        if(token==null){fail(new IllegalStateException("没有找到待保存的课表，请重新导出"));return;}
        Uri destination=data.getData();
        task("正在保存日历文件…",()->{
            try{
                byte[] bytes=icsDrafts.read(token);
                try(OutputStream out=getContentResolver().openOutputStream(destination,"wt")){
                    if(out==null)throw new IOException();
                    out.write(bytes);
                }
            }finally{icsDrafts.discard(token);}
            send("info",json("message","日历文件已保存。用手机日历打开后，确认导入即可。"));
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
                failed=true;caption.setText(getString(R.string.school_page_error,reason));caption.setTextColor(ui.red);nav.setVisibility(View.VISIBLE);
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
    int importReadId(){return readId;}
    boolean isImportReadCurrent(int ticket){return ticket==readId&&!isFinishing()&&!isDestroyed();}
    void cancelImportRead(int ticket){if(isImportReadCurrent(ticket))endRead();}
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
                if(result.optBoolean("reviewDate"))pendingStudent="";
                if(result.has("student"))pendingStudent=result.optString("student");
                else if(!pendingStudent.isEmpty()&&!result.has("reviewDate"))result.put("student",pendingStudent);
                if(result.optString("text").isEmpty()){
                    endRead();
                    caption.setText(result.optBoolean("reviewDate")?
                        "首周日期待核对。请点「全部课程」再读取，然后确认周一。":
                        "已读到首周日期。请点右上角「全部课程」，再读取课表。");
                }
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
        deliverDate();
        updates.showPending();
    }
    @Override public void onBackPressed(){
        if(school!=null){if(Portal.isHome(school.getUrl())||!school.canGoBack())closeSchool();else school.goBack();return;}
        if(!ui.back())moveTaskToBack(true);
    }
    @Override protected void onDestroy(){pendingDate=0;updates.destroy();closeSchool();worker.shutdown();super.onDestroy();}
}
