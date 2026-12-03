package vn.ghiam.cuocgoi;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;

public final class EditingTests {
    private File audio(int rate,int samples,int amplitude)throws Exception{File file=File.createTempFile("edit-",".wav");byte[] bytes=new byte[samples*2];for(int i=0;i<samples;i++){int v=(i%2==0?1:-1)*amplitude;bytes[i*2]=(byte)v;bytes[i*2+1]=(byte)(v>>8);}try(WavFile writer=new WavFile(file,rate)){writer.write(bytes,bytes.length);}return file;}
    @Test public void trimUsesSampleRateAndPreservesOriginal()throws Exception{File source=audio(48000,96000,1000),out=File.createTempFile("result-",".wav");try{byte[] original=Files.readAllBytes(source.toPath());assertEquals(500,WavEdits.render(source,out,250,750,0,false));assertEquals(48000,WavEdits.inspect(out).rate);assertEquals(48000+44,out.length());assertArrayEquals(original,Files.readAllBytes(source.toPath()));}finally{source.delete();out.delete();}}
    @Test public void gainClampsPositiveAndNegativeSamples(){byte[] bytes={(byte)0x30,(byte)0x75,(byte)0xd0,(byte)0x8a};WavEdits.gain(bytes,4,2);assertArrayEquals(new byte[]{(byte)255,127,0,(byte)128},bytes);}
    @Test public void normalizationTargetsHeadroom()throws Exception{File source=audio(16000,16000,1000),out=File.createTempFile("result-",".wav");try{WavEdits.render(source,out,0,1000,0,true);try(RandomAccessFile r=new RandomAccessFile(out,"r")){r.seek(44);assertEquals(31128,Short.reverseBytes(r.readShort()));}}finally{source.delete();out.delete();}}
    @Test public void normalizingSilenceKeepsZeroSamples()throws Exception{File source=audio(16000,16000,0),out=File.createTempFile("result-",".wav");try{WavEdits.render(source,out,0,1000,0,true);byte[] actual=Files.readAllBytes(out.toPath());for(int i=44;i<actual.length;i++)assertEquals(0,actual[i]);}finally{source.delete();out.delete();}}
    @Test public void invalidSelectionAndOverwriteAreRejected()throws Exception{File source=audio(16000,16000,1000),out=File.createTempFile("result-",".wav");try{assertThrows(IOException.class,()->WavEdits.render(source,out,1000,1000,0,false));assertThrows(IOException.class,()->WavEdits.render(source,out,0,1001,0,false));assertThrows(IOException.class,()->WavEdits.render(source,source,0,1000,0,false));assertThrows(IOException.class,()->WavEdits.render(source,out,0,1000,Double.NaN,false));}finally{source.delete();out.delete();}}
    @Test public void interruptedHighQualityWavKeepsRateWhenRecovered()throws Exception{File source=audio(48000,48000,20);try{try(RandomAccessFile file=new RandomAccessFile(source,"rw")){file.seek(40);file.writeInt(0);}assertTrue(WavFile.recover(source,16000));assertEquals(48000,WavEdits.inspect(source).rate);assertEquals(1000,WavEdits.inspect(source).duration());}finally{source.delete();}}
    @Test public void automaticDelayCanBeConfigured(){CallGate gate=new CallGate();assertEquals("",gate.step(true,false,true,"com.zing.zalo",3,0,500));assertEquals("START:com.zing.zalo",gate.step(true,false,true,"com.zing.zalo",3,500,500));}
    @Test public void zeroDelayStillRequiresAnAnsweredCall(){CallGate gate=new CallGate();assertEquals("",gate.step(true,false,true,"com.zing.zalo",1,0,0));assertEquals("START:com.zing.zalo",gate.step(true,false,true,"com.zing.zalo",3,1,0));}
}
