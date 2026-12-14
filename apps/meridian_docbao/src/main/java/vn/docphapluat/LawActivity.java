package vn.docphapluat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.widget.EditText;
import android.widget.Spinner;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.audiobook.blind.DocBaoScreen;
import com.audiobook.blind.UtilityChrome;
import com.audiobook.blind.UtilityExport;
import com.audiobook.blind.UtilityPlayback;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tra cứu pháp luật — bản 4.0.
 *
 * Ô tìm kiếm + micro là của mình; phần tìm và đọc dùng đúng lõi của
 * Thư Viện Pháp Luật (apimobile.thuvienphapluat.vn) — cùng cửa mà app
 * chính thức của họ gọi, nên kết quả và toàn văn giống hệt, không cần
 * đăng nhập, không cần gói VIP.
 */
public class LawActivity extends DocBaoScreen {

    private static final int REQ_MIC = 101;

    private int BG = UtilityChrome.BG;
    private int INK = UtilityChrome.INK;
    private int MUTED = 0xff4f6367;
    private int ACCENT = UtilityChrome.ACCENT;
    private int LINE = 0xffdfe9e7;
    private int CARD = Color.parseColor("#FFFFFF");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    private FrameLayout container;
    private View listScreen;
    private View readerScreen;

    private TextView status;
    private ProgressBar spinner;
    private LinearLayout resultsBox;
    private Button moreButton;
    private int category;
    private String lastKeyword = "";
    private int page = 1;
    private boolean loading;
    private int searchGeneration;
    private int total;

    private ListView readerList;
    private TextView readerTitle, readingPosition;
    private boolean openingDoc;
    private final List<LawRepository.Item> results = new ArrayList<>();
    private int documentIndex = -1, openRequest;
    private UtilityPlayback playback;
    private UtilityExport exporter;
    private Button readerOptions;
    private AlertDialog readerDialog;
    private List<String> readerRows;
    private int textSize = 17;
    private LawRepository.Doc currentDoc;
    private String currentUrl = "";

    private com.audiobook.blind.UtilityVoice voice;

