package vn.ghiam.recorder.shell;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.util.Arrays;

public final class RecorderShellMain {
    private static final String DESCRIPTOR="vn.ghiam.cuocgoi.audio";
    private static final int OPEN=IBinder.FIRST_CALL_TRANSACTION,READ=OPEN+1,STOP=OPEN+2,PING=OPEN+3,DIAGNOSTICS=OPEN+4;
    private static final int RATE=16000;
    private static volatile Input input;
    private static final Object inputLock=new Object();

    public static void main(String[] args)throws Exception {
        if(android.os.Process.myUid()!=2000)throw new SecurityException("Cần chạy bằng ADB shell hoặc Shizuku shell");
        ShellSessionArgs session=ShellSessionArgs.parse(args);
        if(android.os.Build.VERSION.SDK_INT<31)throw new UnsupportedOperationException("Nguồn shell cần Android 12 trở lên");
        Looper.prepareMainLooper();
        Class<?> activityThread=Class.forName("android.app.ActivityThread");
        Object thread=activityThread.getDeclaredMethod("systemMain").invoke(null);
        Context system=(Context)activityThread.getDeclaredMethod("getSystemContext").invoke(thread);
        Context context=system.createPackageContext("com.android.shell",Context.CONTEXT_IGNORE_SECURITY);
        int ownerUid=context.getPackageManager().getApplicationInfo(session.ownerPackage,0).uid;
        IBinder endpoint=new Binder(){
            protected boolean onTransact(int code,Parcel request,Parcel reply,int flags){
                if(Binder.getCallingUid()!=ownerUid)throw new SecurityException("Sai ứng dụng điều khiển");
                request.enforceInterface(DESCRIPTOR);int value=request.readInt();
                byte[] data=null;String error="";long identity=Binder.clearCallingIdentity();
                long work=clearWorkSource();
                try {
                    if(code==OPEN){stop();synchronized(inputLock){input=open(context,value);}}
                    else if(code==READ){Input current=input;if(current==null)throw new IllegalStateException("Nguồn shell chưa mở");byte[] buffer=new byte[Math.min(16384,Math.max(512,value))];int count=current.read(buffer);if(count<=0)throw new IllegalStateException("Nguồn shell ngừng trả dữ liệu");data=Arrays.copyOf(buffer,count&~1);}
                    else if(code==STOP)stop();
                    else if(code==DIAGNOSTICS){Input current=input;data=(current==null?"state=closed":current.diagnostics()).getBytes("UTF-8");}
                    else return false;
                }catch(Throwable failure){error="Nguồn shell: "+rootCause(failure).getClass().getSimpleName();}
                finally{restoreWorkSource(work);Binder.restoreCallingIdentity(identity);}
                reply.writeNoException();reply.writeString(error);reply.writeByteArray(data);return true;
            }
        };
        Bundle extras=new Bundle();extras.putBinder("recorder",endpoint);
        Bundle registration=context.getContentResolver().call(Uri.parse("content://"+session.ownerPackage+".recorder.bridge"),"register",session.token,extras);
        IBinder owner=registration==null?null:registration.getBinder("owner");
        if(owner==null)throw new IllegalStateException("Meridian chưa chấp nhận phiên shell");
        owner.linkToDeath(()->{stop();System.exit(0);},0);
        long deadline=SystemClock.elapsedRealtime()+7200000L;Handler handler=new Handler(Looper.getMainLooper());
        handler.post(new Runnable(){public void run(){Parcel p=Parcel.obtain(),r=Parcel.obtain();boolean alive=false;try{alive=SystemClock.elapsedRealtime()<deadline&&owner.transact(PING,p,r,0)&&r.readInt()==1;}catch(Exception ignored){}finally{p.recycle();r.recycle();}if(alive)handler.postDelayed(this,2000);else{stop();System.exit(0);}}});
        Runtime.getRuntime().addShutdownHook(new Thread(RecorderShellMain::stop));
        System.out.println("Đã kết nối nguồn thu shell với Meridian. Phiên tự hết hạn sau 2 giờ.");Looper.loop();
    }

    private static Throwable rootCause(Throwable error){return error instanceof java.lang.reflect.InvocationTargetException&&error.getCause()!=null?error.getCause():error;}
    private static long clearWorkSource(){try{return (Long)Binder.class.getMethod("clearCallingWorkSource").invoke(null);}catch(Exception ignored){return -1;}}
    private static void restoreWorkSource(long value){if(value!=-1)try{Binder.class.getMethod("restoreCallingWorkSource",long.class).invoke(null,value);}catch(Exception ignored){}}
    private static void stop(){Input previous;synchronized(inputLock){previous=input;input=null;}if(previous!=null)previous.close();}

    private interface Input{int read(byte[] buffer);void close();String diagnostics();}

    private static Input open(Context context,int source)throws Exception {
        if(source==1001)return pair(direct(context,2),()->direct(context,3));
        if(source==1002){if(android.os.Build.VERSION.SDK_INT<34)throw new UnsupportedOperationException("Luồng thoại VoIP qua shell cần Android 14 trở lên");return pair(playback(context),()->direct(context,7));}
        if(source!=4)throw new IllegalArgumentException("Nguồn shell không hợp lệ");
        return direct(context,4);
    }

