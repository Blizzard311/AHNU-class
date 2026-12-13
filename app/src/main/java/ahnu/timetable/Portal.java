package ahnu.timetable;

import java.net.URI;
import java.util.Locale;

/** Public student entry points. No credential handling or automatic submission. */
public final class Portal {
    private static final String JW="jw.ahnu.edu.cn";
    public static final String DIRECT="https://"+JW+"/student/login";
    public static final String STUDENT="https://"+JW+"/student/sso/login";
    public static final String HOME="https://"+JW+"/student/home";
    public static final String GUIDE="左上角「课程与教材」 → 「我的课表」\n右上角「全部课程」 → 读取课表";
    private Portal(){}
    // Keep only the fact that the public student home was visited. Never keep the
    // post-login URL, query, page content or a second copy of any browser cookies.
    public static String entry(boolean direct,boolean seenHome){
        if(!direct)return STUDENT;
        return seenHome?HOME:DIRECT;
    }
    public static boolean isHome(String url){
        if(!allowed(url))return false;
        URI u=URI.create(url);
        return JW.equalsIgnoreCase(u.getHost()) &&
            ("/student/home".equals(u.getRawPath())||"/student/home/".equals(u.getRawPath()));
    }
    public static boolean hintAfter(String url,boolean previous){
        if(isHome(url))return true;
        if(!allowed(url))return previous;
        URI u=URI.create(url);
        if(!JW.equalsIgnoreCase(u.getHost()))return previous;
        String path=u.getRawPath().replaceFirst("/+$","");
        if(path.equals("/student/login")||path.equals("/student/logout")||path.equals("/login"))return false;
        return previous;
    }
    public static boolean expired(boolean retryingHome,String url,int status){
        return retryingHome && isHome(url) && (status==401 || status==403);
    }
    public static boolean allowed(String url){
        try{
            URI u=new URI(url);
            if(!"https".equalsIgnoreCase(u.getScheme()) || u.getRawUserInfo()!=null ||
                    u.getHost()==null || (u.getPort()!=-1 && u.getPort()!=443))return false;
            String h=u.getHost().toLowerCase(Locale.ROOT);
            return h.equals("ahnu.edu.cn")||h.endsWith(".ahnu.edu.cn");
        }catch(Exception ex){return false;}
    }
    public static boolean isStudentLogin(String url){
        if(!allowed(url))return false;
        URI u=URI.create(url);
        return JW.equalsIgnoreCase(u.getHost()) && "/student/login".equals(u.getPath());
    }
    /** A signed-in page may keep the site root while its embedded timetable changes. */
    public static boolean canRead(String url){
        if(!allowed(url))return false;
        URI u=URI.create(url);
        if(!JW.equalsIgnoreCase(u.getHost()))return false;
        String path=u.getPath().replaceFirst("/+$","");
        return !path.equals("/student/login") && !path.equals("/student/sso/login") && !path.equals("/login") && !path.equals("/student/logout");
    }
    // Only re-open the two known public student GET links. Never replay a form or forward parameters.
    public static String upgradeStudentLink(String url,String method){
        if(!"GET".equalsIgnoreCase(method))return null;
        try{
            URI u=new URI(url);
            if(!"http".equalsIgnoreCase(u.getScheme()) || !JW.equalsIgnoreCase(u.getHost())
                    || u.getRawUserInfo()!=null || u.getRawQuery()!=null || u.getRawFragment()!=null
                    || (u.getPort()!=-1&&u.getPort()!=80))return null;
            if("/student/login".equals(u.getRawPath()))return DIRECT;
            if("/student/sso/login".equals(u.getRawPath()))return STUDENT;
        }catch(Exception ignored){}
        return null;
    }
}
