package vn.ghiam.cuocgoi;

import vn.ghiam.recorder.shell.ShellSessionArgs;

public final class CallInputFlowTest {
    private static int passed;
    public static void main(String[] args) throws java.io.IOException {
        automaticMicrophones();
        require(java.util.Arrays.equals(CallInputOptions.directSources(true, true), new int[]{4, 3}));
        require(java.util.Arrays.equals(CallInputOptions.directSources(true, false), new int[0]));
        require(java.util.Arrays.equals(CallInputOptions.directSources(false, true), new int[0]));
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
    private static final class FakeStream implements CallInputOptions.Stream {
        boolean closed, stopped;
        final int source;
        FakeStream(int source) { this.source = source; }
        public void stop() { stopped = true; }
        public void close() { require(!closed); closed = true; }
    }

    private static void automaticMicrophones() throws java.io.IOException {
        java.util.List<Integer> attempts = new java.util.ArrayList<>();
        CallInputOptions.AutoMic<FakeStream> mic = new CallInputOptions.AutoMic<>((id, hz, loud) -> {
            require(loud && id == 1);
            attempts.add(hz);
            if (hz == 48000) throw new java.io.IOException();
            return new FakeStream(id);
        }, true);
        require(attempts.equals(java.util.Arrays.asList(48000, 44100)));
        require(mic.speaker() && mic.rate() == 44100 && !mic.route(true));
        mic.close();
        passed++;

        java.util.List<FakeStream> opened = new java.util.ArrayList<>();
        mic = new CallInputOptions.AutoMic<>((id, hz, loud) -> {
            require(hz == 48000 && id == (loud ? 1 : 6));
            if (!opened.isEmpty()) require(opened.get(opened.size() - 1).closed);
            FakeStream next = new FakeStream(id);
            opened.add(next);
            return next;
        }, false);
        require(!mic.route(false) && mic.route(true) && mic.speaker());
        require(!mic.route(true) && mic.input().source == 1 && mic.rate() == 48000);
        require(mic.route(false) && !mic.speaker() && mic.input().source == 6);
        mic.stop();
        require(mic.input().stopped && !mic.route(true) && opened.size() == 3);
        mic.close();
        passed++;

        attempts.clear();
        mic = new CallInputOptions.AutoMic<>((id, hz, loud) -> {
            attempts.add(id);
            if (loud) throw new java.io.IOException();
            return new FakeStream(id);
        }, false);
        require(mic.route(true) && !mic.speaker() && !mic.route(true));
        require(attempts.equals(java.util.Arrays.asList(6, 1, 6)));
        require(!mic.route(false) && mic.input().source == 6);
        mic.close();
        passed++;

        java.util.concurrent.atomic.AtomicReference<CallInputOptions.AutoMic<FakeStream>> ref =
                new java.util.concurrent.atomic.AtomicReference<>();
        FakeStream pending = new FakeStream(1);
        mic = new CallInputOptions.AutoMic<>((id, hz, loud) -> {
            if (!loud) return new FakeStream(id);
            ref.get().stop();
            return pending;
        }, false);
        ref.set(mic);
        require(!mic.route(true) && pending.closed && mic.input() == null);
        mic.close();
        passed++;

        mic = new CallInputOptions.AutoMic<>((id, hz, loud) -> {
            if (hz != 16000 || id != 7) throw new java.io.IOException();
            return new FakeStream(id);
        }, false);
        require(mic.rate() == 16000 && mic.input().source == 7);
        mic.close();
        passed++;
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