    private interface InputFactory{Input open()throws Exception;}
    private static Input pair(Input first,InputFactory factory)throws Exception {
        final Input second;try{second=factory.open();}catch(Exception error){first.close();throw error;}
        return new Input(){private byte[] extra=new byte[4096];
            public int read(byte[] buffer){int count=first.read(buffer);if(count<=0)return count;if(extra.length<buffer.length)extra=new byte[buffer.length];int other=second.read(extra);if(other<=0)return other;int end=Math.min(count,other)&~1;for(int i=0;i<end;i+=2){int a=(short)((buffer[i]&255)|(buffer[i+1]<<8));int b=(short)((extra[i]&255)|(extra[i+1]<<8));int mixed=Math.max(-32768,Math.min(32767,a+b));buffer[i]=(byte)mixed;buffer[i+1]=(byte)(mixed>>8);}return end;}
            public void close(){first.close();second.close();}
            public String diagnostics(){return "first={"+first.diagnostics()+"}; second={"+second.diagnostics()+"}";}
        };
    }

    private static Input direct(Context context,int source)throws Exception {
        AudioRecord.Builder builder=new AudioRecord.Builder().setAudioSource(source).setAudioFormat(format()).setBufferSizeInBytes(32768);
        builder.getClass().getMethod("setContext",Context.class).invoke(builder,context);
        if(source==1||source==6||source==7)builder.setPrivacySensitive(false);
        return start(builder.build(),"source_"+source,null);
    }

    private static AudioFormat format(){return new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();}

    private static Input playback(Context context)throws Exception {
        Class<?> ruleType=Class.forName("android.media.audiopolicy.AudioMixingRule"),ruleBuilderType=Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
        Object builder=ruleBuilderType.getConstructor().newInstance();
        ruleBuilderType.getMethod("setTargetMixRole",int.class).invoke(builder,ruleType.getField("MIX_ROLE_PLAYERS").getInt(null));
        Method add=ruleBuilderType.getMethod("addMixRule",int.class,Object.class);int match=ruleType.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null);
        for(int usage:new int[]{AudioAttributes.USAGE_VOICE_COMMUNICATION,AudioAttributes.USAGE_MEDIA})add.invoke(builder,match,new AudioAttributes.Builder().setUsage(usage).build());
        ruleBuilderType.getMethod("voiceCommunicationCaptureAllowed",boolean.class).invoke(builder,true);
        ruleBuilderType.getMethod("allowPrivilegedPlaybackCapture",boolean.class).invoke(builder,true);
        Object rule=ruleBuilderType.getMethod("build").invoke(builder);
        Class<?> mixType=Class.forName("android.media.audiopolicy.AudioMix"),mixBuilderType=Class.forName("android.media.audiopolicy.AudioMix$Builder");
        Object mixBuilder=mixBuilderType.getConstructor(ruleType).newInstance(rule);
        mixBuilderType.getMethod("setFormat",AudioFormat.class).invoke(mixBuilder,format());
        mixBuilderType.getMethod("setRouteFlags",int.class).invoke(mixBuilder,mixType.getField("ROUTE_FLAG_LOOP_BACK_RENDER").getInt(null));
        Object mix=mixBuilderType.getMethod("build").invoke(mixBuilder);
        Class<?> policyType=Class.forName("android.media.audiopolicy.AudioPolicy"),policyBuilderType=Class.forName("android.media.audiopolicy.AudioPolicy$Builder");
        Object policyBuilder=policyBuilderType.getConstructor(Context.class).newInstance(context);
        policyBuilderType.getMethod("addMix",mixType).invoke(policyBuilder,mix);
        Object policy=policyBuilderType.getMethod("build").invoke(policyBuilder);
        Method register=AudioManager.class.getDeclaredMethod("registerAudioPolicyStatic",policyType);register.setAccessible(true);
        if((Integer)register.invoke(null,policy)!=0)throw new SecurityException("Android từ chối chính sách thu thoại");
        Runnable cleanup=()->{try{Method method=AudioManager.class.getDeclaredMethod("unregisterAudioPolicyAsyncStatic",policyType);method.setAccessible(true);method.invoke(null,policy);}catch(Exception ignored){}};
        try{AudioRecord record=(AudioRecord)policyType.getMethod("createAudioRecordSink",mixType).invoke(policy,mix);if(record==null)throw new IllegalStateException("Không có luồng phát thoại");return start(record,"voip_playback",cleanup);}
        catch(Exception error){cleanup.run();throw error;}
    }

    private static Input start(AudioRecord record,String label,Runnable cleanup)throws Exception {
        try{if(record.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException("Nguồn thu chưa khởi tạo");record.startRecording();if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("Nguồn thu chưa chạy");}
        catch(Exception error){record.release();throw error;}
        return new Input(){private volatile boolean closed;private long samples,nonzero;private int peak;
            public int read(byte[] buffer){if(closed)return -1;int count=record.read(buffer,0,buffer.length);synchronized(this){for(int i=0;i+1<count;i+=2){int value=(short)((buffer[i]&255)|(buffer[i+1]<<8));samples++;if(value!=0)nonzero++;peak=Math.max(peak,Math.abs(value));}}return count;}
            public void close(){if(closed)return;closed=true;try{record.stop();}catch(Exception ignored){}record.release();if(cleanup!=null)cleanup.run();}
            public synchronized String diagnostics(){String state="unknown";try{android.media.AudioRecordingConfiguration configuration=record.getActiveRecordingConfiguration();state=configuration==null?"unknown":Boolean.toString(configuration.isClientSilenced());}catch(RuntimeException ignored){}return "role="+label+"; silenced="+state+"; samples="+samples+"; nonzero="+nonzero+"; peak="+peak;}
        };
    }
}
