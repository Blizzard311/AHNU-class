package ahnu.timetable;

import android.content.*;
import android.content.pm.*;
import android.provider.AlarmClock;
import java.util.*;

/** Clock apps differ in which standard actions they implement. An opened app is not a saved alarm. */
final class ClockLauncher {
    enum Result { REQUESTED, OPENED, UNAVAILABLE }
    private static final String[] CLOCKS={
        "com.coloros.alarmclock","com.oplus.alarmclock","com.oneplus.deskclock",
        "com.oneplus.alarmclock","com.oppo.alarmclock","com.android.deskclock",
        "com.google.android.deskclock","com.sec.android.app.clockpackage",
        "com.huawei.deskclock","com.hihonor.deskclock","com.bbk.clock"
    };
    private final Context context;
    private final PackageManager packages;
    ClockLauncher(Context context){
        this.context=context;
        packages=context.getPackageManager();
    }
    private boolean start(Intent intent){return MainActivity.openExternal(context,intent);}
    private Set<String> handlers(String action){
        Set<String> names=new LinkedHashSet<>();
        try{
            for(ResolveInfo info:packages.queryIntentActivities(new Intent(action),PackageManager.MATCH_DEFAULT_ONLY)){
                ActivityInfo activity=info.activityInfo;
                if(activity!=null&&activity.enabled&&activity.exported&&activity.packageName!=null)
                    names.add(activity.packageName);
            }
        }catch(SecurityException ignored){}
        return names;
    }
    // Some OEM clocks expose only a launcher activity. Only fall back to preinstalled
    // apps by package name. No schedule, label or other extras are sent to the launcher.
    private boolean launchClock(){
        for(String name:CLOCKS){
            try{
                ApplicationInfo info=packages.getApplicationInfo(name,0);
                if(info.enabled&&(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0
                    &&start(packages.getLaunchIntentForPackage(name)))return true;
            }catch(PackageManager.NameNotFoundException|SecurityException ignored){}
        }
        Set<String> names=handlers(AlarmClock.ACTION_SHOW_ALARMS);
        names.addAll(handlers(AlarmClock.ACTION_SET_ALARM));
        for(String name:names){
            try{if(start(packages.getLaunchIntentForPackage(name)))return true;}
            catch(SecurityException ignored){}
        }
        return false;
    }
    boolean open(boolean launcherFirst){
        if(launcherFirst&&launchClock())return true;
        if(start(new Intent(AlarmClock.ACTION_SHOW_ALARMS)))return true;
        return !launcherFirst&&launchClock();
    }
    Result send(Intent alarm){
        if(start(alarm))return Result.REQUESTED;
        // Retry only rejected requests, without optional extras, for clock implementations
        // which accept a package-scoped hour/minute intent but not the generic intent.
        for(String name:handlers(AlarmClock.ACTION_SET_ALARM)){
            Intent simple=new Intent(AlarmClock.ACTION_SET_ALARM).setPackage(name)
                .putExtra(AlarmClock.EXTRA_HOUR,alarm.getIntExtra(AlarmClock.EXTRA_HOUR,-1))
                .putExtra(AlarmClock.EXTRA_MINUTES,alarm.getIntExtra(AlarmClock.EXTRA_MINUTES,-1))
                .putExtra(AlarmClock.EXTRA_SKIP_UI,false);
            if(start(simple))return Result.REQUESTED;
        }
        return open(false)?Result.OPENED:Result.UNAVAILABLE;
    }
}
