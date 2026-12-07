package vn.ghiam.cuocgoi;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Registration is restricted to user-authorized ADB shell and a one-time token. */
public final class BridgeProvider extends ContentProvider {
    public boolean onCreate() { return true; }
    public Bundle call(String method,String token,Bundle extras) {
        int caller=Binder.getCallingUid();
        if(caller!=2000 && caller!=0)throw new SecurityException("Chỉ phiên ADB do người dùng cấp quyền");
        Context c=getContext();android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);
        String expected=p.getString("adb_token","");
        if(!"register".equals(method) || expected.isEmpty() || token==null || System.currentTimeMillis()>p.getLong("adb_until",0) || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),token.getBytes(StandardCharsets.UTF_8)) || !RecordService.armed)
            throw new SecurityException("Phiên ghép nối đã hết hạn hoặc chưa được cho phép");
        IBinder recorder=extras==null?null:extras.getBinder("recorder");
        if(recorder==null)throw new IllegalArgumentException("Thiếu bộ ghi");
        long identity=Binder.clearCallingIdentity();
        try {
        p.edit().remove("adb_token").remove("adb_until").apply();
        AudioInputs.bridge=recorder;
        try { recorder.linkToDeath(()->{if(AudioInputs.bridge==recorder){AudioInputs.bridge=null;RecordService.publish(c,"Đã ngắt kết nối nguồn shell");}},0); } catch(RemoteException e) { AudioInputs.bridge=null;throw new IllegalStateException(e); }
        Bundle result=new Bundle();result.putBinder("owner",new Binder() {
            protected boolean onTransact(int code,Parcel in,Parcel out,int flags) {
                if(code==AudioInputs.PING) { out.writeInt(AudioInputs.bridge==recorder&&(RecordService.armed || RecordService.recording)?1:0);return true; } return false;
            }
        });
        RecordService.publish(c,"Đã kết nối ADB; quyền ghi vẫn phụ thuộc điện thoại");return result;
        } finally {Binder.restoreCallingIdentity(identity);}
    }
    public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    public String getType(Uri u){return null;}
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
