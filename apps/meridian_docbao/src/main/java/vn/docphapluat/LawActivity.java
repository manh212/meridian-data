package vn.docphapluat;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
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

    private static final int BG = UtilityChrome.BG;
    private static final int INK = UtilityChrome.INK;
    private static final int MUTED = 0xff4f6367;
    private static final int ACCENT = UtilityChrome.ACCENT;
    private static final int LINE = 0xffdfe9e7;
    private static final int CARD = Color.parseColor("#FFFFFF");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    private FrameLayout container;
    private View listScreen;
    private View readerScreen;

    private TextView status;
    private ProgressBar spinner;
    private LinearLayout resultsBox;
    private Button moreButton;
    private Button[] chips;
    private int[] chipType = {0, 1000, 3, 39};
    private String[] chipName = {"Tất cả", "Dự thảo", "Công văn", "TCVN"};
    private int activeChip = 0;

    private String lastKeyword = "";
    private int page = 1;
    private boolean loading;
    private int total;

    private ListView readerList;
    private TextView readerTitle, readingPosition;
    private Button previousDocument, nextDocument;
    private boolean openingDoc;
    private final List<LawRepository.Item> results = new ArrayList<>();
    private int documentIndex = -1, openRequest;
    private UtilityPlayback playback;
    private UtilityExport exporter;
    private List<String> readerRows;
    private int textSize = 17;
    private LawRepository.Doc currentDoc;
    private String currentUrl = "";

    private SpeechRecognizer speech;
    private boolean waitingMic;

    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("phapluat", MODE_PRIVATE);
        container = new FrameLayout(this);
        container.setBackgroundColor(BG);
        setContentView(container);
        playback = new UtilityPlayback(this, this::updateReadingPosition);
        exporter = new UtilityExport(this, pool);
        lastKeyword = prefs.getString("keyword", "");
        buildListScreen();
        showList();
        if (getIntent().getBooleanExtra("open_search", false)) ui.post(this::search);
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

        root.addView(UtilityChrome.toolbar(this, UtilityChrome.LAW, () -> UtilityChrome.settings(this),
                this::search, "", null));

        // hàng lọc
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(14), 0, dp(14), dp(4));
        chips = new Button[chipName.length];
        for (int i = 0; i < chipName.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(chipName[i]);
            b.setAllCaps(false);
            b.setTextSize(12);
            b.setPadding(dp(5), dp(6), dp(5), dp(6));
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setOnClickListener(v -> {
                activeChip = idx;
                paintChips();
                if (!lastKeyword.isEmpty()) {
                    startSearch(lastKeyword);
                }
            });
            chips[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(0, 0, dp(4), 0);
            chipRow.addView(b, lp);
        }
        root.addView(chipRow);
        paintChips();

        // trạng thái
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(dp(18), dp(2), dp(18), dp(2));

        status = label("Tra cứu văn bản pháp luật", 15, INK, true);
        if (Build.VERSION.SDK_INT >= 28) status.setAccessibilityHeading(true);
        statusRow.addView(status, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        spinner = new ProgressBar(this);
        spinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        statusRow.addView(spinner, spLp);
        root.addView(statusRow);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        resultsBox = new LinearLayout(this);
        resultsBox.setOrientation(LinearLayout.VERTICAL);
        resultsBox.setPadding(dp(14), dp(4), dp(14), dp(24));
        scroll.addView(resultsBox, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(UtilityChrome.navigation(this));
        listScreen = root;
    }

    private void paintChips() {
        if (chips == null) {
            return;
        }
        for (int i = 0; i < chips.length; i++) {
            boolean on = i == activeChip;
            chips[i].setTextColor(on ? Color.WHITE : MUTED);
            chips[i].setBackground(round(on ? ACCENT : CARD, on ? 0 : LINE, 16));
        }
    }

    private void showList() {
        container.removeAllViews();
        container.addView(listScreen, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------ tìm kiếm

    private void search() {
        UtilityChrome.search(this, "Tên, số hiệu hoặc từ khóa của văn bản", lastKeyword, this::startSearch, this::startVoice);
    }

    private void startSearch(String keyword) {
        String k = keyword == null ? "" : keyword.trim();
        if (k.isEmpty()) {
            toast("Nhập hoặc nói từ khóa cần tìm.");
            return;
        }
        if (loading || openingDoc) {
            return;
        }
        lastKeyword = k;
        prefs.edit().putString("keyword", k).apply();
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
        if (first) {
            status.setText("Đang tìm \"" + kshort(lastKeyword) + "\"…");
        } else {
            status.setText("Đang tải thêm…");
        }
        final int type = chipType[activeChip];
        final int statusFilter = (activeChip == 1 || activeChip == 3) ? 0 : -1;
        pool.execute(() -> {
            LawRepository.Page result = null;
            String error = null;
            try {
                result = LawRepository.search(lastKeyword, wanted, type, statusFilter);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final LawRepository.Page got = result;
            final String err = error;
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                loading = false;
                spinner.setVisibility(View.GONE);
                if (got == null) {
                    status.setText("Chưa lấy được: " + (err == null ? "lỗi mạng" : err));
                    if (first) {
                        resultsBox.removeAllViews();
                        resultsBox.addView(errorCard(err));
                    }
                    return;
                }
                page = wanted;
                total = got.total;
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
            status.setText(first ? "Không tìm thấy văn bản nào" : "Đã hết");
            if (first) {
                resultsBox.addView(errorCard("Không có kết quả cho từ khoá này. "
                        + "Thử từ ngắn hơn, hoặc đổi bộ lọc ở trên."));
            }
            return;
        }
        status.setText("Tìm thấy " + total + " văn bản · đang hiện " + got.items.size());
        for (final LawRepository.Item it : got.items) {
            int index = results.size();
            results.add(it);
            resultsBox.addView(cardFor(it, index));
        }
        if (got.items.size() >= 20) {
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

    private void openDoc(int index) {
        if (openingDoc || loading || index < 0 || index >= results.size()) return;
        LawRepository.Item it = results.get(index);
        int request = ++openRequest;
        openingDoc = true;
        if (readingPosition != null && readerScreen.getParent() != null) readingPosition.setText("Đang mở văn bản…");
        spinner.setVisibility(View.VISIBLE);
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
                if (got == null) {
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
        bar.addView(back);
        readerTitle = label("Văn bản", 14, INK, true);
        readerTitle.setSingleLine(true);
        readerTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 28) readerTitle.setAccessibilityHeading(true);
        bar.addView(readerTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(readerButton("Tùy chọn", this::readerMenu));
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
        root.addView(readingPosition);
        root.addView(playback.controls(() -> export(true), () -> export(false)));
        LinearLayout navigation = new LinearLayout(this);
        previousDocument = UtilityChrome.button(navigation, "Văn bản trước", () -> openDoc(documentIndex - 1), 1f);
        UtilityChrome.button(navigation, "Mục lục", this::showOutline, 1f);
        nextDocument = UtilityChrome.button(navigation, "Văn bản sau", () -> openDoc(documentIndex + 1), 1f);
        root.addView(navigation);
        readerScreen = root;
    }

    private Button readerButton(String text, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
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
        playback.load(doc.title, readerRows);
        previousDocument.setEnabled(documentIndex > 0);
        nextDocument.setEnabled(documentIndex + 1 < results.size());
        readerList.setAdapter(new ReadingRows(doc, false));
        readerList.setSelection(0);
        updateReadingPosition();
        container.removeAllViews();
        container.addView(readerScreen, new FrameLayout.LayoutParams(-1, -1));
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
        String[] items = {"Tăng cỡ chữ", "Giảm cỡ chữ", "Đến đoạn đang đọc", "Về đầu văn bản", "Mở bản trên web"};
        new AlertDialog.Builder(this)
                .setTitle("Tùy chọn")
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0: changeTextSize(2); break;
                        case 1: changeTextSize(-2); break;
                        case 2: readerList.setSelection(Math.min(playback.position(), readerRows.size() - 1)); break;
                        case 3: seekReading(0); break;
                        case 4: openOriginal(); break;
                    }
                }).show();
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

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            waitingMic = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Máy chưa có bộ nhận giọng nói (cài Google rồi thử lại).");
            return;
        }
        try {
            stopSpeech();
            speech = SpeechRecognizer.createSpeechRecognizer(this);
            speech.setRecognitionListener(new android.speech.RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) {
                    status.setText("Đang nghe… nói từ khoá cần tìm");
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                }

                @Override
                public void onError(int error) {
                    status.setText("Chưa nghe rõ — mở Tìm kiếm để nói lại");
                }

                @Override
                public void onResults(Bundle results) {
                    ArrayList<String> list = results == null ? null
                            : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list == null || list.isEmpty()) {
                        status.setText("Chưa nghe rõ — mở Tìm kiếm để nói lại");
                        return;
                    }
                    String said = list.get(0);
                    if (said == null || said.trim().isEmpty()) {
                        return;
                    }
                    startSearch(said.trim());
                }

                @Override
                public void onPartialResults(Bundle partialResults) {
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "vi-VN");
            i.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, "vi-VN");
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            speech.startListening(i);
        } catch (Exception e) {
            toast("Không mở được micro.");
        }
    }

    private void stopSpeech() {
        try {
            if (speech != null) {
                speech.cancel();
                speech.destroy();
                speech = null;
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == UtilityExport.REQUEST_STORAGE) {
            exporter.storagePermission(grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED);
        } else if (requestCode == REQ_MIC) {
            boolean ok = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (ok && waitingMic) {
                waitingMic = false;
                startVoice();
            } else if (!ok) {
                waitingMic = false;
                toast("Cần quyền micro để tìm bằng giọng nói.");
            }
        }
    }

    // --------------------------------------------------------------- vòng đời

    @Override
    public void onBackPressed() {
        if (readerScreen != null && readerScreen.getParent() != null) {
            if (openingDoc) {
                openRequest++;
                openingDoc = false;
                spinner.setVisibility(View.GONE);
                status.setText("Tra cứu văn bản pháp luật");
            }
            playback.clear();
            readerList.setAdapter(null);
            currentDoc = null;
            readerRows = null;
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
        stopSpeech();
        playback.detach();
        super.onPause();
    }

    @Override protected void onDestroy() {
        playback.clear();
        exporter.cancel();
        pool.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
