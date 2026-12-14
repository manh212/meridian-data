package vn.ghiam.cuocgoi;

import static org.junit.Assert.*;
import java.io.File;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class RecorderEffectsTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();

    private File signal() throws Exception {
        File input=files.newFile("input.wav");
        byte[] data=new byte[16000*2];
        for(int i=0;i<16000;i++) {
            int value=(int)(8000*Math.sin(.125*i+.000002*i*i)+2200*Math.sin(i));
            data[2*i]=(byte)value;
            data[2*i+1]=(byte)(value>>8);
        }
        try(PcmWave writer=new PcmWave(input,16000,1)) { writer.write(data,data.length); }
        return input;
    }

    private String render(File input, EditOptions draft) throws Exception {
        draft.endMs=1000;
        draft.validate(1000);
        File rendered=files.newFile();
        MediaEditor.process(input,rendered,0,1000,draft.copy());
        assertArrayEquals(new int[]{16000,1},PcmWave.info(rendered));
        assertTrue(rendered.length()>10000);
        return Arrays.toString(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(rendered.toPath())));
    }

    @Test public void allVoiceAndEqualizerPresetsUseTheRealPipelineWithoutChangingSource() throws Exception {
        File input=signal();
        byte[] before=Files.readAllBytes(input.toPath());
        assertEquals(51,FunnySounds.VOICES.length);
        assertEquals(6,FunnySounds.MUSIC.length);
        Set<String> voices=new HashSet<>(), eq=new HashSet<>();
        EditOptions draft=new EditOptions();
        for(int i=0;i<51;i++){
            draft.funnyVoice=i;
            assertTrue(FunnySounds.VOICES[i],voices.add(render(input,draft)));
        }
        draft.funnyVoice=0;
        for(int i=0;i<6;i++){
            draft.funnyMusic=i;
            assertTrue(FunnySounds.MUSIC[i],eq.add(render(input,draft)));
        }
        assertArrayEquals(before,Files.readAllBytes(input.toPath()));
    }

    @Test public void zeroStrengthIsNeutralAndPreviewIsReproducible() throws Exception {
        File input=signal();
        EditOptions draft=new EditOptions();
        String plain=render(input,draft);
        draft.funnyVoice=22;
        draft.funnyStrength=0;
        assertEquals(plain,render(input,draft));
        draft.funnyStrength=75;
        draft.funnyMusic=1;
        draft.funnyVoiceVolume=125;
        String preview=render(input,draft);
        assertNotEquals(plain,preview);
        assertEquals(preview,render(input,draft));
        assertEquals(0,draft.pitch,0);
        assertEquals(1,draft.speed,0);
    }

    @Test public void trimPreviewRangeIsSampleAligned() throws Exception {
        File dest=files.newFile();
        try(PcmWave wave=new PcmWave(dest,8000,2)){
            EditAudioCodec.writeRange(wave,new byte[8000*4],500000,750,1250);
        }
        assertEquals(44+4000*4,dest.length());
    }

    @Test public void invalidSelectionRejectedAndCombinedSpeedAndPitchStayInRange() {
        EditOptions draft=new EditOptions();
        draft.endMs=1000;
        draft.funnyVoice=51;
        assertThrows(IllegalArgumentException.class,()->draft.validate(1000));
        draft.funnyVoice=12;
        draft.funnyMusic=6;
        assertThrows(IllegalArgumentException.class,()->draft.validate(1000));
        draft.funnyMusic=2;
        draft.speed=2;
        draft.pitch=12;
        FunnySounds.effective(draft).validate(1000);
    }

    @Test public void interruptedRenderDoesNotPopulateOutput() throws Exception {
        File input=signal(),output=files.newFile();
        try{
            Thread.currentThread().interrupt();
            assertThrows(InterruptedIOException.class,()->MediaEditor.process(input,output,0,1000,new EditOptions()));
        }finally{ Thread.interrupted(); }
        assertEquals(0,output.length());
    }
}
