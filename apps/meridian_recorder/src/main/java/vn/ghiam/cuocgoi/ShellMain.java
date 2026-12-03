package vn.ghiam.cuocgoi;

import android.content.Context;
import android.net.Uri;
import android.os.*;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Runs only when the owner explicitly invokes the displayed command through ADB. */
public final class ShellMain {
    private static AudioInputs.Input input;
    public static void main(String[] args) throws Exception {
        if(android.os.Process.myUid()!=2000 && android.os.Process.myUid()!=0)throw new SecurityException("Cần khởi động bằng ADB shell");
        if(args.length!=1)throw new IllegalArgumentException("Thiếu mã ghép nối một lần");
        Looper.prepareMainLooper();
        Class<?> thread=Class.forName("android.app.ActivityThread");
        Method systemMain=thread.getDeclaredMethod("systemMain");systemMain.setAccessible(true);Object instance=systemMain.invoke(null);
        Method getContext=thread.getDeclaredMethod("getSystemContext");getContext.setAccessible(true);
        Context context=((Context)getContext.invoke(instance)).createPackageContext("com.android.shell",Context.CONTEXT_IGNORE_SECURITY);
        final int ownerUid=context.getPackageManager().getApplicationInfo(args.length>1?args[1]:"vn.ghiam.cuocgoi",0).uid;
        IBinder binder=new Binder() {
            protected boolean onTransact(int code,Parcel data,Parcel reply,int flags) {
                if(Binder.getCallingUid()!=ownerUid)throw new SecurityException("Sai ứng dụng điều khiển");
                data.enforceInterface(AudioInputs.DESCRIPTOR);int value=data.readInt();
                byte[] result=null;String error="";long identity=Binder.clearCallingIdentity();
                try {
                    if(code==AudioInputs.OPEN) {
                        stop();try {input=AudioInputs.nativeInput(context,4);}catch(Throwable e){input=AudioInputs.platform(4);}
                    } else if(code==AudioInputs.READ) {
                        if(input==null)throw new IllegalStateException("Bộ ghi ADB chưa mở");
                        byte[] bytes=new byte[Math.min(16384,Math.max(512,value))];int count=input.read(bytes);if(count<=0)throw new IllegalStateException("Nguồn ADB không trả âm thanh");result=Arrays.copyOf(bytes,count&~1);
                    } else if(code==AudioInputs.STOP)stop();else return false;
                }catch(Throwable e){error=e.getClass().getSimpleName()+": "+e.getMessage();}finally{Binder.restoreCallingIdentity(identity);}
                reply.writeNoException();reply.writeString(error);reply.writeByteArray(result);return true;
            }
        };
        Bundle request=new Bundle();request.putBinder("recorder",binder);
        Bundle registered=context.getContentResolver().call(Uri.parse("content://"+(args.length>1?args[1]:"vn.ghiam.cuocgoi")+".recorder.bridge"),"register",args[0],request);
        if(registered==null || registered.getBinder("owner")==null)throw new IllegalStateException("Ứng dụng chưa chấp nhận ghép nối");
        IBinder owner=registered.getBinder("owner");owner.linkToDeath(()->{stop();System.exit(0);},0);
        Handler handler=new Handler(Looper.getMainLooper());long until=SystemClock.elapsedRealtime()+2*60*60*1000L;
        handler.post(new Runnable(){public void run(){
            Parcel p=Parcel.obtain(),r=Parcel.obtain();boolean alive=false;
            try {alive=SystemClock.elapsedRealtime()<until && owner.transact(AudioInputs.PING,p,r,0) && r.readInt()==1;}catch(Exception ignored){}finally{p.recycle();r.recycle();}
            if(!alive){stop();System.exit(0);}else handler.postDelayed(this,2000);
        }});
        System.out.println("Đã kết nối Ghi âm cuộc gọi. Dừng trong ứng dụng để ngắt phiên.");Looper.loop();
    }
    private static void stop(){AudioInputs.Input current=input;input=null;if(current!=null){current.stop();current.close();}}
}
