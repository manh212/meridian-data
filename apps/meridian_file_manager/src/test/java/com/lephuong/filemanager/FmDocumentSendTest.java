package com.lephuong.filemanager;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE)
public class FmDocumentSendTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private File epub(String... chapters) throws IOException {
        File file = folder.newFile("private.epub");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (int i = 0; i < chapters.length; i++) {
                zip.putNextEntry(new ZipEntry("chapter" + i + ".html"));
                zip.write(("<p>" + chapters[i] + "</p>").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return file;
    }
    @Test public void transfersSelectedChaptersWithoutFileNameOrPath() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        assertEquals("Đầu\n\nCuối",FileActivity.textForDocBao(c,epub("Đầu","Cuối")));
    }
    @Test public void refusesOversizedPayloadRatherThanSilentlyTruncating() throws Exception {
        File file = epub("mở đầu","a".repeat(24000));
        assertThrows(IllegalArgumentException.class,
                () -> FileActivity.textForDocBao(RuntimeEnvironment.getApplication(),file));
    }
    @Test public void rejectsEmptyExtractAndUnknownFiles() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        assertThrows(IOException.class, () -> FileActivity.textForDocBao(c,epub("")));
        assertThrows(IOException.class, () -> FileActivity.textForDocBao(c,folder.newFile("other.txt")));
    }
}
