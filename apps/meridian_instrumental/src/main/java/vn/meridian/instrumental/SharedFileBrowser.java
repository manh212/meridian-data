package vn.meridian.instrumental;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.InputType;
import android.widget.EditText;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class SharedFileBrowser {
    enum Mode { OPEN, SAVE, FOLDER }

    interface Result {
        void selected(Uri document);
    }

    private final MainActivity main;
    private final Activity host;
    private final Mode mode;
    private final String filename;
    private final Result result;
    private final List<File> roots;

    SharedFileBrowser(MainActivity main, Mode mode, String filename, Result result) {
        this.main = main;
        this.host = main.hostActivity();
        this.mode = mode;
        this.filename = filename;
        this.result = result;
        this.roots = sharedRoots(main);
    }

    static List<File> sharedRoots(MainActivity main) {
        List<File> volumes = new ArrayList<>();
        volumes.add(Environment.getExternalStorageDirectory());
        if (Build.VERSION.SDK_INT >= 30 && main.hostActivity() != null) {
            StorageManager storage = main.hostActivity().getSystemService(StorageManager.class);
            if (storage != null) {
                for (StorageVolume volume : storage.getStorageVolumes()) {
                    File path = volume.getDirectory();
                    if (path != null && path.isDirectory() && !volumes.contains(path)) volumes.add(path);
                }
            }
        }
        return volumes;
    }

    void open() {
        show(roots.get(0), roots.get(0));
    }

    private void show(File root, File folder) {
        if (!main.hasSharedStorageAccess()) {
            main.showMessage("Cần bật lại quyền truy cập bộ nhớ.");
            result.selected(null);
            return;
        }
        File[] children;
        try {
            if (!SharedFiles.within(root, folder) || !folder.isDirectory()) throw new IOException();
            children = folder.listFiles();
        } catch (IOException | SecurityException failure) {
            children = null;
        }
        if (children == null) {
            main.showMessage("Không đọc được thư mục này.");
            if (!folder.equals(root)) show(root, folder.getParentFile());
            else result.selected(null);
            return;
        }
        Arrays.sort(children, (first, second) -> {
            int type = Boolean.compare(second.isDirectory(), first.isDirectory());
            return type != 0 ? type : first.getName().compareToIgnoreCase(second.getName());
        });
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (!folder.equals(root)) {
            labels.add("Thư mục cha");
            actions.add(() -> show(root, folder.getParentFile()));
        } else if (roots.size() > 1) {
            for (File other : roots) {
                if (!other.equals(root)) {
                    labels.add("Đổi bộ nhớ · " + other.getName());
                    actions.add(() -> show(other, other));
                }
            }
        }
        for (File child : children) {
            boolean directory = child.isDirectory();
            if (!directory && (mode != Mode.OPEN || !child.isFile())) continue;
            try {
                if (!SharedFiles.within(root, child)) continue;
            } catch (IOException ignored) {
                continue;
            }
            labels.add((directory ? "Thư mục · " : "Tệp · ") + child.getName());
            actions.add(directory ? () -> show(root, child) : () -> result.selected(Uri.fromFile(child)));
        }
        if (labels.isEmpty()) {
            labels.add("Thư mục trống");
            actions.add(() -> show(root, folder));
        }
        AlertDialog.Builder chooser = new AlertDialog.Builder(host)
                .setTitle(folder.equals(root) ? "Bộ nhớ · " + root.getName() : "Thư mục · " + folder.getName())
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton("Hủy", (dialog, which) -> result.selected(null))
                .setOnCancelListener(dialog -> result.selected(null));
        if (mode != Mode.OPEN) chooser.setPositiveButton("Dùng thư mục này", (dialog, which) -> {
            if (mode == Mode.FOLDER) result.selected(Uri.fromFile(folder));
            else editFilename(root, folder);
        });
        chooser.show();
    }

    private void editFilename(File root, File folder) {
        EditText name = new EditText(host);
        name.setHint("Tên tệp xuất");
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        name.setSingleLine();
        name.setText(filename);
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle("Lưu tệp")
                .setView(name)
                .setNegativeButton("Chọn thư mục khác", (ignored, which) -> show(root, folder))
                .setOnCancelListener(ignored -> result.selected(null))
                .setPositiveButton("Lưu", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                if (!main.hasSharedStorageAccess() || !SharedFiles.within(root, folder)) {
                    throw new IOException("Cần bật lại quyền truy cập bộ nhớ.");
                }
                File created = SharedFiles.reserve(folder, name.getText().toString().trim());
                dialog.dismiss();
                result.selected(Uri.fromFile(created));
            } catch (IOException | SecurityException failure) {
                name.setError("Chưa tạo được tệp. Kiểm tra tên, dung lượng và quyền của thư mục.");
            }
        }));
        dialog.show();
    }
}
