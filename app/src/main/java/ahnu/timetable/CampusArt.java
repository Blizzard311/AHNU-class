package ahnu.timetable;

import android.content.Context;
import android.graphics.*;
import android.widget.FrameLayout;
import java.io.InputStream;
import java.io.IOException;
import java.util.concurrent.Executor;

/** The photographer's original WebP files stay intact. Only the displayed viewport is clipped. */
final class CampusArt extends FrameLayout {
    static final class Photos {
        private final Bitmap[] cache=new Bitmap[4];
        private final Executor executor;
        Photos(Executor executor){this.executor=executor;}
        void show(CampusArt target,boolean stone,boolean dark){
            int i=target.header?3:stone?1:dark?2:0;
            if(cache[i]!=null){target.picture=cache[i];return;}
            Context app=target.getContext().getApplicationContext();
            executor.execute(()->{
                Bitmap image;
                try(InputStream in=app.getAssets().open(target.header?"autumn.webp":stone?"motto.webp":dark?"library_night.webp":"library_day.webp")){
                    image=BitmapFactory.decodeStream(in);
                }catch(IOException e){return;}
                target.post(()->{
                    if(cache[i]==null)cache[i]=image;
                    target.picture=cache[i];target.invalidate();
                });
            });
        }
    }
    private final boolean stone,header,dark;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    private final Path edge=new Path();
    private final Matrix crop=new Matrix();
    private Bitmap picture;
    private LinearGradient gradient;
    CampusArt(Context context,Photos pool,boolean stone,boolean dark){
        this(context,pool,stone,dark,false);
    }
    CampusArt(Context context,Photos pool,boolean stone,boolean dark,boolean header){
        super(context);this.stone=stone;this.header=header;this.dark=dark;setWillNotDraw(false);pool.show(this,stone,dark);
    }
    boolean loaded(){return picture!=null;}
    @Override protected void onSizeChanged(int width,int height,int ow,int oh){
        super.onSizeChanged(width,height,ow,oh);
        float radius=24*getResources().getDisplayMetrics().density;
        edge.reset();edge.addRoundRect(0,0,width,height,radius,radius,Path.Direction.CW);
        if(header){
            gradient=new LinearGradient(0,0,Math.max(1,width),0,
                dark?new int[]{0xff302b29,0xff302b29,0xe6302b29,0x44342823,0x61342823}:
                     new int[]{0xffffedda,0xffffefdb,0xeaffeeda,0x2affefda,0x13ffefda},
                new float[]{0,.515f,.585f,.835f,1},Shader.TileMode.CLAMP);
            return;
        }
        boolean shortImage=!stone&&height<width*.54f;
        gradient=new LinearGradient(0,0,0,Math.max(1,height),
            new int[]{0x1dffb571,0x0affa86a,shortImage?0x882b2836:0x682b2836,0xcd1c2334,0xe9111d2c},
            new float[]{0,shortImage?.27f:.37f,shortImage?.55f:.62f,.87f,1},Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        c.save();c.clipPath(edge);
        c.drawColor(header?(dark?0xff302b29:0xffffedda):0xff324d71);
        if(picture!=null){
            float scale=1.016f*Math.max((float)w/picture.getWidth(),(float)h/picture.getHeight());
            crop.setScale(scale,scale);
            crop.postTranslate((header?w*.49f:(w-picture.getWidth()*scale)*.5f),(h-picture.getHeight()*scale)*(header?.61f:stone?.53f:.45f));
            paint.setShader(null);c.drawBitmap(picture,crop,paint);
        }
        paint.setShader(gradient);c.drawRect(0,0,w,h,paint);c.restore();
    }
}
