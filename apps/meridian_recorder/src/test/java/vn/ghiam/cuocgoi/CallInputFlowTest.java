package vn.ghiam.cuocgoi;

import vn.ghiam.recorder.shell.ShellSessionArgs;

public final class CallInputFlowTest {
    private static int passed;
    public static void main(String[] args){
        require(java.util.Arrays.equals(CallInputOptions.candidates(true, true), new int[]{4, 3, 6, 1, 7}));
        require(java.util.Arrays.equals(CallInputOptions.candidates(true, false), new int[]{6, 1, 7}));
        require(java.util.Arrays.equals(CallInputOptions.candidates(false, true), new int[]{6, 1, 7}));
        passed++;
        require(CallInputOptions.speakerPolicy(0, true, true, false) == CallInputOptions.ASK);
        require(CallInputOptions.speakerPolicy(1, true, true, false) == CallInputOptions.ALLOW);
        require(CallInputOptions.speakerPolicy(2, true, true, false) == CallInputOptions.NEVER);
        require(CallInputOptions.speakerPolicy(1, false, true, false) == CallInputOptions.NEVER);
        require(CallInputOptions.speakerPolicy(1, true, false, false) == CallInputOptions.NEVER);
        require(CallInputOptions.speakerPolicy(0, true, true, true) == CallInputOptions.NEVER);
        require(CallInputOptions.speakerPolicy(1, true, true, true) == CallInputOptions.NEVER);
        passed++;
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
        automaticCallRetries();
        System.out.println("Call input flow: "+passed+" tests passed");
    }
    private static void automaticCallRetries(){
        AutomaticCallGate attempts=new AutomaticCallGate(false);
        require(!attempts.start(false,false,true,0));require(!attempts.attempted());
        require(attempts.start(true,false,true,1));passed++;
        require(!attempts.start(true,false,true,700));
        require(!attempts.start(true,false,true,1400));passed++;
        // A service recreated after an opening failure retains the same-call latch.
        attempts=new AutomaticCallGate(attempts.attempted());
        require(!attempts.start(true,false,true,2100));passed++;
        // A short routing transition must not enable a second permission request.
        attempts.observe(false,3000);attempts.observe(false,5999);attempts.observe(true,6000);
        require(!attempts.start(true,false,true,6700));passed++;
        // A completed call clears the latch, but idle itself never starts recording.
        attempts.observe(false,7000);attempts.observe(false,10000);
        require(!attempts.attempted());require(!attempts.start(true,false,false,10001));
        require(attempts.start(true,false,true,11000));passed++;
        // Explicitly re-arming is a user-requested retry, even during the same call.
        attempts.reset();require(attempts.start(true,false,true,12000));passed++;
        attempts=new AutomaticCallGate(false);
        require(!attempts.start(true,true,true,0));require(!attempts.attempted());
        require(attempts.start(true,false,true,700));passed++;
    }
    private static void rejected(String[] args){try{ShellSessionArgs.parse(args);throw new AssertionError("Invalid arguments accepted");}catch(IllegalArgumentException expected){}}
    private static void require(boolean condition){if(!condition)throw new AssertionError("Call input contract failed");}
}