    private EditText input;
    private java.util.concurrent.Future<?> pendingSearch;
    private ScrollView listScroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        com.audiobook.blind.DocBaoAppearance app = new com.audiobook.blind.DocBaoAppearance(this);
        BG = app.background; INK = app.ink; MUTED = app.secondary; ACCENT = app.green; LINE = app.line; CARD = app.surface;
        app.applyWindowBars(hostActivity());
        container = new FrameLayout(this);
        container.setBackgroundColor(BG);
        setContentView(container);
        playback = new UtilityPlayback(this, this::updateReadingPosition);
        exporter = new UtilityExport(this, pool, this::trackMenu);
        buildListScreen();
        voice = new com.audiobook.blind.UtilityVoice(this, status, REQ_MIC, "Nói từ khóa cần tìm", text -> {
            input.setText(text);
            startSearch(text);
        });
        showList();
        startSearch("");
        if (getIntent().getBooleanExtra("open_search", false)) input.requestFocus();
    }

    // ------------------------------------------------------------- tiện ích

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private GradientDrawable round(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) {
            d.setStroke(dp(1), stroke);
        }
        return d;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.create("serif", Typeface.BOLD));
        }
        return t;
    }

    private void toast(String msg) {
        if (!com.google.android.accessibility.talkback.appstore.PluginHostBridge.speak(this, msg, true)) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------- màn hình tìm

    private void buildListScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        category = UtilityChrome.requested(this, UtilityChrome.LAW);
        Spinner picker = UtilityChrome.picker(this, category);
        root.addView(picker, new LinearLayout.LayoutParams(-1, -2));
        input = new EditText(this);
        root.addView(UtilityChrome.searchBar(this, input, "Tên, số hiệu hoặc từ khóa",
                this::startSearch, () -> { if (!openingDoc) voice.start(); }));

        // trạng thái
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(dp(18), dp(2), dp(18), dp(2));

        status = label("", 15, INK, true);
        if (Build.VERSION.SDK_INT >= 28) status.setAccessibilityHeading(true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusRow.addView(status, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        spinner = new ProgressBar(this);
        spinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        statusRow.addView(spinner, spLp);
        root.addView(statusRow);

        ScrollView scroll = listScroll = new ScrollView(this);
        scroll.setFillViewport(true);
        resultsBox = new LinearLayout(this);
        resultsBox.setOrientation(LinearLayout.VERTICAL);
        resultsBox.setPadding(dp(14), dp(4), dp(14), dp(24));
        scroll.addView(resultsBox, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(UtilityChrome.navigation(this, picker));
        listScreen = root;
    }

    private void showList() {
        container.removeAllViews();
        container.addView(listScreen, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------ tìm kiếm

    private void startSearch(String keyword) {
        if (openingDoc) return;
        voice.cancelPending();
        lastKeyword = keyword == null ? "" : keyword.trim();
        listScroll.scrollTo(0,0);
        page = 1;
        total = 0;
        results.clear();
        resultsBox.removeAllViews();
        runQuery(1, true);
    }

    private void loadMore() {
        if (loading || openingDoc) {
            return;
        }
        runQuery(page + 1, false);
    }

    private void runQuery(final int wanted, final boolean first) {
        loading = true;
        spinner.setVisibility(View.VISIBLE);
        if (first && lastKeyword.isEmpty()) {
            status.setText("Đang tải văn bản gần đây…");
        } else if (first) {
            status.setText("Đang tìm \"" + kshort(lastKeyword) + "\"…");
        } else {
            status.setText("Đang tải thêm…");
        }
        final int request = ++searchGeneration;
        final String keyword = lastKeyword;
        final int type = category == UtilityChrome.DRAFT ? 1000 : category == UtilityChrome.LETTER ? 3
                : category == UtilityChrome.TCVN ? 36 : 0;
        final int field = category == UtilityChrome.CRIMINAL ? 17 : 0;
        if (pendingSearch != null) pendingSearch.cancel(true);
        pendingSearch = pool.submit(() -> {
            LawRepository.Page result = null;
            String error = null;
            try {
                result = LawRepository.search(keyword, wanted, type, field);
            } catch (Exception e) {
                error = e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException
                        ? "Không kết nối được nguồn văn bản. Kiểm tra mạng."
                        : e instanceof java.net.SocketTimeoutException ? "Nguồn văn bản phản hồi quá chậm."
                        : "Chưa lấy được: " + (e.getMessage() == null ? "lỗi mạng" : e.getMessage());
            }
            final LawRepository.Page got = result;
            final String err = error;
            ui.post(() -> {
                if (isFinishing() || isDestroyed() || searchGeneration != request) return;
                loading = false;
                spinner.setVisibility(View.GONE);
                if (got == null) {
                    status.setText(err);
                    if (first) resultsBox.removeAllViews();
                    if (moreButton != null) resultsBox.removeView(moreButton);
                    moreButton = new Button(this);
                    moreButton.setText("Thử lại");
                    moreButton.setOnClickListener(v -> { if (!loading && !openingDoc) runQuery(wanted, first); });
                    resultsBox.addView(moreButton, new LinearLayout.LayoutParams(-1, -2));
                    return;
                }
                page = got.page;
                total = type == 1000 ? 0 : got.total;
                renderPage(got, first);
            });
        });
    }

    private void renderPage(LawRepository.Page got, boolean first) {
        if (moreButton != null) {
            resultsBox.removeView(moreButton);
        }
        if (first) {
            resultsBox.removeAllViews();
        }
        if (got.items.isEmpty()) {
            status.setText(!first ? "Đã hết" : lastKeyword.isEmpty()
                    ? "Chưa có văn bản gần đây trong mục này." : "Không tìm thấy văn bản nào");
            if (first && !lastKeyword.isEmpty()) {
                resultsBox.addView(errorCard("Không có kết quả cho từ khoá này. "
                        + "Thử từ ngắn hơn, hoặc đổi mục trong danh sách tiện ích."));
            }
            return;
        }
        int shown = results.size() + got.items.size();
        status.setText(lastKeyword.isEmpty() ? "Văn bản gần đây · " + shown + " mục"
                : total > shown ? "Tìm thấy " + total + " văn bản · đang hiện " + shown : "Tìm thấy " + shown + " văn bản");
        for (final LawRepository.Item it : got.items) {
            int index = results.size();
            results.add(it);
            resultsBox.addView(cardFor(it, index));
        }
        if (got.more) {
            moreButton = new Button(this);
            moreButton.setText("Tải thêm");
            moreButton.setAllCaps(false);
            moreButton.setTextSize(14);
            moreButton.setTextColor(ACCENT);
            moreButton.setBackground(round(CARD, LINE, 18));
            moreButton.setPadding(dp(18), dp(12), dp(18), dp(12));
            moreButton.setOnClickListener(v -> loadMore());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(10), 0, 0);
            resultsBox.addView(moreButton, lp);
        }
    }

    private View cardFor(final LawRepository.Item it, int index) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, LINE, 14));
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, 0);
        card.setLayoutParams(lp);

        TextView title = label(it.title, 15, INK, true);
        title.setLineSpacing(dp(3), 1f);
        card.addView(title);

        String meta = "";
        if (!it.number.isEmpty()) {
            meta = "Số hiệu: " + it.number;
        }
        if (!it.issued.isEmpty()) {
            meta += (meta.isEmpty() ? "" : "  ·  ") + "Ban hành: " + it.issued;
        }
        if (!it.effect.isEmpty() && !"Đã biết".equalsIgnoreCase(it.effect)) {
            meta += (meta.isEmpty() ? "" : "  ·  ") + "Hiệu lực: " + it.effect;
        }
        if (!meta.isEmpty()) {
            TextView m = label(meta, 12, MUTED, false);
            m.setPadding(0, dp(6), 0, 0);
            card.addView(m);
        }
        // One labeled, clickable result, not several static labels under a blank node.
        card.setContentDescription(it.title + (meta.isEmpty() ? "" : ". " + meta));
        card.setFocusable(true);
        card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        for (int i = 0; i < card.getChildCount(); i++)
            card.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.setOnClickListener(v -> openDoc(index));
        return card;
    }

    private View errorCard(String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(CARD, LINE, 14));
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView t = label(msg == null ? "Không lấy được dữ liệu." : msg, 13, MUTED, false);
        t.setLineSpacing(dp(4), 1f);
        box.addView(t);
        return box;
    }

    private static String kshort(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }

    // ------------------------------------------------------------- đọc văn bản

    /** Không lấy được toàn văn qua lõi API -> cho mở thẳng trang của họ. */
    private void openFallbackDialog(final LawRepository.Item it, String err) {
        String msg = err == null || err.trim().isEmpty() ? "Máy chủ chưa trả nội dung." : err;
        new AlertDialog.Builder(this)
                .setTitle("Chưa mở được toàn văn")
                .setMessage(msg + "\n\nMở văn bản này trên trang của thư viện?")
                .setPositiveButton("Mở trên web", (d, w) -> {
                    if (it.url != null && !it.url.isEmpty()) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(it.url)));
                        } catch (Exception e) {
                            toast("Máy không có trình duyệt.");
                        }
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private int openingIndex = -1;

    private void openDoc(int index) {
        if ((openingDoc && index == openingIndex) || loading || index < 0 || index >= results.size()) return;
        openingIndex = index;
        LawRepository.Item it = results.get(index);
        playback.clear();
        int request = ++openRequest;
        openingDoc = true;
        if (readingPosition != null && readerScreen.getParent() != null) readingPosition.setText("Đang mở văn bản…");
        spinner.setVisibility(View.VISIBLE);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        status.setText("Đang mở văn bản…");
        pool.execute(() -> {
            LawRepository.Doc doc = null;
            String error = null;
            try {
                doc = LawRepository.detail(it);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final LawRepository.Doc got = doc;
            final String err = error;
            ui.post(() -> {
                if (isFinishing() || isDestroyed() || request != openRequest) return;
                openingDoc = false;
                spinner.setVisibility(View.GONE);
                status.setText("");
                status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                if (got == null) {
                    if (currentDoc != null && readerRows != null) playback.load(currentDoc.title, readerRows);
                    updateReadingPosition();
                    openFallbackDialog(it, err);
                    return;
                }
                documentIndex = index;
                currentDoc = got;
                currentUrl = it.url;
                showReader(got, it);
            });
        });
    }

    private void buildReaderScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = readerButton("Quay lại", this::onBackPressed);
        bar.addView(back, new LinearLayout.LayoutParams(0, -2, 1f));
        readerTitle = label("Văn bản", 14, INK, true);
        readerTitle.setSingleLine(true);
        readerTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 28) readerTitle.setAccessibilityHeading(true);
        bar.addView(readerTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        readerOptions = readerButton("Tùy chọn khác", this::readerMenu);
        bar.addView(readerOptions, new LinearLayout.LayoutParams(0, -2, 1.4f));
        root.addView(bar);

        readerList = new ListView(this);
        readerList.setDivider(null);
        readerList.setBackgroundColor(BG);
        readerList.setPadding(dp(12), 0, dp(12), 0);
        readerList.setClipToPadding(false);
        root.addView(readerList, new LinearLayout.LayoutParams(-1, 0, 1f));

        readingPosition = label("", 13, MUTED, false);
        readingPosition.setPadding(dp(12), dp(5), dp(12), 0);
        readingPosition.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        LinearLayout position = new LinearLayout(this);
        position.setGravity(Gravity.CENTER_VERTICAL);
        position.addView(readingPosition, new LinearLayout.LayoutParams(0, -2, 1f));
        position.addView(readerButton("Mục lục", this::showOutline));
        root.addView(position);
        root.addView(playback.controls(null, null,
                () -> openDoc(documentIndex - 1), () -> openDoc(documentIndex + 1)));
        readerScreen = root;
    }

    private Button readerButton(String text, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setSingleLine(false);
        button.setEllipsize(null);
        button.setTextSize(14);
        button.setMinHeight(dp(48));
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private void showReader(LawRepository.Doc doc, LawRepository.Item it) {
        if (readerScreen == null) buildReaderScreen();
        readerTitle.setText(it.number.isEmpty() ? doc.title : it.number);
        readerRows = new AbstractList<String>() {
            @Override public String get(int index) { return doc.blocks.get(index).text; }
            @Override public int size() { return doc.blocks.size(); }
        };
        playback.documents(documentIndex > 0, documentIndex + 1 < results.size());
        readerList.setAdapter(new ReadingRows(doc, false));
        readerList.setSelection(0);
        updateReadingPosition();
        container.removeAllViews();
        container.addView(readerScreen, new FrameLayout.LayoutParams(-1, -1));
        playback.open(doc.title, readerRows);
    }

    private void showOutline() {
        LawRepository.Doc doc = currentDoc;
        if (doc == null || doc.outline.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Mục lục văn bản")
                .setAdapter(new ReadingRows(doc, true), (dialog, which) -> seekReading(doc.outline.get(which)))
                .setNegativeButton("Đóng", null)
                .show();
    }

    private final class ReadingRows extends BaseAdapter {
        private final LawRepository.Doc doc;
        private final boolean outline;

        ReadingRows(LawRepository.Doc doc, boolean outline) {
            this.doc = doc;
            this.outline = outline;
        }

        @Override public int getCount() { return outline ? doc.outline.size() : doc.blocks.size(); }
        @Override public long getItemId(int index) { return index; }
        @Override public LawRepository.Block getItem(int index) {
            return doc.blocks.get(outline ? doc.outline.get(index) : index);
        }

        @Override public View getView(int index, View recycled, ViewGroup parent) {
            TextView row = recycled instanceof TextView ? (TextView) recycled : new TextView(LawActivity.this);
            LawRepository.Block block = getItem(index);
            String text = block.text;
            if (outline && index == 0) text = "Đầu văn bản";
            else if (outline && !block.heading) text = "Đoạn " + (doc.outline.get(index) + 1);
            row.setText(text);
            row.setTextSize(outline ? 16 : textSize);
            row.setTypeface(Typeface.DEFAULT, block.heading && !outline ? Typeface.BOLD : Typeface.NORMAL);
            row.setTextColor(block.heading && !outline ? ACCENT : INK);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            row.setLineSpacing(dp(3), 1f);
            row.setMinHeight(outline ? dp(48) : 0);
            if (Build.VERSION.SDK_INT >= 28) row.setAccessibilityHeading(block.heading && !outline);
            return row;
        }
    }

    private void readerMenu() {
        String[] items = {"Tăng cỡ chữ", "Giảm cỡ chữ", "Đến đoạn đang đọc", "Về đầu văn bản", "Mở bản trên web",
                "Chia sẻ", "Xuất"};
        LawRepository.Doc owner = currentDoc;
        trackMenu(new AlertDialog.Builder(this)
                .setTitle("Tùy chọn khác")
                .setItems(items, (dialog, which) -> {
                    if (readerDialog != dialog || currentDoc != owner || openingDoc) return;
                    // Navigation deliberately moves away from the toolbar.
                    if (which >= 2 && which <= 4) readerDialog = null;
                    switch (which) {
                        case 0: changeTextSize(2); break;
                        case 1: changeTextSize(-2); break;
                        case 2: readerList.setSelection(Math.min(playback.position(), readerRows.size() - 1)); break;
                        case 3: seekReading(0); break;
                        case 4: openOriginal(); break;
                        case 5: export(true); break;
                        case 6: export(false); break;
                    }
                }).setNegativeButton("Đóng", null).show());
    }

    private void trackMenu(AlertDialog dialog) {
        readerDialog = dialog;
        LawRepository.Doc owner = currentDoc;
        dialog.setOnDismissListener(d -> {
            if (readerDialog != dialog) return;
            readerDialog = null;
            readerOptions.post(() -> {
                if (owner != currentDoc || openingDoc || readerDialog != null || !readerOptions.isShown()
                        || isDestroyed() || isFinishing()) return;
                if (!readerOptions.isInTouchMode()) readerOptions.requestFocus();
                android.view.accessibility.AccessibilityManager manager = getSystemService(android.view.accessibility.AccessibilityManager.class);
                if (manager != null && manager.isTouchExplorationEnabled())
                    readerOptions.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            });
        });
    }

    private void changeTextSize(int delta) {
        textSize = Math.max(13, Math.min(30, textSize + delta));
        ((ReadingRows) readerList.getAdapter()).notifyDataSetChanged();
    }

    private void export(boolean share) {
        if (currentDoc == null || openingDoc) return;
        if (share) exporter.share(currentDoc.title, "Thư Viện Pháp Luật", currentUrl, readerRows);
        else exporter.download(currentDoc.title, "Thư Viện Pháp Luật", currentUrl, readerRows);
    }

    private void openOriginal() {
        String url = currentUrl;
        if (url == null || url.isEmpty()) {
            toast("Văn bản này không có địa chỉ gốc.");
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("Máy không có trình duyệt.");
        }
    }

    private void seekReading(int target) {
        readerList.setSelection(target);
        playback.seek(target);
    }

    private void updateReadingPosition() {
        if (readingPosition == null || currentDoc == null) return;
        int size = currentDoc.blocks.size();
        String position = playback.ended() ? "Đã đọc hết văn bản"
                : "Đoạn " + (Math.min(playback.position(), size - 1) + 1) + " trên " + size;
        if (!position.contentEquals(readingPosition.getText())) readingPosition.setText(position);
    }

    // -------------------------------------------------- tìm bằng giọng nói

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        voice.activityResult(request, result, data);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == UtilityExport.REQUEST_STORAGE)
            exporter.storagePermission(grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED);
        else voice.permission(requestCode, grantResults);
    }

    // --------------------------------------------------------------- vòng đời

    @Override
    public void onBackPressed() {
        if (readerDialog != null && readerDialog.isShowing()) { readerDialog.cancel(); return; }
        if (readerScreen != null && readerScreen.getParent() != null) {
            if (openingDoc) {
                openRequest++;
                openingDoc = false;
                spinner.setVisibility(View.GONE);
                status.setText("Tra cứu văn bản pháp luật");
                status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            }
            playback.clear();
            readerList.setAdapter(null);
            currentDoc = null;
            readerRows = null;
            status.setText(lastKeyword.isEmpty() ? "Văn bản gần đây · " + results.size() + " mục"
                    : "Kết quả tìm kiếm · " + results.size() + " mục");
            showList();
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        playback.attach();
    }

    @Override protected void onPause() {
        if (openingDoc) {
            openRequest++;
            openingDoc = false;
            spinner.setVisibility(View.GONE);
            status.setText("");
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            if (currentDoc != null && readerRows != null) playback.load(currentDoc.title, readerRows);
        }
        voice.pause();
        playback.detach();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (readerDialog != null) { readerDialog.dismiss(); readerDialog = null; }
        searchGeneration++;
        if (pendingSearch != null) pendingSearch.cancel(true);
        openRequest++;
        playback.clear();
        exporter.cancel();
        pool.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
