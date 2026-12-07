package vn.ghiam.cuocgoi;

import vn.ghiam.recorder.shell.ShellSessionArgs;

public final class CallInputFlowTest {
    private static int passed;
    public static void main(String[] args){
        CallConsentSession consent=new CallConsentSession();
        int first=consent.begin(true);require(consent.pending());require(consent.accept(first,true,true));require(!consent.accept(first,true,true));passed++;
        int canceled=consent.begin(true);consent.cancel();require(!consent.accept(canceled,true,true));passed++;
        int ended=consent.begin(true);require(!consent.accept(ended,true,false));require(!consent.pending());passed++;
        int disarmed=consent.begin(true);require(!consent.accept(disarmed,false,true));passed++;
        int manual=consent.begin(false);require(consent.accept(manual,false,false));passed++;
        int stale=consent.begin(true),current=consent.begin(true);require(!consent.accept(stale,true,true));require(consent.pending());require(consent.accept(current,true,true));passed++;
        int oldService=consent.begin(true);CallConsentSession replacement=new CallConsentSession();int newService=replacement.begin(true);require(oldService!=newService);require(!replacement.accept(oldService,true,true));passed++;
        // A projection call goes from pending consent to recording, then stops only
        // after call mode has stayed idle for the existing three-second grace period.
        CallGate gate=new CallGate();
        require("START:com.zing.zalo".equals(gate.step(true,false,true,"com.zing.zalo",3,0,0)));
        int projection=consent.begin(true);require(consent.accept(projection,true,true));
        require("".equals(gate.step(true,true,false,"com.android.launcher",3,700,0)));
        require("".equals(gate.step(true,true,false,"com.android.launcher",0,1000,0)));
        require("".equals(gate.step(true,true,false,"com.android.launcher",0,3999,0)));
        require("STOP".equals(gate.step(true,true,false,"com.android.launcher",0,4000,0)));passed++;
        gate=new CallGate();
        require("".equals(gate.step(true,true,true,"com.zing.zalo",0,0,0)));
        require("".equals(gate.step(true,true,true,"com.zing.zalo",3,2500,0)));
        require("".equals(gate.step(true,true,true,"com.zing.zalo",0,3000,0)));
        require("".equals(gate.step(true,true,true,"com.zing.zalo",0,5999,0)));
        require("STOP".equals(gate.step(true,true,true,"com.zing.zalo",0,6000,0)));passed++;
        gate=new CallGate();
        require("".equals(gate.step(true,true,false,"com.android.incallui",2,0,0)));
        require("".equals(gate.step(true,true,false,"com.android.incallui",0,700,0)));
        require("STOP".equals(gate.step(true,true,false,"com.android.incallui",0,3700,0)));passed++;
        require(CallInputOptions.remoteSource("ADB",2)==4);require(CallInputOptions.remoteSource("ADB",3)==1002);passed++;
        require(CallInputOptions.remoteSource("ADB_SPLIT",3)==1001);require(CallInputOptions.remoteSource("ADB_VOIP",2)==1002);passed++;
        require(CallInputOptions.remote("ADB_SPLIT")&&!CallInputOptions.remote("PROJECTION"));require("PROJECTION".equals(CallInputOptions.IDS[CallInputOptions.index("PROJECTION")]));passed++;
        ShellSessionArgs session=ShellSessionArgs.parse(new String[]{"973720bf-ca34-6c35-ae44-123456789012","io.github.aaron_gh.meridian"});require(session.ownerPackage.equals("io.github.aaron_gh.meridian"));passed++;
        rejected(new String[]{"973720bf-ca34-6c35-ae44-123456789012"});rejected(new String[]{"invalid","io.github.meridian"});rejected(new String[]{"973720bf-ca34-6c35-ae44-123456789012","io.github.meridian;id"});passed++;
        System.out.println("Call input flow: "+passed+" tests passed");
    }
    private static void rejected(String[] args){try{ShellSessionArgs.parse(args);throw new AssertionError("Invalid arguments accepted");}catch(IllegalArgumentException expected){}}
    private static void require(boolean condition){if(!condition)throw new AssertionError("Call input contract failed");}
}
