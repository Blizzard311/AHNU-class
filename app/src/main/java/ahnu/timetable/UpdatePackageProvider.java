package ahnu.timetable;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Only the one verified cache file can be shared with the system installer. */
public final class UpdatePackageProvider extends ContentProvider {
    static Uri uri(Context c){return Uri.parse("content://"+c.getPackageName()+".update/apk");}
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){return "application/vnd.android.package-archive";}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!uri.equals(uri(getContext()))||!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(AppUpdate.apk(getContext()),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){
        String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor out=new MatrixCursor(columns);
        File file=AppUpdate.apk(getContext());
        if(!uri.equals(uri(getContext()))||!file.isFile())return out;
        Object[] values=new Object[columns.length];
        for(int i=0;i<columns.length;i++){
            if(columns[i].equals(OpenableColumns.DISPLAY_NAME))values[i]=AppUpdate.ASSET;
            else if(columns[i].equals(OpenableColumns.SIZE))values[i]=file.length();
        }
        out.addRow(values);return out;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
