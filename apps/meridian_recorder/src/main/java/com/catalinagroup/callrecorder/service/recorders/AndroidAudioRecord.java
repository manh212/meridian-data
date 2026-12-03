package com.catalinagroup.callrecorder.service.recorders;

import android.content.Context;
import java.io.IOException;

/** New compatibility wrapper for the native binary supplied in the user's APK. */
public final class AndroidAudioRecord implements AutoCloseable {
    private long jniHandle_;
    private boolean started_;
    private int audioSourceFrom_;
    private static Boolean initResult_;
    public static synchronized boolean available(Context context) {
        if(initResult_==null) { try { System.loadLibrary("cubeacr");initResult_=nativeInit(context); } catch(Throwable e) { initResult_=false; } }
        return initResult_;
    }
    public AndroidAudioRecord(Context context,int source,int rate) throws IOException {
        if(!available(context))throw new IOException("Bộ ghi tương thích không hỗ trợ cấu hình này");
        audioSourceFrom_=source;
        int buffer=nativeGetInputBufferSize(rate,1,16);
        if(buffer<=0 || nativeCreate(context,1,rate,1,16,buffer*5,source,(byte)0)!=0 || jniHandle_==0) {
            close();throw new IOException("Không mở được bộ ghi tương thích");
        }
        int result=nativeStart(context,false,source,0);
        if(result!=0) { close();throw new IOException("Android từ chối nguồn tương thích: "+result); }
        started_=true;
    }
    public int read(byte[] bytes) { return nativeRead(bytes,bytes.length); }
    public void stop() { if(started_) { started_=false;try { nativeStop(); } catch(Throwable ignored) {} } }
    public void close() { stop();if(jniHandle_!=0) { try { nativeRelease(); } catch(Throwable ignored) {} jniHandle_=0; } }
    private static native boolean nativeInit(Context context);
    private static native int nativeSetAudioMode(int mode);
    private static native int nativeGetInputBufferSize(int rate,int channels,int format);
    private native int nativeCreate(Context context,int mode,int rate,int channels,int format,int buffer,int source,byte flags);
    private native int nativeStart(Context context,boolean force,int source,int mode);
    private native int nativeRead(byte[] buffer,int count);
    private native int nativeStop();
    private native boolean nativeRelease();
}
