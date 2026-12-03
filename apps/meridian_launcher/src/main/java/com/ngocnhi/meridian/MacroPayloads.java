package com.ngocnhi.meridian;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class MacroPayloads {
    private static final String PREFIX = "@meridian-macro:";

    private MacroPayloads() {}

    static String storeRecording(Context context, String recording) throws IOException {
        return store(context, UUID.randomUUID().toString(), recording);
    }

    static String forPlayback(Context context, String id, String steps) throws IOException {
        return store(context, playbackId(id), steps);
    }

    static void removePlayback(Context context, String id) {
        removeRecording(context, PREFIX + playbackId(id));
    }

    static String read(Context context, String payload) throws IOException {
        if (!payload.startsWith(PREFIX)) return payload;
        return new String(new AtomicFile(fileFor(context, payload)).readFully(), StandardCharsets.UTF_8);
    }

    static void removeRecording(Context context, String payload) {
        if (!payload.startsWith(PREFIX)) return;
        try {
            new AtomicFile(fileFor(context, payload)).delete();
        } catch (IOException ignored) {
        }
    }

    private static String playbackId(String id) {
        return UUID.nameUUIDFromBytes(("playback:" + id).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static File fileFor(Context context, String payload) throws IOException {
        String id = payload.substring(PREFIX.length());
        try {
            if (!UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid macro payload reference", e);
        }
        return new File(new File(context.getFilesDir(), "launcher-macros"), id);
    }

    private static String store(Context context, String id, String text) throws IOException {
        String reference = PREFIX + id;
        File file = fileFor(context, reference);
        if (file.isFile()) return reference;
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Cannot create launcher macro directory");
        }
        AtomicFile atomicFile = new AtomicFile(file);
        FileOutputStream stream = atomicFile.startWrite();
        try {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
            atomicFile.finishWrite(stream);
        } catch (IOException e) {
            atomicFile.failWrite(stream);
            throw e;
        }
        return reference;
    }
}
