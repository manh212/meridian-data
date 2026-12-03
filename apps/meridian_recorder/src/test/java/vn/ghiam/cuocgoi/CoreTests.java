package vn.ghiam.cuocgoi;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.util.Arrays;

public final class CoreTests {
    @Test public void neverStartsWithoutExplicitArming(){CallGate gate=new CallGate();assertEquals("",gate.step(false,false,true,"com.zing.zalo",3,0));assertEquals("",gate.step(false,false,true,"com.zing.zalo",3,5000));}
    @Test public void ringingIsNotAnAnsweredCall(){CallGate gate=new CallGate();gate.step(true,false,true,"com.whatsapp",1,0);assertEquals("",gate.step(true,false,true,"com.whatsapp",1,4000));}
    @Test public void unselectedApplicationDoesNotTriggerRecording(){CallGate gate=new CallGate();gate.step(true,false,false,"other",3,0);assertEquals("",gate.step(true,false,false,"other",3,2000));}
    @Test public void callMustStayStableBeforeStarting(){CallGate gate=new CallGate();assertEquals("",gate.step(true,false,true,"com.zing.zalo",3,0));assertEquals("",gate.step(true,false,true,"com.zing.zalo",3,1499));assertEquals("START:com.zing.zalo",gate.step(true,false,true,"com.zing.zalo",3,1500));}
    @Test public void changingApplicationResetsCandidate(){CallGate gate=new CallGate();gate.step(true,false,true,"one",3,0);assertEquals("",gate.step(true,false,true,"two",3,1600));assertEquals("START:two",gate.step(true,false,true,"two",3,3200));}
    @Test public void shortAudioModeTransitionDoesNotStopCall(){CallGate gate=new CallGate();gate.step(true,true,true,"com.zing.zalo",0,0);assertEquals("",gate.step(true,true,true,"com.zing.zalo",3,1000));assertEquals("",gate.step(true,true,true,"com.zing.zalo",0,4000));}
    @Test public void endedCallStopsAfterGracePeriod(){CallGate gate=new CallGate();gate.step(true,true,true,"com.whatsapp",0,0);assertEquals("",gate.step(true,true,true,"com.whatsapp",0,2999));assertEquals("STOP",gate.step(true,true,true,"com.whatsapp",0,3000));}
    @Test public void disarmingClearsCandidate(){CallGate gate=new CallGate();gate.step(true,false,true,"one",3,0);gate.step(false,false,true,"one",3,500);assertEquals("",gate.step(true,false,true,"one",3,2000));}
    @Test public void catalogIncludesBothZaloAndWhatsappBusiness(){assertTrue(AppCatalog.APPS.containsKey("com.zing.zalo"));assertTrue(AppCatalog.APPS.containsKey("com.whatsapp.w4b"));assertTrue(AppCatalog.APPS.size()>=30);}
    @Test public void catalogIncludesTikTokRegionsAndLite(){assertEquals("TikTok",AppCatalog.label("com.zhiliaoapp.musically"));assertTrue(AppCatalog.APPS.containsKey("com.ss.android.ugc.trill"));assertTrue(AppCatalog.APPS.containsKey("com.zhiliaoapp.musically.go"));}
    @Test public void customPackageRejectsPathsAndCommands(){for(String value:Arrays.asList("../file","foo;echo x","http://app","","com..example","a/b"))assertFalse(value,AppCatalog.validPackage(value));assertTrue(AppCatalog.validPackage("com.example.calls"));}
    @Test public void wavHeaderReflectsExactSavedPcmBytes()throws Exception{File f=File.createTempFile("record-",".wav");try{try(WavFile w=new WavFile(f,16000)){w.write(new byte[3200],3200);}try(RandomAccessFile in=new RandomAccessFile(f,"r")){assertEquals(3244,in.length());assertEquals("RIFF",in.readLine().substring(0,4));in.seek(40);assertEquals(3200,Integer.reverseBytes(in.readInt()));}}finally{f.delete();}}
    @Test public void incompleteFileCanBeRecoveredWithoutChangingPcm()throws Exception{File f=File.createTempFile("record-",".wav");try{try(WavFile w=new WavFile(f,16000)){w.write(new byte[320],320);}try(RandomAccessFile w=new RandomAccessFile(f,"rw")){w.seek(w.length());w.write(new byte[100]);w.seek(40);w.writeInt(0);}assertTrue(WavFile.recover(f,16000));try(RandomAccessFile in=new RandomAccessFile(f,"r")){in.seek(40);assertEquals(420,Integer.reverseBytes(in.readInt()));}}finally{f.delete();}}
    @Test public void emptyOrUnrelatedFilesAreNotRecoveredAsRecordings()throws Exception{File f=File.createTempFile("record-",".wav");try{assertFalse(WavFile.recover(f,16000));try(RandomAccessFile w=new RandomAccessFile(f,"rw")){w.write(new byte[100]);}assertFalse(WavFile.recover(f,16000));}finally{f.delete();}}
    @Test public void halfPcmSampleIsRejected()throws Exception{File f=File.createTempFile("record-",".wav");try(WavFile w=new WavFile(f,16000)){assertThrows(IOException.class,()->w.write(new byte[3],3));}finally{f.delete();}}
}
