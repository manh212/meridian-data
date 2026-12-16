package vn.meridian.instrumental;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class SharedFiles {
    private SharedFiles() {}

    static boolean within(File root, File candidate) throws IOException {
        File base = root.getCanonicalFile();
        for (File part = candidate.getCanonicalFile(); part != null; part = part.getParentFile()) {
            if (base.equals(part)) return true;
        }
        return false;
    }

    private static boolean hasControlCharacter(String name) {
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i))) return true;
        }
        return false;
    }

    static File reserve(File folder, String name) throws IOException {
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/")
                || name.contains("\\") || hasControlCharacter(name)
                || name.getBytes(StandardCharsets.UTF_8).length > 240) {
            throw new IOException("Tên tệp không hợp lệ.");
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int index = 1; index <= 1000; index++) {
            String safeName = index == 1 ? name : base + " (" + index + ")" + extension;
            File candidate = new File(folder, safeName);
            if (candidate.createNewFile()) return candidate;
        }
        throw new IOException("Có quá nhiều tệp trùng tên trong thư mục.");
    }
}
