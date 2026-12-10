package com.lephuong.filemanager;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class FmReview {
    static final class Rename {
        final File from, to;
        String issue;

        Rename(File from, File to, String issue) {
            this.from = from;
            this.to = to;
            this.issue = issue;
        }

        boolean apply() {
            return issue == null && renameWithoutOverwrite(from, to);
        }
    }

    static List<Rename> planRenames(List<File> files, String find, String replacement,
                                    String prefix, String suffix, boolean number) {
        List<Rename> plan = new ArrayList<>();
        Map<String, Rename> targets = new HashMap<>();
        Set<String> sources = new HashSet<>(), renamedDirectories = new HashSet<>();
        int digits = Math.max(2, Integer.toString(files.size()).length());
        int index = 0;
        for (File file : files) {
            if (file.getParentFile() == null || !sources.add(Fm.canon(file))) continue;
            boolean directory = file.isDirectory();
            String oldName = file.getName();
            int dot = directory ? -1 : oldName.lastIndexOf('.');
            String stem = dot > 0 ? oldName.substring(0, dot) : oldName;
            String ext = dot > 0 ? oldName.substring(dot) : "";
            if (!find.isEmpty()) stem = stem.replace(find, replacement);
            String sequence = number ? String.format(Locale.ROOT, "%0" + digits + "d ", ++index) : "";
            String targetName = (sequence + prefix + stem + suffix).trim() + ext;
            if (targetName.equals(oldName)) continue;
            File target = new File(file.getParentFile(), targetName);
            String issue = null;
            if (!file.exists() || isLink(file)) issue = "Mục nguồn không còn khả dụng";
            else if (!Fm.validName(targetName)) issue = "Tên mới không hợp lệ";
            else if (target.exists() || isLink(target)) issue = "Tên đích đã tồn tại";
            Rename row = new Rename(file, target, issue);
            plan.add(row);
            if (issue != null) continue;
            if (directory) renamedDirectories.add(Fm.canon(file));
            String key = Fm.canon(file.getParentFile()) + "/" + targetName.toLowerCase(Locale.ROOT);
            Rename other = targets.put(key, row);
            if (other != null) {
                row.issue = "Trùng tên mới trong danh sách";
                other.issue = row.issue;
            }
        }
        for (Rename row : plan) {
            if (row.issue != null) continue;
            for (File parent = row.from.getParentFile(); parent != null; parent = parent.getParentFile()) {
                if (renamedDirectories.contains(Fm.canon(parent))) {
                    row.issue = "Có thư mục cha trong kế hoạch đổi tên";
                    break;
                }
            }
        }
        return plan;
    }

    static boolean renameWithoutOverwrite(File from, File to) {
        if (!from.exists() || to.exists() || isLink(from) || isLink(to)) return false;
        try {
            Files.move(from.toPath(), to.toPath());
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    private static boolean isLink(File file) {
        File parent = file.getParentFile();
        return Files.isSymbolicLink(file.toPath()) ||
                (parent != null && !Fm.canon(file).equals(new File(Fm.canon(parent), file.getName()).getPath()));
    }
}
