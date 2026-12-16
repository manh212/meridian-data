package vn.meridian.instrumental;

import android.app.Activity;
import android.app.AlertDialog;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.EditText;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Accessible Vietnamese UI for browsing all 14 SoundFont repositories,
 * downloading unlimited .sf2/.sf3 files (auto-hiding already downloaded items),
 * managing the local SoundFont library, and picking any preset for any track.
 */
final class SoundFontStoreUi {

    interface PresetPickedCallback {
        void onPicked(String filePath, int bank, int preset, String displayName);
        void onCleared();
    }

    private final MainActivity main;
    private final SoundFontLibrary library;
    private final SoundFontSynth synth;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newCachedThreadPool();

    SoundFontStoreUi(MainActivity main, SoundFontLibrary library, SoundFontSynth synth) {
        this.main = main;
        this.library = library;
        this.synth = synth;
    }

    private AlertDialog.Builder builder(Activity host) {
        return new AlertDialog.Builder(host) {
            @Override public AlertDialog show() { return main.appearance().showStyled(this); }
        };
    }

    void shutdown() {
        io.shutdownNow();
    }

    void openStoreHome() {
        Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;

        List<File> local = library.listLocalSoundFonts();
        long totalBytes = library.totalLibraryBytes();
        final List<SoundFontCatalog.RepoInfo> categories = SoundFontCatalog.listInstrumentCategories(host);
        final int totalCatalog = SoundFontCatalog.totalStaticCount(host);

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        labels.add("Âm thanh đã tải (" + local.size() + " tệp · " + SoundFontLibrary.formatBytes(totalBytes) + ")");
        actions.add(new Runnable() {
            @Override public void run() { openLocalManager(); }
        });

        labels.add("Nhập tệp .sf2 / .sf3 có sẵn từ bộ nhớ máy");
        actions.add(new Runnable() {
            @Override public void run() { importLocalSoundFont(); }
        });

        labels.add("Thư mục lưu SoundFont · " + library.getStorageDir().getAbsolutePath());
        actions.add(new Runnable() {
            @Override public void run() { openStorageSettings(); }
        });

        if (totalCatalog > 0) {
            labels.add("Tìm kiếm nhanh trong toàn bộ " + totalCatalog + " nhạc cụ...");
            actions.add(() -> promptSearch(false, "", q -> {
                if (q.isEmpty()) return;
                SoundFontCatalog.RepoInfo searchRepo = new SoundFontCatalog.RepoInfo(
                        "all_search", "Kết quả tìm: " + q, "", false, false, false);
                showRepositoryItems(searchRepo, null, "Tìm: " + q, "", false, 1,
                        SoundFontCatalog.getAllStaticItems(host), q);
            }));
        }

        for (final SoundFontCatalog.RepoInfo cat : categories) {
            labels.add(cat.title + "\n" + cat.subtitle);
            actions.add(() -> {
                try {
                    List<SoundFontCatalog.Item> items = SoundFontCatalog.fetch(cat.id, null, "", 1).items;
                    showRepositoryItems(cat, null, cat.title, "", false, 1, items, "");
                } catch (IOException ignored) {
                    openRepository(cat, null, cat.title, "", 1, new ArrayList<SoundFontCatalog.Item>());
                }
            });
        }

        builder(host)
                .setTitle("Kho âm thanh SoundFont (.sf2 / .sf3)")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void openStorageSettings() {
        Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;
        String[] choices = library.hasCustomStorageDir()
                ? new String[]{"Chọn thư mục khác (bộ nhớ trong / thẻ nhớ)", "Quay lại thư mục mặc định của ứng dụng"}
                : new String[]{"Chọn thư mục lưu riêng (bộ nhớ trong / thẻ nhớ)"};
        builder(host)
                .setTitle("Thư mục lưu SoundFont")
                .setItems(choices, (d, which) -> {
                    if (which == 0) {
                        main.pickFolderJava(uri -> {
                            if (uri != null && "file".equals(uri.getScheme()) && uri.getPath() != null) {
                                library.setCustomStorageDir(new File(uri.getPath()));
                                main.showMessage("Đã đổi thư mục lưu SoundFont.");
                                openStoreHome();
                            }
                        });
                    } else {
                        library.setCustomStorageDir(null);
                        main.showMessage("Đã quay lại thư mục lưu mặc định.");
                        openStoreHome();
                    }
                })
                .setNegativeButton("Quay lại", (d, w) -> openStoreHome())
                .show();
    }

    private void importLocalSoundFont() {
        main.pickInputJava("Chọn tệp SoundFont (.sf2 hoặc .sf3) trong bộ nhớ máy.", uri -> {
            if (uri == null) return;
            io.execute(() -> {
                try {
                    String name = main.documentName(uri.toString());
                    if (!SoundFontLibrary.isSoundFontFileName(name)) {
                        ui.post(() -> main.showMessage("Vui lòng chọn tệp có đuôi .sf2 hoặc .sf3."));
                        return;
                    }
                    File targetDir = library.getStorageDir();
                    if (!targetDir.exists()) targetDir.mkdirs();
                    File temp=File.createTempFile("import-", ".part", targetDir);
                    try {
                    try (InputStream in = new BufferedInputStream(main.openDocumentInput(uri), 65536);
                         OutputStream out = new BufferedOutputStream(new FileOutputStream(temp), 65536)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) >= 0) {
                            if (n > 0) out.write(buf, 0, n);
                        }
                    }
                    final int presetCount;
                    try (SoundFontBank bank=new SoundFontBank(temp)) {
                        presetCount=bank.getPresets().size();
                        if(presetCount==0)throw new IOException("Không tìm thấy tiếng đàn");
                    }
                    File same=SoundFontLibrary.existingCopy(temp,library.listLocalSoundFonts());
                    if(same!=null){
                        ui.post(()->main.showMessage("Đã có bộ này trong "+same.getName()));
                        return;
                    }
                    File dest=SharedFiles.reserve(targetDir,SoundFontLibrary.sanitizeFilename(name,".sf2"));
                    if(!temp.renameTo(dest)){
                        dest.delete();
                        throw new IOException("Không thể lưu SoundFont");
                    }
                    ui.post(() -> {
                        main.showMessage("Đã nhập " + dest.getName() + " (" + presetCount + " tiếng đàn).");
                        openLocalManager();
                    });
                    } finally {temp.delete();}
                } catch (Exception e) {
                    ui.post(() -> main.showMessage("Không nhập được tệp SoundFont: " + e.getMessage()));
                }
            });
        });
    }

    private void openLocalManager() {
        Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;
        final List<File> files = library.listLocalSoundFonts();
        if (files.isEmpty()) {
            builder(host)
                    .setTitle("Âm thanh đã tải")
                    .setMessage("Chưa có tệp SoundFont nào. Hãy chọn một kho bên dưới để tải về.")
                    .setPositiveButton("Về danh sách kho", (d, w) -> openStoreHome())
                    .setNegativeButton("Đóng", null)
                    .show();
            return;
        }
        String[] labels = new String[files.size()];
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            labels[i] = f.getName() + " · " + SoundFontLibrary.formatBytes(f.length());
        }
        builder(host)
                .setTitle("Âm thanh đã tải (" + files.size() + " tệp)")
                .setItems(labels, (d, which) -> showLocalFileActions(files.get(which)))
                .setNegativeButton("Quay lại", (d, w) -> openStoreHome())
                .show();
    }

    private void showLocalFileActions(final File file) {
        Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;
        String[] actions = {"Xem và nghe thử các tiếng đàn trong tệp này", "Xóa tệp này khỏi máy"};
        builder(host)
                .setTitle(file.getName())
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        openPresetsInBank(file, null);
                    } else {
                        builder(host)
                                .setTitle("Xóa tệp SoundFont?")
                                .setMessage("Xóa " + file.getName() + " (" + SoundFontLibrary.formatBytes(file.length())
                                        + ")? Sau khi xóa, gói này sẽ hiện lại trong kho để tải lại nếu cần.")
                                .setPositiveButton("Xóa", (d2, w2) -> {
                                    library.deleteSoundFont(file, synth);
                                    main.showMessage("Đã xóa " + file.getName());
                                    openLocalManager();
                                })
                                .setNegativeButton("Hủy", null)
                                .show();
                    }
                })
                .setNegativeButton("Quay lại", (d, w) -> openLocalManager())
                .show();
    }

    private void openRepository(final SoundFontCatalog.RepoInfo repo,
                                final String folderKey,
                                final String title,
                                final String query,
                                final int page,
                                final List<SoundFontCatalog.Item> accumulated) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;

        final AlertDialog loading = builder(host)
                .setTitle(title)
                .setMessage(page > 1 ? ("Đang tải trang " + page + "...") : "Đang tải danh sách từ kho...")
                .setCancelable(true)
                .create();
        loading.show();

        io.execute(() -> {
            try {
                final SoundFontCatalog.PageResult res = SoundFontCatalog.fetch(repo.id, folderKey, query, page);
                final List<SoundFontCatalog.Item> combined = new ArrayList<>(accumulated);
                combined.addAll(res.items);
                ui.post(() -> {
                    if (loading.isShowing()) loading.dismiss();
                    showRepositoryItems(repo, folderKey, title, query, res.hasMore, res.nextPage, combined, "");
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    if (loading.isShowing()) loading.dismiss();
                    builder(host)
                            .setTitle("Không tải được kho")
                            .setMessage(title + "\nLỗi: " + e.getMessage())
                            .setPositiveButton("Thử lại", (d, w) -> openRepository(repo, folderKey, title, query, page, accumulated))
                            .setNegativeButton("Quay lại", (d, w) -> openStoreHome())
                            .show();
                });
            }
        });
    }

    private void showRepositoryItems(final SoundFontCatalog.RepoInfo repo,
                                     final String folderKey,
                                     final String title,
                                     final String remoteQuery,
                                     final boolean hasMore,
                                     final int nextPage,
                                     final List<SoundFontCatalog.Item> allFetched,
                                     final String localFilter) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;

        // Filter out already-downloaded items (never show already-downloaded items in repo view!)
        String normFilter = normalize(localFilter);
        final List<SoundFontCatalog.Item> visible = new ArrayList<>();
        int hiddenDownloaded = 0;
        for (SoundFontCatalog.Item item : allFetched) {
            if (!item.isFolder && library.isItemDownloaded(item.repoId, item.id)) {
                hiddenDownloaded++;
                continue;
            }
            if (!normFilter.isEmpty()) {
                String hay = normalize(item.name + " " + item.author + " " + item.license);
                if (!hay.contains(normFilter)) continue;
            }
            visible.add(item);
        }

        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        final List<SoundFontCatalog.Item> downloadable = new ArrayList<>();
        long totalKnownBytes = 0L;
        int unknownSizeCount = 0;
        for (SoundFontCatalog.Item item : visible) {
            if (!item.isFolder) {
                downloadable.add(item);
                if (item.sizeBytes > 0) totalKnownBytes += item.sizeBytes;
                else unknownSizeCount++;
            }
        }
        if (!downloadable.isEmpty()) {
            final long estBytes = totalKnownBytes;
            final int unkCount = unknownSizeCount;
            String sizeNote = estBytes > 0
                    ? (" · ~" + SoundFontLibrary.formatBytes(estBytes) + (unkCount > 0 ? "+" : ""))
                    : "";
            labels.add("Tải tất cả danh mục này (" + downloadable.size() + " mục" + sizeNote + ")");
            actions.add(() -> {
                String msg = "Sẽ tải tuần tự " + downloadable.size() + " mục chưa có trên máy";
                if (estBytes > 0) {
                    msg += " (ước tính " + SoundFontLibrary.formatBytes(estBytes)
                            + (unkCount > 0 ? (", cộng " + unkCount + " mục chưa rõ dung lượng") : "") + ")";
                }
                msg += ". Các mục đã tải hoặc trùng lặp sẽ tự động bỏ qua.";
                builder(host)
                        .setTitle("Tải tất cả: " + title)
                        .setMessage(msg)
                        .setPositiveButton("Bắt đầu tải tất cả", (d, w) ->
                                startBatchDownload(title, downloadable, () -> showRepositoryItems(
                                        repo, folderKey, title, remoteQuery, hasMore, nextPage, allFetched, localFilter)))
                        .setNegativeButton("Hủy", null)
                        .show();
            });
        }

        // Search / filter action at top
        if (repo.supportsRemoteSearch) {
            labels.add(remoteQuery.isEmpty()
                    ? "Tìm kiếm trên toàn kho..."
                    : ("Đang tìm: \"" + remoteQuery + "\" · Bấm để đổi hoặc xóa từ khóa"));
            actions.add(() -> promptSearch(repo.supportsRemoteSearch, remoteQuery, q ->
                    openRepository(repo, folderKey, title, q, 1, new ArrayList<SoundFontCatalog.Item>())));
        } else {
            labels.add(localFilter.isEmpty()
                    ? ("Lọc nhanh trong " + visible.size() + " mục...")
                    : ("Đang lọc: \"" + localFilter + "\" · Bấm để đổi hoặc xóa"));
            actions.add(() -> promptSearch(false, localFilter, q ->
                    showRepositoryItems(repo, folderKey, title, remoteQuery, hasMore, nextPage, allFetched, q)));
        }

        for (final SoundFontCatalog.Item item : visible) {
            labels.add((item.isFolder ? "Thư mục · " : "") + item.displayLabel());
            actions.add(() -> {
                if (item.isFolder) {
                    openRepository(repo, item.folderKey, item.name, "", 1, new ArrayList<SoundFontCatalog.Item>());
                } else {
                    startDownload(item, () -> showRepositoryItems(
                            repo, folderKey, title, remoteQuery, hasMore, nextPage, allFetched, localFilter));
                }
            });
        }

        if (hasMore) {
            labels.add("Tải thêm trang " + nextPage + "...");
            actions.add(() -> openRepository(repo, folderKey, title, remoteQuery, nextPage, allFetched));
        }

        String header = title + " (" + visible.size() + " chưa tải"
                + (hiddenDownloaded > 0 ? (", đã ẩn " + hiddenDownloaded + " mục đã tải") : "") + ")";

        if (visible.isEmpty() && !hasMore) {
            builder(host)
                    .setTitle(header)
                    .setMessage(hiddenDownloaded > 0
                            ? "Tất cả mục trong danh sách này đã được tải xuống máy."
                            : "Không tìm thấy mục nào phù hợp.")
                    .setPositiveButton("Quay lại", (d, w) -> {
                        if (folderKey != null && !folderKey.isEmpty()) {
                            openRepository(repo, null, repo.title, "", 1, new ArrayList<SoundFontCatalog.Item>());
                        } else {
                            openStoreHome();
                        }
                    })
                    .setNeutralButton(localFilter.isEmpty() && remoteQuery.isEmpty() ? null : "Xóa bộ lọc",
                            (d, w) -> {
                                if (repo.supportsRemoteSearch) {
                                    openRepository(repo, folderKey, title, "", 1, new ArrayList<SoundFontCatalog.Item>());
                                } else {
                                    showRepositoryItems(repo, folderKey, title, remoteQuery, hasMore, nextPage, allFetched, "");
                                }
                            })
                    .show();
            return;
        }

        builder(host)
                .setTitle(header)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Quay lại", (d, w) -> {
                    if (folderKey != null && !folderKey.isEmpty()) {
                        openRepository(repo, null, repo.title, "", 1, new ArrayList<SoundFontCatalog.Item>());
                    } else {
                        openStoreHome();
                    }
                })
                .show();
    }

    private void promptSearch(boolean remote, String current, final java.util.function.Consumer<String> onQuery) {
        Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;
        final EditText input = new EditText(host);
        input.setHint(remote ? "Ví dụ: piano, guitar, drum, violin..." : "Nhập tên đàn để lọc...");
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine();
        input.setText(current);
        builder(host)
                .setTitle(remote ? "Tìm kiếm trên kho" : "Lọc danh sách")
                .setView(input)
                .setPositiveButton("Tìm", (d, w) -> onQuery.accept(input.getText().toString().trim()))
                .setNeutralButton("Xóa từ khóa", (d, w) -> onQuery.accept(""))
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void startBatchDownload(final String categoryTitle,
                                    final List<SoundFontCatalog.Item> items,
                                    final Runnable onFinished) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing() || items.isEmpty()) return;

        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final TextView statusView = new TextView(host);
        int pad = Math.round(20 * host.getResources().getDisplayMetrics().density);
        statusView.setPadding(pad, pad, pad, pad);
        statusView.setText("Chuẩn bị tải " + items.size() + " mục trong: " + categoryTitle);

        final AlertDialog progressDialog = builder(host)
                .setTitle("Tải cả danh mục (" + items.size() + " mục)")
                .setView(statusView)
                .setCancelable(false)
                .setNegativeButton("Hủy tải", (d, w) -> cancelled.set(true))
                .create();
        progressDialog.show();

        io.execute(() -> {
            int ok = 0;
            int skipped = 0;
            int failed = 0;
            List<File> previous = library.listLocalSoundFonts();
            for (int i = 0; i < items.size(); i++) {
                if (cancelled.get()) break;
                final SoundFontCatalog.Item item = items.get(i);
                if (library.isItemDownloaded(item.repoId, item.id)) {
                    skipped++;
                    continue;
                }
                final int idx = i + 1;
                final int totalItems = items.size();
                ui.post(() -> {
                    if (progressDialog.isShowing()) {
                        statusView.setText("Danh mục: " + categoryTitle + "\nĐang tải (" + idx + "/" + totalItems + "): " + item.name);
                    }
                });
                try {
                    List<File> downloaded = SoundFontDownloader.downloadItem(
                            item,
                            library.getStorageDir(),
                            cancelled,
                            (done, total, state) -> ui.post(() -> {
                                if (!progressDialog.isShowing()) return;
                                StringBuilder sb = new StringBuilder();
                                sb.append("Danh mục: ").append(categoryTitle)
                                        .append(" (").append(idx).append("/").append(totalItems).append(")\n")
                                        .append(item.name).append("\n").append(state).append("\n")
                                        .append("Đã tải: ").append(SoundFontLibrary.formatBytes(done));
                                if (total > 0) {
                                    int pct = (int) Math.min(100L, (done * 100L) / total);
                                    sb.append(" / ").append(SoundFontLibrary.formatBytes(total))
                                            .append(" (").append(pct).append("%)");
                                }
                                statusView.setText(sb.toString());
                            }));
                    List<File> saved = new ArrayList<>();
                    for (File f : downloaded) {
                        File same = SoundFontLibrary.existingCopy(f, previous);
                        if (same != null && same.isFile() && f.delete()) saved.add(same);
                        else { saved.add(f); previous.add(f); }
                    }
                    library.markItemDownloaded(item.repoId, item.id, saved);
                    ok++;
                } catch (Exception e) {
                    if (cancelled.get()) break;
                    failed++;
                }
            }
            final int finalOk = ok;
            final int finalSkipped = skipped;
            final int finalFailed = failed;
            final boolean wasCancelled = cancelled.get();
            ui.post(() -> {
                if (progressDialog.isShowing()) progressDialog.dismiss();
                if (wasCancelled) {
                    main.showMessage("Đã hủy tải danh mục (" + finalOk + "/" + items.size() + " mục đã xong).");
                } else {
                    StringBuilder msg = new StringBuilder();
                    msg.append("Hoàn tất \"").append(categoryTitle).append("\": ").append(finalOk).append(" thành công");
                    if (finalSkipped > 0) msg.append(", ").append(finalSkipped).append(" bỏ qua");
                    if (finalFailed > 0) msg.append(", ").append(finalFailed).append(" lỗi");
                    msg.append(".");
                    main.showMessage(msg.toString());
                }
                if (onFinished != null) onFinished.run();
            });
        });
    }

    private void startDownload(final SoundFontCatalog.Item item, final Runnable onFinished) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;

        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final TextView statusView = new TextView(host);
        int pad = Math.round(20 * host.getResources().getDisplayMetrics().density);
        statusView.setPadding(pad, pad, pad, pad);
        statusView.setText("Đang kết nối tới máy chủ...\n" + item.name);

        final AlertDialog progressDialog = builder(host)
                .setTitle("Đang tải SoundFont")
                .setView(statusView)
                .setCancelable(false)
                .setNegativeButton("Hủy tải", (d, w) -> cancelled.set(true))
                .create();
        progressDialog.show();

        io.execute(() -> {
            try {
                List<File> previous=library.listLocalSoundFonts();
                List<File> downloaded = SoundFontDownloader.downloadItem(
                        item,
                        library.getStorageDir(),
                        cancelled,
                        (done, total, state) -> ui.post(() -> {
                            if (!progressDialog.isShowing()) return;
                            StringBuilder sb = new StringBuilder();
                            sb.append(item.name).append("\n").append(state).append("\n");
                            sb.append("Đã tải: ").append(SoundFontLibrary.formatBytes(done));
                            if (total > 0) {
                                int pct = (int) Math.min(100L, (done * 100L) / total);
                                sb.append(" / ").append(SoundFontLibrary.formatBytes(total))
                                        .append(" (").append(pct).append("%)");
                            }
                            statusView.setText(sb.toString());
                        }));
                final List<File> saved=new ArrayList<>();
                for(File f:downloaded){
                    File same=SoundFontLibrary.existingCopy(f,previous);
                    if(same!=null && same.isFile() && f.delete())saved.add(same);
                    else {saved.add(f);previous.add(f);}
                }
                library.markItemDownloaded(item.repoId, item.id, saved);
                ui.post(() -> {
                    if (progressDialog.isShowing()) progressDialog.dismiss();
                    main.showMessage("Đã tải xong " + item.name + " (" + saved.size() + " tệp).");
                    if (onFinished != null) onFinished.run();
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    if (progressDialog.isShowing()) progressDialog.dismiss();
                    String msg = cancelled.get() ? "Đã hủy tải xuống." : ("Tải chưa thành công: " + e.getMessage());
                    main.showMessage(msg);
                    if (onFinished != null) onFinished.run();
                });
            }
        });
    }

    private static final String[] PRESET_CATEGORIES = {
            "Tất cả",
            "Piano & Keys",
            "Organ",
            "Guitar",
            "Bass",
            "Strings & Choir",
            "Brass",
            "Woodwind",
            "Synth",
            "Drums / Percussion",
            "Dân tộc / Á Đông"
    };

    void openPresetPicker(final PresetPickedCallback callback) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;

        final List<File> files = library.listLocalSoundFonts();
        final List<SoundFontLibrary.FavoritePreset> favorites = library.listFavoritePresets();
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (!favorites.isEmpty()) {
            for (final SoundFontLibrary.FavoritePreset fav : favorites) {
                final File sfFile = new File(fav.filePath);
                if (!sfFile.exists()) continue;
                labels.add("★ " + fav.displayName + " (" + sfFile.getName() + ")");
                actions.add(() -> {
                    if (callback != null) {
                        callback.onPicked(fav.filePath, fav.bank, fav.preset, fav.displayName);
                    } else {
                        previewPresetNotes(sfFile, fav.bank, fav.preset,
                                fav.bank == 128 ? new int[]{36, 38, 42} : new int[]{60, 64, 67},
                                fav.displayName);
                    }
                });
            }
            labels.add("Quản lý / Nghe thử tiếng yêu thích (" + favorites.size() + ")...");
            actions.add(() -> openFavoritesManager(callback));
        }

        for (final File f : files) {
            labels.add(f.getName() + " · " + SoundFontLibrary.formatBytes(f.length()));
            actions.add(() -> openPresetsInBank(f, callback));
        }

        labels.add("Mở Kho âm thanh SoundFont để tải thêm...");
        actions.add(this::openStoreHome);

        if (files.isEmpty()) {
            labels.add(0, "Dùng tiếng tổng hợp C++ dự phòng (chưa tải SoundFont)");
            actions.add(0, () -> {
                if (callback != null) callback.onCleared();
            });
        } else {
            labels.add("Chuyển về tiếng tổng hợp C++ dự phòng (tắt SoundFont)");
            actions.add(() -> {
                if (callback != null) callback.onCleared();
            });
        }

        builder(host)
                .setTitle("Chọn tiếng đàn SoundFont (" + files.size() + " bộ)")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Đóng", null)
                .show();
    }

    void openFavoritesManager(final PresetPickedCallback callback) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;
        final List<SoundFontLibrary.FavoritePreset> favorites = library.listFavoritePresets();
        if (favorites.isEmpty()) {
            main.showMessage("Chưa có tiếng đàn yêu thích nào.");
            openPresetPicker(callback);
            return;
        }
        List<String> labels = new ArrayList<>();
        for (SoundFontLibrary.FavoritePreset fav : favorites) {
            labels.add("★ " + fav.displayName + " (" + new File(fav.filePath).getName()
                    + " · Bank " + fav.bank + ":" + fav.preset + ")");
        }
        builder(host)
                .setTitle("Tiếng đàn yêu thích (" + favorites.size() + ")")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    final SoundFontLibrary.FavoritePreset fav = favorites.get(which);
                    final File sfFile = new File(fav.filePath);
                    String[] opts = callback != null
                            ? new String[]{"Chọn tiếng đàn này", "Nghe thử hợp âm Đô trưởng", "Bỏ khỏi yêu thích"}
                            : new String[]{"Nghe thử hợp âm Đô trưởng", "Bỏ khỏi yêu thích"};
                    builder(host)
                            .setTitle(fav.displayName)
                            .setItems(opts, (d2, w2) -> {
                                if (callback != null && w2 == 0) {
                                    callback.onPicked(fav.filePath, fav.bank, fav.preset, fav.displayName);
                                } else if ((callback != null && w2 == 1) || (callback == null && w2 == 0)) {
                                    previewPresetNotes(sfFile, fav.bank, fav.preset,
                                            fav.bank == 128 ? new int[]{36, 38, 42} : new int[]{60, 64, 67},
                                            fav.displayName);
                                    openFavoritesManager(callback);
                                } else {
                                    library.toggleFavoritePreset(fav.filePath, fav.bank, fav.preset, fav.displayName);
                                    main.showMessage("Đã bỏ khỏi danh sách yêu thích.");
                                    openFavoritesManager(callback);
                                }
                            })
                            .setNegativeButton("Quay lại", (d2, w2) -> openFavoritesManager(callback))
                            .show();
                })
                .setNegativeButton("Quay lại", (d, w) -> openPresetPicker(callback))
                .show();
    }

    private void openPresetsInBank(final File file, final PresetPickedCallback callback) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;

        final AlertDialog loading = builder(host)
                .setTitle(file.getName())
                .setMessage("Đang đọc danh sách tiếng đàn...")
                .create();
        loading.show();

        io.execute(() -> {
            try {
                SoundFontBank bank = synth.getBank(file);
                final List<SoundFontBank.Preset> presets = new ArrayList<>(bank.getPresets());
                final String bankTitle = bank.getBankName();
                ui.post(() -> {
                    if (loading.isShowing()) loading.dismiss();
                    showPresetList(file, bankTitle, presets, "", 0, callback);
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    if (loading.isShowing()) loading.dismiss();
                    main.showMessage("Không đọc được tệp SoundFont: " + e.getMessage());
                });
            }
        });
    }

    private void showPresetList(final File file,
                                final String bankTitle,
                                final List<SoundFontBank.Preset> allPresets,
                                final String filter,
                                final int categoryIndex,
                                final PresetPickedCallback callback) {
        final Activity host = main.hostActivity();
        if (host == null || host.isFinishing()) return;

        String norm = normalize(filter);
        final List<SoundFontBank.Preset> matched = new ArrayList<>();
        for (SoundFontBank.Preset p : allPresets) {
            if (!matchesPresetCategory(p, categoryIndex)) continue;
            if (norm.isEmpty() || normalize(p.displayLabel()).contains(norm)) {
                matched.add(p);
            }
        }

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add("Lọc loại đàn: " + PRESET_CATEGORIES[categoryIndex]);
        actions.add(() -> builder(host)
                .setTitle("Chọn loại nhạc cụ")
                .setItems(PRESET_CATEGORIES, (d, idx) ->
                        showPresetList(file, bankTitle, allPresets, filter, idx, callback))
                .show());

        labels.add(filter.isEmpty()
                ? ("Tìm theo tên trong " + allPresets.size() + " tiếng...")
                : ("Tìm: \"" + filter + "\" · Bấm để đổi hoặc xóa"));
        actions.add(() -> promptSearch(false, filter, q ->
                showPresetList(file, bankTitle, allPresets, q, categoryIndex, callback)));

        for (final SoundFontBank.Preset p : matched) {
            boolean isFav = library.isFavoritePreset(file.getAbsolutePath(), p.bank, p.preset);
            labels.add((isFav ? "Yêu thích, " : "") + p.displayLabel());
            actions.add(() -> {
                boolean favNow = library.isFavoritePreset(file.getAbsolutePath(), p.bank, p.preset);
                String favAction = favNow ? "Bỏ khỏi Yêu thích" : "Ghim vào Yêu thích";
                List<String> opts = new ArrayList<>();
                if (callback != null) opts.add("Chọn tiếng đàn này");
                opts.add(p.bank == 128 ? "Nghe thử bộ trống (Kick + Snare + Hi-Hat)" : "Nghe thử hợp âm (Đô trưởng)");
                opts.add(p.bank == 128 ? "Nghe thử trống cái (Kick)" : "Nghe thử nốt Đô 4");
                opts.add(favAction);

                builder(host)
                        .setTitle(p.displayLabel())
                        .setItems(opts.toArray(new String[0]), (d2, w2) -> {
                            int idx = w2;
                            if (callback != null) {
                                if (idx == 0) {
                                    callback.onPicked(file.getAbsolutePath(), p.bank, p.preset, p.name);
                                    return;
                                }
                                idx--;
                            }
                            if (idx == 0) {
                                previewPresetNotes(file, p.bank, p.preset,
                                        p.bank == 128 ? new int[]{36, 38, 42} : new int[]{60, 64, 67},
                                        p.name);
                                showPresetList(file, bankTitle, allPresets, filter, categoryIndex, callback);
                            } else if (idx == 1) {
                                previewPresetNotes(file, p.bank, p.preset,
                                        p.bank == 128 ? new int[]{36} : new int[]{60},
                                        p.name);
                                showPresetList(file, bankTitle, allPresets, filter, categoryIndex, callback);
                            } else {
                                boolean added = library.toggleFavoritePreset(
                                        file.getAbsolutePath(), p.bank, p.preset, p.name);
                                main.showMessage(added
                                        ? ("Đã ghim " + p.name + " vào Yêu thích.")
                                        : ("Đã bỏ " + p.name + " khỏi Yêu thích."));
                                showPresetList(file, bankTitle, allPresets, filter, categoryIndex, callback);
                            }
                        })
                        .setNegativeButton("Quay lại", (d2, w2) ->
                                showPresetList(file, bankTitle, allPresets, filter, categoryIndex, callback))
                        .show();
            });
        }

        final AlertDialog[] picker=new AlertDialog[1];
        android.widget.ArrayAdapter<String> rows=new android.widget.ArrayAdapter<String>(
                host,android.R.layout.simple_list_item_1,labels) {
            @Override public android.view.View getView(int pos,android.view.View old,android.view.ViewGroup parent) {
                android.view.View row=super.getView(pos,old,parent);
                row.setAccessibilityDelegate(null);
                if(pos<2)return row;
                SoundFontBank.Preset p=matched.get(pos-2);
                boolean drum=p.bank==128;
                Actions a=new Actions(row,11);
                a.add(drum?"Nghe trống cái":"Nghe nốt Đô",()->previewPresetNotes(file,p.bank,p.preset,new int[]{drum?36:60},p.name))
                 .add(drum?"Nghe bộ trống":"Nghe hợp âm Đô trưởng",()->previewPresetNotes(file,p.bank,p.preset,drum?new int[]{36,38,42}:new int[]{60,64,67},p.name));
                if(callback!=null)a.add("Dùng tiếng này",()->{
                    picker[0].dismiss();
                    callback.onPicked(file.getAbsolutePath(),p.bank,p.preset,p.name);
                });
                a.add(library.isFavoritePreset(file.getAbsolutePath(),p.bank,p.preset)?"Bỏ yêu thích":"Yêu thích",()->{
                    boolean fav=library.toggleFavoritePreset(file.getAbsolutePath(),p.bank,p.preset,p.name);
                    labels.set(pos,(fav?"Yêu thích, ":"")+p.displayLabel());
                    notifyDataSetChanged();
                    main.showMessage(fav?"Đã thêm vào yêu thích":"Đã bỏ yêu thích");
                });
                return row;
            }
        };
        picker[0]=builder(host)
                .setTitle(bankTitle + " (" + matched.size() + " tiếng)")
                .setAdapter(rows, (d, which) -> actions.get(which).run())
                .setNegativeButton("Quay lại", (d, w) -> {
                    if (callback != null) openPresetPicker(callback);
                    else openLocalManager();
                })
                .show();
    }

    private static boolean matchesPresetCategory(SoundFontBank.Preset p, int categoryIndex) {
        if (categoryIndex <= 0) return true;
        String name = normalize(p.name);
        boolean isDrum = p.bank == 128 || name.contains("drum") || name.contains("kit")
                || name.contains("perc") || name.contains("808") || name.contains("909");
        if (categoryIndex == 9) return isDrum;
        if (p.bank == 128) return false;
        int prog = p.preset;
        switch (categoryIndex) {
            case 1: return (prog >= 0 && prog <= 15) || name.contains("piano") || name.contains("ep")
                    || name.contains("rhodes") || name.contains("clav") || name.contains("marimba")
                    || name.contains("vibraphone") || name.contains("celesta");
            case 2: return (prog >= 16 && prog <= 23) || name.contains("organ")
                    || name.contains("accordion") || name.contains("harmonica");
            case 3: return (prog >= 24 && prog <= 31) || name.contains("guitar")
                    || name.contains("gtr") || name.contains("nylon") || name.contains("steel")
                    || name.contains("ukulele");
            case 4: return (prog >= 32 && prog <= 39) || name.contains("bass")
                    || name.contains("slap") || name.contains("fretless");
            case 5: return (prog >= 40 && prog <= 55) || name.contains("string")
                    || name.contains("violin") || name.contains("cello") || name.contains("viola")
                    || name.contains("harp") || name.contains("choir") || name.contains("voice");
            case 6: return (prog >= 56 && prog <= 63) || name.contains("brass")
                    || name.contains("trumpet") || name.contains("trombone") || name.contains("horn")
                    || name.contains("tuba");
            case 7: return (prog >= 64 && prog <= 79) || name.contains("sax")
                    || name.contains("flute") || name.contains("clarinet") || name.contains("oboe")
                    || name.contains("bassoon") || name.contains("whistle");
            case 8: return (prog >= 80 && prog <= 103) || name.contains("synth")
                    || name.contains("lead") || name.contains("pad") || name.contains("poly");
            case 10: return (prog >= 104 && prog <= 111) || name.contains("dan tranh")
                    || name.contains("guzheng") || name.contains("zheng") || name.contains("erhu")
                    || name.contains("koto") || name.contains("shamisen") || name.contains("pipa")
                    || name.contains("yangqin") || name.contains("dizi") || name.contains("sitar")
                    || name.contains("oud") || name.contains("bouzouki") || name.contains("kalimba")
                    || name.contains("bamboo") || name.contains("ethnic") || name.contains("folk");
            default: return true;
        }
    }

    void previewPresetNotes(final File file, final int bank, final int preset,
                                    final int[] midiNotes, final String label) {
        io.execute(() -> {
            try {
                int sr = 44100;
                short[] pcm = synth.renderChord(file, bank, preset, midiNotes, 100, 1100, sr);
                if (pcm == null || pcm.length == 0) {
                    ui.post(() -> main.showMessage("Tiếng đàn " + label + " không có mẫu ở cao độ nghe thử."));
                    return;
                }
                AudioTrack track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sr)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                .build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();
                track.write(pcm, 0, pcm.length);
                track.play();
                ui.postDelayed(() -> {
                    try { track.stop(); } catch (Throwable ignored) {}
                    try { track.release(); } catch (Throwable ignored) {}
                }, (pcm.length * 500L / sr) + 150L);
            } catch (Exception e) {
                ui.post(() -> main.showMessage("Không nghe thử được: " + e.getMessage()));
            }
        });
    }

    private AlertDialog showStyled(AlertDialog.Builder b) {
        AlertDialog d = b.create();
        d.show();
        InstrumentalAppearance ap = main.appearance();
        if (ap != null) ap.styleDialog(d);
        return d;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT).trim();
    }
}
