package vn.meridian.instrumental;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.ClipboardManager;
import android.content.ContextWrapper;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.accessibility.talkback.appstore.PluginActivityDelegate;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Meridian Studio v3.0.0 — Giao diện 4 Tab + Transport Dock chuẩn Meridian.
 * Đồng bộ bảng màu Sáng/Tối, thẻ bo góc, gộp tiêu điểm TalkBack và AccessibilityAction.
 */
public final class MainActivity extends ContextWrapper implements PluginActivityDelegate {

    private static final int TAB_BAR = 0;
    private static final int TAB_LAYERS = 1;
    private static final int TAB_ARRANGE = 2;
    private static final int TAB_STORE = 3;
    private static final String[] TAB_NAMES = {"Ô nhịp", "Lớp nhạc", "Phối nhạc", "Kho & Xuất"};

    private Activity host;
    private InstrumentalAppearance ap;
    private AppAccess access;
    private SoundFontLibrary soundFontLibrary;
    private SoundFontSynth soundFontSynth;
    private SoundFontStoreUi soundFontStoreUi;
    private static final class SoundOption {
        final boolean isBuiltIn;
        final int builtInId;
        final String sfPath;
        final int bank;
        final int preset;
        final String displayName;
        final String sourceLabel;

        SoundOption(int builtInId, String displayName) {
            this.isBuiltIn = true;
            this.builtInId = builtInId;
            this.sfPath = "";
            this.bank = 0;
            this.preset = 0;
            this.displayName = displayName;
            this.sourceLabel = "Có sẵn";
        }

        SoundOption(String sfPath, int bank, int preset, String displayName, String sourceLabel) {
            this.isBuiltIn = false;
            this.builtInId = 0;
            this.sfPath = sfPath;
            this.bank = bank;
            this.preset = preset;
            this.displayName = displayName;
            this.sourceLabel = sourceLabel;
        }

        boolean matches(ArrangementProject.Layer l) {
            if (isBuiltIn) return !l.hasSoundFont() && l.builtInInstrument == builtInId;
            return l.hasSoundFont() && sfPath.equals(l.sfPath) && bank == l.sfBank && preset == l.sfPreset;
        }
    }
    private ArrangementRenderer renderer;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newCachedThreadPool();
    private final ArrangementProject.UndoHistory undoHistory = new ArrangementProject.UndoHistory();

    private ArrangementProject project;
    private ArrangementProject.Layer techOwner;
    private int currentTab = TAB_BAR;
    private int barFilterMode = 0; // 0=All, 1=Notes, 2=Audio Clips
    private int activeLayerIndex = 0;
    private int currentBar = 0;
    private int currentOctave = 4;
    private double cursorBeat = 0.0;
    private double stepDuration = 1.0;
    private boolean metronomeEnabled = false;
    private boolean recordKeyboardToLayer = true;
    private boolean destroyed = false;

    private int loopStartBar = -1;
    private int loopEndBar = -1;

    private List<ArrangementProject.NoteEvent> barClipboard = new ArrayList<>();
    private int barClipboardCount = 0;

    // Persistent Meridian 3-layer shell widgets
    private TextView topTitleView;
    private TextView topMetaView;
    private Button undoBtn;
    private Button redoBtn;
    private ScrollView bodyScroll;
    private LinearLayout bodyContainer;
    private Button miniStatusBtn;
    private Button playBtn;
    private final Button[] tabBtns = new Button[4];

    public MainActivity() {
        super(null);
    }

    Activity hostActivity() {
        return host;
    }

    InstrumentalAppearance appearance() {
        return ap;
    }

    @Override
    public File getFilesDir() {
        File isolated = new File(super.getFilesDir(), InstrumentalPlugin.PLUGIN_ID);
        if (!isolated.exists()) isolated.mkdirs();
        return isolated;
    }

    @Override
    public void onCreate(Activity activity, Bundle state) {
        this.host = activity;
        attachBaseContext(activity);
        this.ap = new InstrumentalAppearance(activity);
        this.ap.applyWindow(activity);

        try {
            NativeAudioEngine.requireLoaded(activity);
        } catch (NativeAudioEngine.NativeEngineMissingException missing) {
            showNativeMissingError(missing);
            return;
        }

        this.access = new AppAccess(this, this::togglePlayback);
        this.soundFontLibrary = new SoundFontLibrary(activity);
        this.soundFontSynth = new SoundFontSynth();
        this.soundFontStoreUi = new SoundFontStoreUi(this, soundFontLibrary, soundFontSynth);
        this.renderer = new ArrangementRenderer(soundFontSynth);
        reloadShelf();

        autoPreview=getSharedPreferences("studio",0).getBoolean("preview",true);
        namesABC=getSharedPreferences("studio",0).getBoolean("abc",false);
        this.project = loadAutosaveOrDefault();
        restoreSettings();
        Commands.bind(this);
        buildShellUi();
        refreshUi();
    }

    private File autosaveFile() {
        return new File(getFilesDir(), "autosave.mproj.json");
    }

    private File projectsDir() {
        File d = new File(getFilesDir(), "projects");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private ArrangementProject loadAutosaveOrDefault() {
        File f = autosaveFile();
        if (f.isFile()) {
            try {
                return ArrangementProject.loadFromFile(f);
            } catch (Exception ignored) {}
        }
        return ArrangementProject.createDefault();
    }

    private boolean dirty;
    private final Runnable saveTask=this::autosaveQuietly;
    private void saveSoon(){
        dirty=true;ui.removeCallbacks(saveTask);ui.postDelayed(saveTask,400);
    }
    private void restoreSettings(){
        if(project==null)return;
        loopStartBar=project.loopA;loopEndBar=project.loopB;
        renderer.setMasterFx(.88f,project.reverb,project.delay,.30f,.30f);
        cursorBeat=currentBar*(double)project.beatsPerBar;
        stepDuration=project.quarter();
    }
    private void autosaveQuietly() {
        ui.removeCallbacks(saveTask);
        if(!dirty)return;
        if (project == null) return;
        try {
            project.saveToFile(autosaveFile());dirty=false;
        } catch (Exception ignored) {showMessage("Không tự lưu được, kiểm tra bộ nhớ");}
    }

    private void pushUndo() {
        if (project != null) {
            dirty=true;undoHistory.pushSnapshot(project);
        }
    }

    private ArrangementProject.Layer activeLayer() {
        if (project.layers.isEmpty()) {
            project.layers.add(new ArrangementProject.Layer("Lớp 1: Giai điệu", NativeAudioEngine.INST_GRAND_PIANO));
        }
        if (activeLayerIndex < 0 || activeLayerIndex >= project.layers.size()) {
            activeLayerIndex = 0;
        }
        return project.layers.get(activeLayerIndex);
    }

    private void buildShellUi() {
        int pad = ap.dp(10);
        int gap = ap.dp(8);

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ap.background);
        root.setPadding(pad, pad, pad, ap.dp(6));

        // 1. Compact Header Card (Title + Undo/Redo)
        LinearLayout headerCard = ap.surfaceCard();
        LinearLayout topRow = new LinearLayout(host);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(android.view.Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(host);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        topTitleView = new TextView(host);
        ap.styleTitle(topTitleView);
        titleBox.addView(topTitleView);

        topMetaView = new TextView(host);
        ap.styleInfo(topMetaView);
        topMetaView.setPadding(0, ap.dp(2), 0, 0);
        titleBox.addView(topMetaView);
        headerCard.addView(titleBox);

        undoBtn = new Button(host);
        undoBtn.setText("Hoàn tác");
        ap.controlButton(undoBtn, false);
        undoBtn.setOnClickListener(v -> performUndo());
        topRow.addView(undoBtn,weightLp(0,4));

        redoBtn = new Button(host);
        redoBtn.setText("Làm lại");
        ap.controlButton(redoBtn, false);
        redoBtn.setOnClickListener(v -> performRedo());
        topRow.addView(redoBtn,weightLp(4,0));

        headerCard.addView(topRow);
        LinearLayout.LayoutParams hcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hcLp.bottomMargin = gap;


        // 2. Scrollable Tab Content Area (weight = 1f)
        bodyScroll = new ScrollView(host);
        bodyContainer = new LinearLayout(host);
        bodyContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout scrollContent = new LinearLayout(host);
        scrollContent.setOrientation(LinearLayout.VERTICAL);
        scrollContent.addView(headerCard,hcLp);
        bodyScroll.addView(scrollContent);
        root.addView(bodyScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 3. Fixed Transport Dock (Divider + Mini Status + 4 Transport Controls)
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ap.dp(1));
        divLp.topMargin = ap.dp(6);
        divLp.bottomMargin = ap.dp(6);
        root.addView(ap.divider(), divLp);

        miniStatusBtn = new Button(host);
        ap.controlButton(miniStatusBtn, false);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.bottomMargin = ap.dp(6);
        scrollContent.addView(miniStatusBtn, mLp);
        scrollContent.addView(bodyContainer);
        barActions(miniStatusBtn);

        LinearLayout transportRow = new LinearLayout(host);
        transportRow.setOrientation(LinearLayout.HORIZONTAL);
        Button prevBarBtn = new Button(host);
        prevBarBtn.setText("Ô trước");
        ap.controlButton(prevBarBtn, false);
        prevBarBtn.setOnClickListener(v -> moveBar(-1));
        transportRow.addView(prevBarBtn, weightLp(0, 4));

        playBtn = new Button(host);
        playBtn.setText("Phát");
        ap.controlButton(playBtn, true);
        playBtn.setOnClickListener(v -> togglePlayback());
        new Actions(playBtn,12)
            .add("Lặp đoạn A đến B",()->{
                if(loopStartBar<0||loopEndBar<loopStartBar)configureLoopAB(true);
                else startPlayback(loopStartBar*(double)project.beatsPerBar,(loopEndBar+1.)*project.beatsPerBar,true);
            })
            .add("Bật hoặc tắt đếm nhịp",()->{
                metronomeEnabled=!metronomeEnabled;
                showMessage(metronomeEnabled?"Đã bật đếm nhịp cho lần phát tới":"Đã tắt đếm nhịp cho lần phát tới");
                refreshUi();
            });
        transportRow.addView(playBtn, weightLp(2, 2));

        Button nextBarBtn = new Button(host);
        nextBarBtn.setText("Ô sau");
        ap.controlButton(nextBarBtn, false);
        nextBarBtn.setOnClickListener(v -> moveBar(1));
        transportRow.addView(nextBarBtn, weightLp(2, 2));

        Button morePlayBtn = new Button(host);
        morePlayBtn.setText("Tùy chọn");
        ap.controlButton(morePlayBtn, false);
        morePlayBtn.setOnClickListener(v -> showPlaybackMenu());
        transportRow.addView(morePlayBtn, weightLp(4, 0));

        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = ap.dp(6);
        root.addView(transportRow, trLp);

        // 4. Bottom 4-Tab Bar (TalkBack selected state)
        LinearLayout tabBar = new LinearLayout(host);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int tabIdx = i;
            Button tb = new Button(host);
            tb.setText(TAB_NAMES[i]);
            tb.setOnClickListener(v -> {
                if (currentTab != tabIdx) {
                    currentTab = tabIdx;focusAfter=null;lastFocus=null;afterIndex=null;
                    bodyScroll.scrollTo(0, 0);
                    refreshUi();
                }
            });
            tb.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(hostView, info);
                    info.setSelected(currentTab == tabIdx);
                }
            });
            tabBtns[i] = tb;
            tabBar.addView(tb, weightLp(i == 0 ? 0 : 2, i == TAB_NAMES.length - 1 ? 0 : 2));
        }
        root.addView(tabBar);

        host.setContentView(root);
    }

    private LinearLayout.LayoutParams weightLp(int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = ap.dp(leftDp);
        lp.rightMargin = ap.dp(rightDp);
        return lp;
    }

    private void refreshUi() {
        if (project == null || bodyContainer == null) return;
        int totalBars = Math.max(currentBar+1, project.totalBars());
        if (currentBar < 0) currentBar = 0;

        ArrangementProject.Layer layer = activeLayer();
        String sec = project.sectionLabelForBar(currentBar);
        String loopInfo = (loopStartBar >= 0 && loopEndBar >= loopStartBar)
                ? (" · Lặp Ô " + (loopStartBar + 1) + "–" + (loopEndBar + 1))
                : "";
        String metroInfo = metronomeEnabled ? " · Nhịp: Bật" : "";

        topTitleView.setText(project.name);
        topMetaView.setText(String.format(Locale.ROOT, "%d BPM · %s · %s · %d lớp%s%s",
                project.bpm,project.meter(),project.scaleLabel(),project.layers.size(),loopInfo,metroInfo));

        undoBtn.setEnabled(undoHistory.canUndo());
        undoBtn.setAlpha(undoHistory.canUndo() ? 1.0f : 0.45f);
        redoBtn.setEnabled(undoHistory.canRedo());
        redoBtn.setAlpha(undoHistory.canRedo() ? 1.0f : 0.45f);

        miniStatusBtn.setText("Ô "+(currentBar+1)+"/"+totalBars+(sec.isEmpty()?"":" · "+sec)
                +(currentTab==TAB_BAR?" · "+layer.name:""));
        playBtn.setText(renderer.isPlaying() ? "Dừng" : "Phát");

        for (int i = 0; i < tabBtns.length; i++) {
            ap.tabButton(tabBtns[i], currentTab == i);
            tabBtns[i].setSelected(currentTab == i);

        }

        if(focusAfter==null)focusAfter=lastFocus;
        lastFocus=null;
        anchors.clear();
        anchor("bar",miniStatusBtn);
        activeSummary=null;soundControls=null;
        if (techOwner!=layer){resetNextTechniques();techOwner=layer;}
        bodyContainer.removeAllViews();
        if (currentTab == TAB_BAR) renderBarTab(layer, totalBars, sec);
        else if (currentTab == TAB_LAYERS) renderLayersTab(layer);
        else if (currentTab == TAB_ARRANGE) renderArrangeTab();
        else renderStoreTab();

        if(focusAfter!=null){restore(anchors.get(focusAfter));focusAfter=null;}
        if(dirty)saveSoon();
    }

    // ---- Tab 0: Bar-by-Bar Editor ----

    private void renderBarTab(final ArrangementProject.Layer layer, int totalBars, String sec) {
        final boolean isDrum = layer.drum();
        final List<ArrangementProject.NoteEvent> barNotes = project.notesInBar(layer, currentBar);

        soundStrip(bodyContainer,layer);
        LinearLayout barCard = ap.surfaceCard();
        Button rhythm=key(barCard,"Trường độ · "+project.rhythm(stepDuration),()->lengthMenu(x->{stepDuration=x;focusAfter="rhythm";refreshUi();}));
        anchor("rhythm",rhythm);
        int rIdx=0;
        for(int ri=0;ri<ArrangementProject.VALUES.length;ri++){
            if(Math.abs(stepDuration/project.quarter()-ArrangementProject.VALUES[ri])<0.01){rIdx=ri;break;}
        }
        new Actions(rhythm,6,this)
            .steps("Dài hơn",()->{duration(1);rhythm.setText("Trường độ · "+project.rhythm(stepDuration));rhythm.announceForAccessibility(project.rhythm(stepDuration));},
                   "Ngắn hơn",()->{duration(-1);rhythm.setText("Trường độ · "+project.rhythm(stepDuration));rhythm.announceForAccessibility(project.rhythm(stepDuration));})
            .range(rIdx,ArrangementProject.VALUES.length-1)
            .add("Chấm dôi",()->{stepDuration=Math.min(64,stepDuration*1.5);rhythm.setText("Trường độ · "+project.rhythm(stepDuration));});
        Button art=key(barCard,"Diễn tấu · "+activeTechLabel(),()->expression(null,null));
        anchor("art",art);
        new Actions(art,7,this).add("Kỹ thuật nhanh",()->quickTech(layer,null))
            .add("Lực đánh",()->promptNumber("Lực đánh",nextVelocity,1,127,x->nextVelocity=x))
            .add("Gảy dây",()->{resetNextTechniques();nextArt=1;updateKeys();})
            .add("Ngân dài",()->{resetNextTechniques();nextArt=2;updateKeys();})
            .add("Bật hoặc tắt rung",()->{nextVib=nextVib==0?35:0;updateKeys();})
            .add("Bật hoặc tắt tremolo",()->{nextTrem=nextTrem==0?45:0;updateKeys();})
            .add("Đặt lại",()->{resetNextTechniques();art.setText("Diễn tấu · "+activeTechLabel());});
        LinearLayout actRow = new LinearLayout(host);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(0, ap.dp(8), 0, 0);

        Button kbBtn = new Button(host);
        kbBtn.setText("Bàn phím");
        ap.button(kbBtn, true);
        kbBtn.setOnClickListener(v -> showKeyboardEntryDialog());
        new Actions(kbBtn,10).add("Nhập chuỗi nốt",this::showQuickNoteInputDialog)
            .add("Khóa âm giai",this::showScaleLockDialog).add("Cách nhập",this::showNoteEntryChooser);
        actRow.addView(kbBtn, weightLp(0, 4));

        Button rangeBtn = new Button(host);
        rangeBtn.setText("Sửa đoạn");
        ap.button(rangeBtn, false);
        rangeBtn.setOnClickListener(v -> showSectionAndRangeMenu());
        actRow.addView(rangeBtn, weightLp(4, 0));

        barCard.addView(actRow);
        LinearLayout utilRow = new LinearLayout(host);
        utilRow.setOrientation(LinearLayout.HORIZONTAL);
        utilRow.setPadding(0, ap.dp(6), 0, 0);
        String[] filterLabels = {"Lọc: Tất cả", "Lọc: Chỉ nốt", "Đoạn âm thanh"};
        Button filterBtn = new Button(host);
        filterBtn.setText(filterLabels[barFilterMode]);
        ap.button(filterBtn, false);
        filterBtn.setOnClickListener(v -> { barFilterMode = (barFilterMode + 1) % 3; refreshUi(); });
        utilRow.addView(filterBtn, weightLp(0, 4));
        if (!project.sections.isEmpty()) {
            Button jumpBtn = new Button(host);
            jumpBtn.setText("Nhảy tới đoạn");
            ap.button(jumpBtn, false);
            jumpBtn.setOnClickListener(v -> {
                String[] secLabels = new String[project.sections.size()];
                for (int i = 0; i < secLabels.length; i++) {
                    ArrangementProject.SongSection s = project.sections.get(i);
                    secLabels[i] = "Ô " + (s.startBar + 1) + " · " + s.label;
                }
                ap.showCardListDialog(host, "Nhảy tới phân đoạn", secLabels, (d, i) -> {
                    currentBar = project.sections.get(i).startBar;
                    focusAfter = "bar";
                    refreshUi();
                });
            });
            utilRow.addView(jumpBtn, weightLp(4, 0));
        } else {
            Button optBtn = new Button(host);
            optBtn.setText("Nhịp & Sao chép");
            ap.button(optBtn, false);
            optBtn.setOnClickListener(v -> options());
            utilRow.addView(optBtn, weightLp(4, 0));
        }
        barCard.addView(utilRow);
        if (!project.sections.isEmpty()) {
            key(barCard,"Nhịp và sao chép",this::options);
        }
        addCardWithMargin(bodyContainer, barCard, 10);

        List<ArrangementProject.NoteEvent> shownNotes = new ArrayList<>();
        for (ArrangementProject.NoteEvent ev : barNotes) {
            if (barFilterMode == 1 && !ev.audio.isEmpty()) continue;
            if (barFilterMode == 2 && ev.audio.isEmpty()) continue;
            shownNotes.add(ev);
        }

        if(!shownNotes.isEmpty())heading("Nội dung · "+shownNotes.size());

        if (shownNotes.isEmpty()) {
            TextView empty = new TextView(host);
            empty.setText(barNotes.isEmpty()?"Thêm nốt":"Bỏ bộ lọc");
            ap.cardRow(empty, false, false);
            empty.setOnClickListener(v -> {
                if (barNotes.isEmpty()) showNoteEntryChooser();
                else { barFilterMode = 0; refreshUi(); }
            });
            addCardWithMargin(bodyContainer, empty, 8);
            return;
        }

        for (final ArrangementProject.NoteEvent ev : shownNotes) {
            TextView row = new TextView(host);
            ap.cardRow(row,false,false);
            noteRow(row,layer,ev);
            addCardWithMargin(bodyContainer, row, 8);
        }
    }

    // ---- Tab 1: Layers & Mixer ----

    private void renderLayersTab(final ArrangementProject.Layer active) {
        soundStrip(bodyContainer,active);
        pair("Bộ trộn & Hiệu ứng",()->showLayerSettingsDialog(active),"Tiếng kép & Liên kết",()->showSoundPickerForLayer(active));
        LinearLayout topAct = new LinearLayout(host);
        topAct.setOrientation(LinearLayout.HORIZONTAL);
        Button addBtn = new Button(host);
        addBtn.setText("Thêm lớp");
        ap.button(addBtn, true);
        addBtn.setOnClickListener(v -> addNewLayerDialog());
        topAct.addView(addBtn, weightLp(0, 4));

        Button dupBtn = new Button(host);
        dupBtn.setText("Nhân đôi lớp");
        ap.button(dupBtn, false);
        dupBtn.setOnClickListener(v -> {
            pushUndo();
            ArrangementProject.Layer copy = active.duplicate(active.name + " (bản sao)");
            project.layers.add(copy);
            activeLayerIndex = project.layers.size() - 1;
            focusAfter="sfBtn";refreshUi();
        });
        topAct.addView(dupBtn, weightLp(4, 0));
        addCardWithMargin(bodyContainer, topAct, 10);


        for (int i = 0; i < project.layers.size(); i++) {
            final int idx = i;
            final ArrangementProject.Layer l = project.layers.get(i);
            final boolean isSelected = (i == activeLayerIndex);

            TextView card = new TextView(host);
            card.setText(layerText(l,i,isSelected));
            ap.cardRow(card, isSelected, isSelected);
            card.setOnClickListener(v -> {
                if (activeLayerIndex != idx) {
                    activeLayerIndex = idx;focusAfter=l;
                    refreshUi();
                } else {
                    showLayerSettingsDialog(l);
                }
            });
            layerActions(card,l,idx);
            if (isSelected) activeSummary=card;
            addCardWithMargin(bodyContainer, card, 8);
        }

        if (project.layers.size() > 1) {
            Button delBtn = new Button(host);
            delBtn.setText("Xóa lớp đang chọn (" + active.name + ")");
            ap.button(delBtn, false);
            delBtn.setTextColor(ap.danger);
            delBtn.setOnClickListener(v -> {
                pushUndo();
                project.layers.remove(activeLayerIndex);
                activeLayerIndex = Math.max(0, activeLayerIndex - 1);
                refreshUi();
            });
            addCardWithMargin(bodyContainer, delBtn, 8);
        }
    }

    // ---- Tab 2: Smart Arranger ----

    private String layerText(ArrangementProject.Layer l,int i,boolean selected){
        String name=l.name;
        String tone=l.instrumentLabel();
        if(!selected && !name.endsWith(tone))name+=" · "+tone;
        return name+" · "+l.notes.size()+" nốt · "+Math.round(l.volume*100)+"%"
                +(Math.abs(l.pan)>.05?" · "+formatPan(l.pan):"")
                +(l.solo?" · Nghe riêng":"")+(l.muted?" · Tắt tiếng":"");
    }
    private void heading(String name){
        TextView view=new TextView(host);ap.styleSectionTitle(view);view.setText(name);bodyContainer.addView(view);
    }
    private void pair(String one,Runnable first,String two,Runnable second){
        LinearLayout group=new LinearLayout(host);group.setOrientation(LinearLayout.HORIZONTAL);
        Button a=new Button(host),b=new Button(host);ap.button(a,false);ap.button(b,false);
        a.setText(one);a.setOnClickListener(v->first.run());b.setText(two);b.setOnClickListener(v->second.run());
        group.addView(a,weightLp(0,4));group.addView(b,weightLp(4,0));addCardWithMargin(bodyContainer,group,8);
        if(one.equals("Bộ trộn")){
            ArrangementProject.Layer l=activeLayer();
            anchor("mix",a);
            new Actions(a,17,this).add("Tăng âm lượng",()->mix(l,.05f,0))
                .add("Giảm âm lượng",()->mix(l,-.05f,0))
                .add("Lệch trái",()->mix(l,0,-.1f)).add("Lệch phải",()->mix(l,0,.1f))
                .add("Đưa về giữa",()->mix(l,0,-l.pan));
        }
    }

    private void renderArrangeTab() {
        heading("Cấu trúc bài");
        List<ArrangementProject.SongSection> sections=new ArrayList<>(project.sections);
        if(sections.isEmpty()||sections.get(0).startBar>0)
            sections.add(0,new ArrangementProject.SongSection(0,sections.isEmpty()?"Cả bài":"Mở đầu"));
        for(int idx=0;idx<sections.size();idx++){
            ArrangementProject.SongSection s=sections.get(idx);
            int first=s.startBar;
            int end=idx+1<sections.size()?sections.get(idx+1).startBar:Math.max(first+1,project.totalBars());
            boolean active=first<=currentBar&&currentBar<end;
            Button row=new Button(host);ap.button(row,active);
            row.setText(s.label+" · Ô "+(first+1)+(end>first+1?"–"+end:""));
            row.setSelected(active);anchor(s,row);
            Runnable jump=()->{currentTab=TAB_BAR;currentBar=first;focusAfter="bar";refreshUi();};
            Runnable listen=()->startPlayback((double)first*project.beatsPerBar,(double)end*project.beatsPerBar,false);
            Runnable repeat=()->startPlayback((double)first*project.beatsPerBar,(double)end*project.beatsPerBar,true);
            Runnable copy=()->{
                copiedLayers.clear();
                for(ArrangementProject.Layer l:project.layers)
                    copiedLayers.add(ArrangementProject.copyBarRange(l,first,end-1,project.beatsPerBar));
                showMessage("Đã chép "+(end-first)+" ô trên "+copiedLayers.size()+" lớp");
            };
            Runnable mark=()->{currentBar=first;showSetSectionDialog();};
            Runnable[] tasks={jump,listen,repeat,copy,mark};
            String[] names={"Đến đoạn","Nghe đoạn","Lặp đoạn","Chép mọi lớp","Tên đoạn"};
            row.setOnClickListener(v->choose(s.label,names,i->tasks[i].run()));
            Actions actions=new Actions(row,16,this);
            for(int k=0;k<tasks.length;k++)actions.add(names[k],tasks[k]);
            addCardWithMargin(bodyContainer,row,6);
        }
        pair("Đánh dấu đoạn",this::showSetSectionDialog,"Dán tại ô này",this::pasteLayers);
        heading("Hòa âm");
        pair("Vòng hợp âm",this::showChordProgressionHelper,"Đệm và bass",()->showAccompanimentDialog("C Am F G"));
        pair("Trống và báo",this::showDrumGeneratorDialog,"Tạo bè",this::showAutoHarmonyDialog);
        pair("Mẫu và vòng lặp",this::loops,"Khóa âm giai",this::showScaleLockDialog);
        heading("Nhịp độ & Biểu diễn");
        pair("Nhịp độ và số chỉ nhịp",this::showTempoAndTimeSigDialog,"Chơi trực tiếp & MIDI",this::performance);
    }

    private void pasteLayers(){
        if(copiedLayers.size()!=project.layers.size()){showMessage("Hãy chép lại các lớp");return;}
        pushUndo();
        for(int k=0;k<copiedLayers.size();k++)
            ArrangementProject.pasteBarRange(project.layers.get(k),copiedLayers.get(k),currentBar,project.beatsPerBar,false);
        refreshUi();
    }

    private void renderStoreTab() {
        heading("Thư viện SoundFont");
        pair("Kho tải nhạc cụ",soundFontStoreUi::openStoreHome,"Quản lý tệp đã tải",soundFontStoreUi::openLocalManager);
        pair("Tiếng yêu thích",()->soundFontStoreUi.openFavoritesManager(callback(activeLayer())),"Nhập tệp & Nơi lưu",()->choose("Tệp & Thư mục lưu",new String[]{"Nhập tệp .sf2 / .sf3 từ máy","Chọn thư mục lưu SoundFont"},i->{if(i==0)soundFontStoreUi.importLocalSoundFont();else soundFontStoreUi.openStorageSettings();}));
        heading("Dự án & Xuất bản");
        pair("Mở, lưu, tạo mới",this::showProjectDialog,"Hiệu ứng tổng",this::showMasterFxDialog);
        pair("Nhập âm thanh / MIDI",()->choose("Nhập vào dự án",new String[]{"Nhập đoạn âm thanh (WAV/MP3/OGG)","Nhập tệp MIDI (.mid)"},i->{if(i==0)importAudio();else importMidiFlow();}),
             "Xuất bản phối / MIDI",()->choose("Xuất sản phẩm",new String[]{"Xuất bản phối hoàn chỉnh","Xuất riêng từng lớp (Stems)","Xuất tệp MIDI (.mid)"},i->{if(i==0)showExportAudioDialog();else if(i==1)stems();else exportMidiFlow();}));
    }

    private void addCardWithMargin(LinearLayout parent, View v, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ap.dp(bottomDp);
        parent.addView(v, lp);
    }

    // ---- Undo / Redo & Bar Navigation ----

    private void performUndo() {
        if (!undoHistory.canUndo()) {
            showMessage("Không có thao tác nào để hoàn tác.");
            return;
        }
        ArrangementProject restored=undoHistory.undo(project);if(restored==null)return;
        project=restored;restoreSettings();dirty=true;
        refreshUi();
        showMessage("Đã hoàn tác.");
    }

    private void performRedo() {
        if (!undoHistory.canRedo()) {
            showMessage("Không có thao tác nào để làm lại.");
            return;
        }
        ArrangementProject restored=undoHistory.redo(project);if(restored==null)return;
        project=restored;restoreSettings();dirty=true;
        refreshUi();
        showMessage("Đã làm lại.");
    }

    private void moveBar(int delta) {
        currentBar = Math.max(0, currentBar + delta);cursorBeat=currentBar*(double)project.beatsPerBar;
        refreshUi();
    }

    private void showJumpBarDialog() {
        int totalBars = Math.max(currentBar+1, project.totalBars());
        List<String> labels = new ArrayList<>();
        final List<Integer> barTargets = new ArrayList<>();

        labels.add("Nhập số ô nhịp bất kỳ (1.." + (totalBars + 16) + ")...");
        barTargets.add(-1);

        for (ArrangementProject.SongSection s : project.sections) {
            labels.add("★ Đoạn \"" + s.label + "\" (Ô " + (s.startBar + 1) + ")");
            barTargets.add(s.startBar);
        }

        for (int b = 0; b < totalBars; b++) {
            String sec = project.sectionLabelForBar(b);
            int cnt = project.notesInBar(activeLayer(), b).size();
            labels.add((b == currentBar ? "▶ " : "") + "Ô " + (b + 1)
                    + (sec.isEmpty() ? "" : " [" + sec + "]") + " · " + cnt + " nốt");
            barTargets.add(b);
        }

        ap.showCardListDialog(host, "Nhảy tới Ô nhịp hoặc Đoạn", labels.toArray(new String[0]), (d, which) -> {
            int target = barTargets.get(which);
            if (target < 0) {
                promptNumber("Nhập số ô nhịp (1 trở lên)", currentBar + 1, 1, 999, val -> {
                    currentBar = val - 1;
                    refreshUi();
                });
            } else {
                currentBar = target;
                refreshUi();
            }
        });
    }

    // ---- Unified Playback & Loop A-B ----

    private void togglePlayback() {
        if (renderer.isPlaying()) {
            renderer.stop();
            playBtn.setText("Phát");
            return;
        }
        startPlayback(0.0, -1.0, false);
    }

    private void startPlayback(double startBeat, double endBeat, boolean loop) {
        if (renderer.isPlaying()) renderer.stop();
        if(!ready())return;
        renderer.playArrangementAsync(project, startBeat, endBeat, loop, metronomeEnabled,
                () -> ui.post(() -> {
                    if (!destroyed){playBtn.setText(renderer.isPlaying()?"Dừng":"Phát");if(!renderer.failure.isEmpty())showMessage(renderer.failure);}
                }));
        playBtn.setText("Dừng");
    }

    private void showPlaybackMenu() {
        String loopLabel = (loopStartBar >= 0 && loopEndBar >= loopStartBar)
                ? ("Phát lặp đoạn A–B (Ô " + (loopStartBar + 1) + " đến " + (loopEndBar + 1) + ")")
                : "Đặt & Phát lặp đoạn A–B...";
        String[] opts = {
                "Phát từ đầu bài (Ô 1)",
                "Phát từ Ô hiện tại (Ô " + (currentBar + 1) + ")",
                loopLabel,
                "Cài đặt lại khoảng lặp A–B...",
                "Tắt lặp A–B",
                "Đếm nhịp: " + (metronomeEnabled ? "Đang BẬT (bấm để tắt)" : "Đang TẮT (bấm để bật)")
        };
        ap.showCardListDialog(host, "Điều khiển phát nhạc", opts, (d, which) -> {
            if (which == 0) startPlayback(0.0, -1.0, false);
            else if (which == 1) startPlayback(currentBar * (double) project.beatsPerBar, -1.0, false);
            else if (which == 2) {
                if (loopStartBar >= 0 && loopEndBar >= loopStartBar) {
                    startPlayback(loopStartBar * (double) project.beatsPerBar,
                            (loopEndBar + 1) * (double) project.beatsPerBar, true);
                } else {
                    configureLoopAB(true);
                }
            } else if (which == 3) configureLoopAB(true);
            else if (which == 4) {
                pushUndo();loopStartBar = project.loopA=-1;
                loopEndBar = project.loopB=-1;
                if (renderer.isPlaying()) renderer.stop();
                refreshUi();
                showMessage("Đã tắt lặp đoạn A–B.");
            } else {
                metronomeEnabled = !metronomeEnabled;
                refreshUi();
            }
        });
    }

    private void configureLoopAB(boolean playImmediately) {
        int defA = loopStartBar >= 0 ? (loopStartBar + 1) : (currentBar + 1);
        int defB = loopEndBar >= defA - 1 ? (loopEndBar + 1) : (defA + 3);
        promptNumber("Ô bắt đầu lặp (A)", defA, 1, 999, aBar ->
                promptNumber("Ô kết thúc lặp (B)", Math.max(aBar, defB), aBar, 999, bBar -> {
                    pushUndo();loopStartBar = project.loopA=aBar - 1;
                    loopEndBar = project.loopB=bBar - 1;
                    refreshUi();
                    if (playImmediately) {
                        startPlayback(loopStartBar * (double) project.beatsPerBar,
                                (loopEndBar + 1) * (double) project.beatsPerBar, true);
                    }
                }));
    }

    // ---- Note Editing & Bar-Range Tools ----

    private void showEditNoteDialog(final ArrangementProject.Layer layer,
                                    final ArrangementProject.NoteEvent ev,
                                    final boolean isDrum) {
        String bendStr = Math.abs(ev.bendSemis) < 0.01 ? "Không luyến" : String.format(Locale.ROOT, "%+.1f nửa cung", ev.bendSemis);
        choose(pitch(ev.midi,isDrum),new String[]{
                "Nghe thử","Cao độ","Lực đánh "+ev.velocity,"Luyến cao độ, "+bendStr,
                "Dáng luyến: "+BEND_SHAPE_NAMES[ev.bendShape],
                "Vuốt nối nốt trước: "+(ev.slideFromPrev?"Bật":"Tắt")
        },i->{
            if(i==0)renderer.audition(project,layer,ev);
            if(i==1)promptText("Cao độ, ví dụ C4 hoặc F#4",ArrangementProject.midiToName(ev.midi),txt->{
                int m=ArrangementProject.parseNoteToken(txt,isDrum);
                if(m<0 || m>127){showMessage("Không hiểu tên nốt");return;}
                edit(layer,ev,()->ev.midi=!isDrum&&project.scaleType>0?project.snapMidiToScale(m):m);
            });
            if(i==2)promptNumber("Lực đánh",ev.velocity,1,127,x->edit(layer,ev,()->ev.velocity=x));
            if(i==3)choose("Luyến cao độ",new String[]{"Tắt luyến","Lên nửa cung","Lên một cung","Xuống nửa cung","Xuống một cung"},
                k->edit(layer,ev,()->ev.bendSemis=new double[]{0,1,2,-1,-2}[k]));
            if(i==4)choose("Dáng luyến cao độ",BEND_SHAPE_NAMES,k->edit(layer,ev,()->ev.bendShape=k));
            if(i==5)edit(layer,ev,()->ev.slideFromPrev=!ev.slideFromPrev);
        });
    }

    private void showSectionAndRangeMenu() {
        String clipInfo = barClipboard.isEmpty()
                ? "Dán đoạn đã chép (chưa có dữ liệu)"
                : ("Dán đoạn đã chép (" + barClipboardCount + " ô, " + barClipboard.size() + " nốt) vào Ô " + (currentBar + 1));
        String[] opts = {
                "Đặt / Xóa tên Đoạn nhạc tại Ô " + (currentBar + 1),
                "Sao chép khoảng ô nhịp...",
                clipInfo,
                "Xóa khoảng ô nhịp...",
                "Chỉnh đường cong lực đánh (Fade In / Out / Nhấn phách)...",
                "Diễn tấu: Legato / Staccato / Rải dây (Strum)...",
                "Làm tự nhiên (Humanize) khoảng ô nhịp...",
                "Áp dụng nhịp điệu Swing (Jazz / Lo-Fi)..."
        };
        ap.showCardListDialog(host, "Biên tập Đoạn & Diễn tấu", opts, (d, which) -> {
            if (which == 0) showSetSectionDialog();
            else if (which == 1) {
                promptBarRange("Sao chép từ ô", "Đến ô", (a, b) -> {
                    barClipboard = ArrangementProject.copyBarRange(activeLayer(), a - 1, b - 1, project.beatsPerBar);
                    barClipboardCount = (b - a + 1);
                    showMessage("Đã chép " + barClipboard.size() + " nốt (" + barClipboardCount + " ô).");
                });
            } else if (which == 2) {
                if (barClipboard.isEmpty()) {
                    showMessage("Bộ nhớ tạm đang trống. Hãy sao chép một khoảng ô trước.");
                    return;
                }
                String[] pasteOpts = {"Ghi đè lên đoạn tại Ô " + (currentBar + 1), "Trộn chồng lên nốt đang có"};
                ap.showCardListDialog(host, "Cách dán vào Ô " + (currentBar + 1), pasteOpts, (d2, w2) -> {
                    pushUndo();
                    ArrangementProject.pasteBarRange(activeLayer(), barClipboard, currentBar, project.beatsPerBar, w2 == 0);
                    refreshUi();
                    showMessage("Đã dán " + barClipboard.size() + " nốt vào Ô " + (currentBar + 1) + ".");
                });
            } else if (which == 3) {
                promptBarRange("Xóa từ ô", "Đến ô", (a, b) -> {
                    pushUndo();
                    int removed = ArrangementProject.deleteBarRange(activeLayer(), a - 1, b - 1, project.beatsPerBar);
                    refreshUi();
                    showMessage("Đã xóa " + removed + " nốt.");
                });
            } else if (which == 4) {
                String[] curves = {"Nhỏ dần (Fade Out)", "Lớn dần (Crescendo / Fade In)", "Nhấn phách mạnh (Phách 1 & 3)", "Cân bằng đều (Normalize)"};
                ap.showCardListDialog(host, "Chọn đường cong lực đánh", curves, (d2, mode) ->
                        promptBarRange("Áp dụng từ ô", "Đến ô", (a, b) -> {
                            pushUndo();
                            int n = ArrangementProject.applyVelocityCurve(activeLayer(), a - 1, b - 1, project.beatsPerBar, mode);
                            refreshUi();
                            showMessage("Đã chỉnh lực đánh cho " + n + " nốt.");
                        }));
            } else if (which == 5) {
                String[] arts = {"Ngân mượt chồng lấn (Legato / Pedal)", "Ngắt gọn dứt khoát (Staccato)", "Rải dây hợp âm tự nhiên (Guitar/Harp Strum)"};
                ap.showCardListDialog(host, "Chọn kỹ thuật diễn tấu", arts, (d2, mode) ->
                        promptBarRange("Áp dụng từ ô", "Đến ô", (a, b) -> {
                            pushUndo();
                            int n = ArrangementProject.applyArticulation(activeLayer(), a - 1, b - 1, project.beatsPerBar, mode);
                            refreshUi();
                            showMessage("Đã áp dụng diễn tấu cho " + n + " nốt.");
                        }));
            } else if (which == 6) {
                promptBarRange("Humanize từ ô", "Đến ô", (a, b) -> {
                    pushUndo();
                    int n = ArrangementProject.humanizeLayer(activeLayer(), a - 1, b - 1, project.beatsPerBar, System.currentTimeMillis());
                    refreshUi();
                    showMessage("Đã làm tự nhiên cho " + n + " nốt.");
                });
            } else {
                final double[] swings = {0.35, 0.55, 0.75};
                String[] sLabels = {"Swing nhẹ (Lo-Fi / Pop 35%)", "Swing chuẩn (Jazz 55%)", "Swing sâu (Blues / Shuffle 75%)"};
                ap.showCardListDialog(host, "Chọn độ lệch nhịp Swing", sLabels, (d2, idx) ->
                        promptBarRange("Swing từ ô", "Đến ô", (a, b) -> {
                            pushUndo();
                            int n = ArrangementProject.applySwing(activeLayer(), a - 1, b - 1, project.beatsPerBar, swings[idx]);
                            refreshUi();
                            showMessage("Đã áp dụng Swing cho " + n + " nốt.");
                        }));
            }
        });
    }

    private void showSetSectionDialog() {
        final String[] presets = {"Intro", "Phiên khúc (Verse)", "Tiền điệp khúc (Pre-Chorus)", "Điệp khúc (Chorus)", "Giang tấu (Bridge)", "Độc tấu", "Kết (Outro)", "Nhập tên khác...", "Xóa tên đoạn tại ô này"};
        ap.showCardListDialog(host, "Đánh dấu Đoạn tại Ô " + (currentBar + 1), presets, (d, which) -> {
            if (which == presets.length - 1) {
                pushUndo();
                project.setSection(currentBar, "");
                refreshUi();
            } else if (which == presets.length - 2) {
                promptText("Tên đoạn nhạc", project.sectionLabelForBar(currentBar), txt -> {
                    pushUndo();
                    project.setSection(currentBar, txt);
                    refreshUi();
                });
            } else {
                pushUndo();
                project.setSection(currentBar, presets[which]);
                refreshUi();
            }
        });
    }

    // ---- Layers & SoundFont / Layered Instruments ----

    private void addNewLayerDialog() {
        indexed(this::newLayerIndexed);
    }
    private void newLayerIndexed(){
        final boolean hasSf = !shelf.packs.isEmpty();
        if (hasSf) {
            String[] opts = {"Chọn tiếng từ SoundFont đã tải", "Dùng tiếng có sẵn"};
            ap.showCardListDialog(host, "Tạo lớp nhạc cụ mới", opts, (d, w) -> {
                if (w == 0) {
                    soundFontStoreUi.openPresetPicker(new SoundFontStoreUi.PresetPickedCallback() {
                        @Override
                        public void onPicked(String sfPath, int bank, int preset, String displayName) {
                            pushUndo();
                            int inst = bank == 128 ? NativeAudioEngine.INST_DRUM_KIT : NativeAudioEngine.INST_GRAND_PIANO;
                            ArrangementProject.Layer layer = new ArrangementProject.Layer(
                                    "Lớp " + (project.layers.size() + 1), inst);
                            layer.sfPath = sfPath;
                            layer.sfBank = bank;
                            layer.sfPreset = preset;
                            layer.sfDisplayName = displayName;
                            project.layers.add(layer);
                            activeLayerIndex = project.layers.size() - 1;
                            refreshUi();
                        }

                        @Override
                        public void onCleared() {
                            showBuiltInFallbackPickerForNewLayer();
                        }
                    });
                } else {
                    showBuiltInFallbackPickerForNewLayer();
                }
            });
        } else {
            showBuiltInFallbackPickerForNewLayer();
        }
    }

    private void showBuiltInFallbackPickerForNewLayer() {
        ap.showCardListDialog(host, "Chọn tiếng có sẵn", NativeAudioEngine.BUILTIN_NAMES, (d, inst) -> {
            pushUndo();
            project.layers.add(new ArrangementProject.Layer(
                    "Lớp " + (project.layers.size() + 1), inst));
            activeLayerIndex = project.layers.size() - 1;
            focusAfter="sfBtn";refreshUi();
        });
    }

    private SoundShelf shelf = new SoundShelf();
    private volatile int shelfGeneration;
    private boolean indexing;
    private Runnable afterIndex;
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();

    void reloadShelf() {
        if(destroyed)return;
        final int token=++shelfGeneration;
        indexing=true;
        scanner.execute(()->{
            if(token!=shelfGeneration)return;
            try {
                SoundShelf result=SoundShelf.load(soundFontLibrary.packages(),SoundFontCatalog.getAllStaticItems(host));
                ui.post(()->{
                    if(destroyed||token!=shelfGeneration)return;
                    shelf=result;indexing=false;
                    if(soundControls!=null && soundControls.isShown())updateStrip(activeLayer());
                    Runnable pending=afterIndex;afterIndex=null;
                    if(pending!=null)pending.run();
                });
            } catch(Exception ex){
                ui.post(()->{
                    if(destroyed||token!=shelfGeneration)return;
                    indexing=false;afterIndex=null;
                    showMessage("Không lập được danh sách gói");
                });
            }
        });
    }
    private void indexed(Runnable next) {
        if(!indexing){next.run();return;}
        afterIndex=next;
        showMessage("Đang đọc thư viện");
    }
    private Button toneButton;
    private LinearLayout soundControls;
    private TextView activeSummary;
    private void soundStrip(LinearLayout parent,ArrangementProject.Layer l){
        soundControls=new LinearLayout(host);soundControls.setOrientation(LinearLayout.VERTICAL);
        toneButton=key(soundControls,"Tiếng",()->indexed(()->families(l,"")));
        anchor("sfBtn",toneButton);
        addCardWithMargin(parent,soundControls,8);
        updateStrip(l);
    }
    private void updateStrip(ArrangementProject.Layer l){
        SoundShelf.Pack p=shelf.current(l);
        String scope=p!=null?p.family:(l.sfPath.isEmpty()?"Tiếng có sẵn":"SoundFont");
        toneButton.setText("Tiếng: "+l.instrumentLabel()+" · "+scope);
        toneButton.setContentDescription("Tiếng: "+l.instrumentLabel()+", danh mục "+scope
                +". Vuốt lên xuống để đổi tiếng trong danh mục, nhấp hai lần để chọn danh mục khác.");
        int curPos=0, maxPos=1;
        if(p==null && l.sfPath.isEmpty()){
            curPos=l.builtInInstrument;
            maxPos=NativeAudioEngine.BUILTIN_NAMES.length-1;
        } else if(p!=null){
            List<SoundShelf.Tone> all=shelf.tonesInFamily(p.family);
            if(!all.isEmpty()){
                curPos=shelf.familyPosition(p.family,l);
                maxPos=Math.max(1,all.size()-1);
            }
        }
        Actions tones=new Actions(toneButton,15,this)
            .steps("Tiếng sau",()->stepTone(l,1),"Tiếng trước",()->stepTone(l,-1))
            .range(curPos,maxPos)
            .add("Chọn danh mục khác...",()->indexed(()->families(l,"")));
        if(p!=null){
            tones.add("Xem danh sách tiếng trong "+p.family+"...",()->familyTones(l,p.family,""))
                 .add("Kỹ thuật trong gói",()->presetTechniques(l))
                 .add("Ghim hoặc bỏ ghim",()->toggleFavorite(l));
        } else if(l.sfPath.isEmpty()){
            tones.add("Chọn trong 26 tiếng có sẵn...",()->builtIn(l));
        }
        tones.add("Tiếng kép và liên kết...",()->showSoundPickerForLayer(l));
    }
    private void toggleFavorite(ArrangementProject.Layer l){
        showMessage(soundFontLibrary.toggleFavoritePreset(l.sfPath,l.sfBank,l.sfPreset,l.sfDisplayName)?"Đã ghim":"Đã bỏ ghim");
    }
    private void presetTechniques(ArrangementProject.Layer l){ presetTechniques(l,null); }
    private void presetTechniques(ArrangementProject.Layer l,ArrangementProject.NoteEvent target){
        String path=l.sfPath;int b=l.sfBank,n=l.sfPreset;
        ArrangementProject.Layer snapshot=l.settingsCopy(l.name);
        io.execute(()->{
            List<InstrumentTechniques.Technique> list=InstrumentTechniques.discoverPresetTechniques(snapshot,soundFontSynth);
            ui.post(()->{
                if(destroyed || activeLayer()!=l || !path.equals(l.sfPath)||b!=l.sfBank||n!=l.sfPreset)return;
                if(list.isEmpty())showMessage("Gói này không có kỹ thuật riêng");
                else if(target==null)showPresetTechniquePicker(l,list);
                else {
                    String[] names=new String[list.size()+1];names[0]="Tiếng gốc";
                    for(int i=0;i<list.size();i++)names[i+1]=list.get(i).label;
                    choose("Kỹ thuật trong gói",names,i->edit(l,target,()->applyTechniqueToNote(target,i==0?null:list.get(i-1))));
                }
            });
        });
    }
    private void browseFamily(SoundShelf.Pack p,ArrangementProject.Layer l,int direction){
        List<String> keys=new ArrayList<>(shelf.groups.keySet());
        java.util.Collections.sort(keys,(x,y)->SoundShelf.fold(x).compareTo(SoundShelf.fold(y)));
        String next=keys.get((keys.indexOf(p.family)+keys.size()+direction)%keys.size());
        packs(l,next,"");
    }
    private void families(ArrangementProject.Layer l,String q){
        if(activeLayer()!=l)return;
        List<String> labels=new ArrayList<>();List<Runnable> jobs=new ArrayList<>();
        labels.add("Tìm nhạc cụ");jobs.add(()->promptText("Tên nhạc cụ",q,v->families(l,v)));
        labels.add("Tìm gói");jobs.add(()->promptText("Tên gói","",v->packs(l,null,v)));
        labels.add("Có sẵn");jobs.add(()->builtIn(l));
        labels.add("Yêu thích");jobs.add(()->soundFontStoreUi.openFavoritesManager(callback(l)));
        List<String> keys=new ArrayList<>(shelf.groups.keySet());
        java.util.Collections.sort(keys,(x,y)->SoundShelf.fold(x).compareTo(SoundShelf.fold(y)));
        for(String name:keys)if(SoundShelf.fold(name).contains(SoundShelf.fold(q))){
            int toneCount=shelf.tonesInFamily(name).size();
            labels.add(name+" · "+toneCount+" tiếng");
            jobs.add(()->familyTones(l,name,""));
        }
        labels.add("Tải thêm");jobs.add(soundFontStoreUi::openStoreHome);
        if(shelf.unreadable>0){labels.add("Tệp lỗi · "+shelf.unreadable);jobs.add(soundFontStoreUi::openLocalManager);}
        choose("Nhạc cụ",labels.toArray(new String[0]),i->jobs.get(i).run());
    }
    private void builtIn(ArrangementProject.Layer l){
        choose("Tiếng có sẵn",NativeAudioEngine.BUILTIN_NAMES,i->useBuiltIn(l,i));
    }
    private void packs(ArrangementProject.Layer l,String family,String q){
        List<SoundShelf.Pack> all=family==null?shelf.packs:shelf.groups.get(family);
        if(all==null){families(l,"");return;}
        List<String> labels=new ArrayList<>();
        List<Runnable> jobs=new ArrayList<>();
        labels.add("Tìm gói");jobs.add(()->promptText("Tên gói",q,v->packs(l,family,v)));
        if(!all.isEmpty()){
            labels.add("Đến gói số");jobs.add(()->promptNumber("Số gói",1,1,all.size(),n->usePack(l,all.get(n-1))));
        }
        for(int i=0;i<all.size();i++){
            SoundShelf.Pack p=all.get(i);
            if(!SoundShelf.fold(p.label+" "+p.family).contains(SoundShelf.fold(q)))continue;
            labels.add((i+1)+". "+(family==null?p.family+" · ":"")+p.label);
            jobs.add(()->usePack(l,p));
        }
        labels.add("Tải thêm");jobs.add(()->soundFontStoreUi.openFamily(family));
        ap.showStyled(ap.dialogBuilder(host,family==null?"Gói đã cài":family)
            .setItems(labels.toArray(new String[0]),(d,i)->jobs.get(i).run())
            .setNegativeButton("Nhạc cụ",(d,i)->families(l,"")));
    }
    private void familyTones(ArrangementProject.Layer l,String family,String q){
        List<SoundShelf.Tone> all=shelf.tonesInFamily(family);
        if(all.isEmpty()){families(l,"");return;}
        List<String> labels=new ArrayList<>();
        List<Runnable> jobs=new ArrayList<>();
        labels.add(q.isEmpty()?("Tìm nhanh trong "+all.size()+" tiếng..."):("Đang tìm: \""+q+"\" · Bấm để đổi"));
        jobs.add(()->promptText("Tên tiếng trong "+family,q,v->familyTones(l,family,v)));
        labels.add("Dùng danh mục "+family+" để vuốt lên/xuống");
        jobs.add(()->{
            SoundShelf.Tone first=all.get(0);
            useOption(l,new SoundOption(first.path,first.bank,first.program,first.name,first.packLabel),first.packKey,"sfBtn");
        });
        for(SoundShelf.Tone t:all){
            if(!q.isEmpty()&&!SoundShelf.fold(t.name+" "+t.packLabel).contains(SoundShelf.fold(q)))continue;
            labels.add(t.name+" · "+t.packLabel);
            jobs.add(()->useOption(l,new SoundOption(t.path,t.bank,t.program,t.name,t.packLabel),t.packKey,"sfBtn"));
        }
        ap.showStyled(ap.dialogBuilder(host,family+" ("+all.size()+" tiếng)")
            .setItems(labels.toArray(new String[0]),(d,i)->jobs.get(i).run())
            .setNegativeButton("Danh mục",(d,i)->families(l,"")));
    }
    private void tones(ArrangementProject.Layer l,SoundShelf.Pack p,String q){
        List<String> labels=new ArrayList<>();
        List<SoundShelf.Tone> matched=new ArrayList<>();
        for(SoundShelf.Tone t:p.tones)if(SoundShelf.fold(t.name).contains(SoundShelf.fold(q))){
            labels.add(t.name+" · "+t.bank+":"+t.program);matched.add(t);
        }
        ap.showStyled(ap.dialogBuilder(host,p.label)
            .setItems(labels.toArray(new String[0]),(d,i)->useTone(l,p,matched.get(i),"sfBtn"))
            .setNeutralButton("Tìm",(d,i)->promptText("Tên tiếng",q,v->tones(l,p,v)))
            .setNegativeButton("Gói",(d,i)->packs(l,p.family,"")));
    }
    private SoundFontStoreUi.PresetPickedCallback callback(ArrangementProject.Layer l){
        return new SoundFontStoreUi.PresetPickedCallback(){
            public void onPicked(String path,int b,int n,String name){
                useOption(l,new SoundOption(path,b,n,name,""),"","sfBtn");
            }
            public void onCleared(){builtIn(l);}
        };
    }
    private void stepTone(ArrangementProject.Layer l,int dir){
        SoundShelf.Pack p=shelf.current(l);
        if(p!=null){
            SoundShelf.Tone next=shelf.stepInFamily(p.family,l,dir);
            if(next!=null){
                useOption(l,new SoundOption(next.path,next.bank,next.program,next.name,next.packLabel),next.packKey,"sfBtn");
                toneButton.announceForAccessibility(next.name);
            }
        } else if(l.sfPath.isEmpty()){
            int count=NativeAudioEngine.BUILTIN_NAMES.length;
            useBuiltIn(l,(l.builtInInstrument+dir+count)%count);
            toneButton.announceForAccessibility(l.instrumentLabel());
        } else {
            indexed(()->families(l,""));
        }
    }
    private void useBuiltIn(ArrangementProject.Layer l,int i){
        useOption(l,new SoundOption(i,NativeAudioEngine.BUILTIN_NAMES[i]),"","sfBtn");
    }
    private void usePack(ArrangementProject.Layer l,SoundShelf.Pack p){
        useTone(l,p,p.tones.get(Math.max(0,p.position(l))),"sfBtn");
    }
    private void preview(SoundShelf.Tone t){
        previewSoundOption(new SoundOption(t.path,t.bank,t.program,t.name,""));
    }
    private void useTone(ArrangementProject.Layer l,SoundShelf.Pack p,SoundShelf.Tone t,String target){
        useOption(l,new SoundOption(t.path,t.bank,t.program,t.name,p.label),p.key,target);
    }
    private void useOption(ArrangementProject.Layer l,SoundOption o,String id,String target){
        if(destroyed||activeLayer()!=l)return;
        if(!o.isBuiltIn&&!new File(o.sfPath).isFile()){reloadShelf();showMessage("Gói không còn trên máy");return;}
        boolean drum=l.drum();
        if(!o.matches(l)||!l.soundPackId.equals(id)){
            applySoundOption(l,o);l.soundPackId=id;
            resetNextTechniques();updateKeys();
            if(drum!=l.drum() || soundControls==null || !soundControls.isShown()){
                focusAfter=target;refreshUi();
            }else{
                updateStrip(l);
                if(activeSummary!=null)activeSummary.setText(layerText(l,activeLayerIndex,true));
                undoBtn.setEnabled(true);undoBtn.setAlpha(1);redoBtn.setEnabled(false);redoBtn.setAlpha(.45f);
                saveSoon();
                if(!target.equals(lastFocus))restore(anchors.get(target));
            }
        }
        previewSoundOption(o);
    }


    void chooseDownloaded(String family){
        indexed(()->{
            currentTab=TAB_LAYERS;
            refreshUi();
            packs(activeLayer(),shelf.groups.containsKey(family)?family:null,"");
        });
    }
    void withShelf(java.util.function.Consumer<SoundShelf> job){indexed(()->job.accept(shelf));}

    private void applySoundOption(ArrangementProject.Layer layer, SoundOption opt) {
        pushUndo();
        if (!opt.sfPath.equals(layer.sfPath)){
            // Preserve per-note articulations when changing banks. Old projects did not store the source.
            if(!layer.sfPath.isEmpty()){
                for(ArrangementProject.NoteEvent note:layer.notes)
                    if(note.sfTechPreset>=0 && note.techPath.isEmpty())note.techPath=layer.sfPath;
                if(layer.sfArtPizzPreset>=0 && layer.pizzPath.isEmpty())layer.pizzPath=layer.sfPath;
                if(layer.sfArtLegatoPreset>=0 && layer.legatoPath.isEmpty())layer.legatoPath=layer.sfPath;
            }
        }
        if (opt.isBuiltIn) {
            layer.sfPath = "";
            layer.sfDisplayName = "";
            layer.builtInInstrument = opt.builtInId;
        } else {
            layer.sfPath = opt.sfPath;
            layer.sfBank = opt.bank;
            layer.sfPreset = opt.preset;
            layer.sfDisplayName = opt.displayName;
            if (opt.bank == 128) layer.builtInInstrument = NativeAudioEngine.INST_DRUM_KIT;
            else layer.builtInInstrument = NativeAudioEngine.INST_GRAND_PIANO;
        }
    }

    private void previewSoundOption(SoundOption opt) {
        if (opt.isBuiltIn) {
            previewBuiltInNote(opt.builtInId);
        } else {
            File f = new File(opt.sfPath);
            int[] notes = opt.bank == 128 ? new int[]{36, 38, 42} : new int[]{60};
            soundFontStoreUi.previewPresetNotes(f, opt.bank, opt.preset, notes, opt.displayName);
        }
    }

    private void previewBuiltInNote(final int builtInId) {
        io.execute(() -> {
            long engine = 0L;
            try {
                NativeAudioEngine.requireLoaded(host);
                int sr = 44100;
                int frames = sr / 2;
                engine = NativeAudioEngine.createEngine(sr);
                int note = (builtInId == NativeAudioEngine.INST_DRUM_KIT
                        || builtInId == NativeAudioEngine.INST_DRUM_808
                        || builtInId == NativeAudioEngine.INST_DRUM_909
                        || builtInId == NativeAudioEngine.INST_DRUM_LOFI
                        || builtInId == NativeAudioEngine.INST_DRUM_TRAP) ? 36 : 60;
                NativeAudioEngine.scheduleBuiltInVoice(engine, 0L, frames, note, 100, builtInId, 0.9f, 0.0f, 0.0);
                NativeAudioEngine.prepareTimeline(engine);
                short[] pcm = new short[frames * 2];
                NativeAudioEngine.renderChunk(engine, 0L, frames, pcm);
                android.media.AudioTrack track = new android.media.AudioTrack.Builder()
                        .setAudioAttributes(new android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .setAudioFormat(new android.media.AudioFormat.Builder()
                                .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sr)
                                .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO)
                                .build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                        .build();
                track.write(pcm, 0, pcm.length);
                track.play();
                ui.postDelayed(() -> {
                    try { track.stop(); } catch (Throwable ignored) {}
                    try { track.release(); } catch (Throwable ignored) {}
                }, 650L);
            } catch (Throwable ignored) {
            } finally {
                if (engine != 0L) NativeAudioEngine.destroyEngine(engine);
            }
        });
    }

    private void showSoundPickerForLayer(final ArrangementProject.Layer layer) {
        String preset2Info = layer.hasSecondSoundFont()
                ? ("Tiếng kép 2: " + layer.sfDisplayName2 + " (Trộn " + Math.round(layer.sfLayer2Mix * 100) + "%)")
                : "Thêm tiếng thứ 2 phát chồng...";
        String legInfo = "Tiếng Legato: " + (layer.sfArtLegatoPreset >= 0 ? layer.sfArtLegatoName : "Mặc định");
        String pizzInfo = "Tiếng Staccato / Pizzicato: " + (layer.sfArtPizzPreset >= 0 ? layer.sfArtPizzName : "Mặc định");
        String[] opts = {
                "Chọn tiếng chính (SoundFont / Yêu thích)...",
                preset2Info,
                "Độ trộn tiếng thứ 2 (" + Math.round(layer.sfLayer2Mix * 100) + "%)",
                "Tắt tiếng thứ 2 (chỉ phát 1 tiếng chính)",
                "Chuyển sang tiếng có sẵn",
                legInfo,
                pizzInfo
        };
        ap.showCardListDialog(host, "Âm sắc của " + layer.name, opts, (d, which) -> {
            if (which == 0) {
                soundFontStoreUi.openPresetPicker(callback(layer));
            } else if (which == 1) {
                soundFontStoreUi.openPresetPicker(new SoundFontStoreUi.PresetPickedCallback() {
                    @Override
                    public void onPicked(String sfPath, int bank, int preset, String displayName) {
                        pushUndo();
                        layer.sfPath2 = sfPath;
                        layer.sfBank2 = bank;
                        layer.sfPreset2 = preset;
                        layer.sfDisplayName2 = displayName;
                        refreshUi();
                        showMessage("Đã ghép tiếng kép: " + layer.instrumentLabel());
                    }

                    @Override
                    public void onCleared() {
                        pushUndo();
                        layer.sfPath2 = "";
                        layer.sfDisplayName2 = "";
                        refreshUi();
                    }
                });
            } else if (which == 2) {
                final float[] mixes = {0.20f, 0.35f, 0.50f, 0.70f, 0.90f};
                String[] mLabels = {"20% (Nền nhẹ)", "35% (Hòa quyện)", "50% (Cân bằng 1:1)", "70% (Nổi tiếng 2)", "90% (Mạnh tiếng 2)"};
                ap.showCardListDialog(host, "Độ trộn tiếng thứ 2", mLabels, (d2, i) -> {
                    pushUndo();
                    layer.sfLayer2Mix = mixes[i];
                    refreshUi();
                });
            } else if (which == 3) {
                pushUndo();
                layer.sfPath2 = "";
                layer.sfDisplayName2 = "";
                refreshUi();
            } else if (which == 4) {
                ap.showCardListDialog(host, "Chọn tiếng có sẵn", NativeAudioEngine.BUILTIN_NAMES, (d2, inst) -> {
                    useBuiltIn(layer,inst);
                });
            } else if (which == 5) {
                soundFontStoreUi.openPresetPicker(new SoundFontStoreUi.PresetPickedCallback() {
                    @Override public void onPicked(String sfPath, int bank, int preset, String displayName) {
                        pushUndo(); layer.legatoPath=sfPath; layer.sfArtLegatoBank = bank; layer.sfArtLegatoPreset = preset; layer.sfArtLegatoName = displayName; refreshUi();
                        showMessage("Đã gắn tiếng Legato: " + displayName);
                    }
                    @Override public void onCleared() {
                        pushUndo(); layer.legatoPath=""; layer.sfArtLegatoBank = -1; layer.sfArtLegatoPreset = -1; layer.sfArtLegatoName = ""; refreshUi();
                    }
                });
            } else {
                soundFontStoreUi.openPresetPicker(new SoundFontStoreUi.PresetPickedCallback() {
                    @Override public void onPicked(String sfPath, int bank, int preset, String displayName) {
                        pushUndo(); layer.pizzPath=sfPath; layer.sfArtPizzBank = bank; layer.sfArtPizzPreset = preset; layer.sfArtPizzName = displayName; refreshUi();
                        showMessage("Đã gắn tiếng Staccato/Pizzicato: " + displayName);
                    }
                    @Override public void onCleared() {
                        pushUndo(); layer.pizzPath=""; layer.sfArtPizzBank = -1; layer.sfArtPizzPreset = -1; layer.sfArtPizzName = ""; refreshUi();
                    }
                });
            }
        });
    }

    private void showLayerSettingsDialog(final ArrangementProject.Layer layer) {
        String[] opts = {
                "Đổi tên lớp (" + layer.name + ")",
                "Âm lượng: " + Math.round(layer.volume * 100) + "%",
                "Vị trí stereo: " + formatPan(layer.pan),
                layer.muted ? "Bỏ tắt tiếng" : "Tắt tiếng lớp này",
                layer.solo ? "Tắt Solo" : "Nghe riêng lớp này",
                "Dịch giọng: " + layer.transpose + " nửa cung",
                "Sinh lớp bè hòa âm tự động từ lớp này...", "Hiệu ứng và tự động hóa"
        };
        ap.showCardListDialog(host, "Cài đặt lớp: " + layer.name, opts, (d, which) -> {
            if (which == 0) {
                promptText("Tên lớp nhạc cụ", layer.name, txt -> {
                    pushUndo();
                    layer.name = txt;
                    refreshUi();
                });
            } else if (which == 1) {
                final float[] vols = {0.25f, 0.50f, 0.75f, 1.0f, 1.25f, 1.50f};
                String[] labels = {"25%", "50%", "75%", "100% (Chuẩn)", "125%", "150%"};
                ap.showCardListDialog(host, "Âm lượng lớp", labels, (d2, i) -> {
                    pushUndo();
                    layer.volume = vols[i];
                    refreshUi();
                });
            } else if (which == 2) {
                final float[] pans = {-0.8f, -0.4f, 0.0f, 0.4f, 0.8f};
                String[] labels = {"Trái nhiều (-80%)", "Trái nhẹ (-40%)", "Chính giữa (0%)", "Phải nhẹ (+40%)", "Phải nhiều (+80%)"};
                ap.showCardListDialog(host, "Vị trí trái/phải (Pan)", labels, (d2, i) -> {
                    pushUndo();
                    layer.pan = pans[i];
                    refreshUi();
                });
            } else if (which == 3) {
                pushUndo();
                layer.muted = !layer.muted;
                refreshUi();
            } else if (which == 4) {
                pushUndo();
                layer.solo = !layer.solo;
                refreshUi();
            } else if (which == 5) {
                promptNumber("Dịch giọng (-24 đến +24 nửa cung)", layer.transpose, -24, 24, val -> {
                    pushUndo();
                    layer.transpose = val;
                    refreshUi();
                });
            } else if(which==7){effects(layer);} else {
                showAutoHarmonyDialog();
            }
        });
    }

    private void showAutoHarmonyDialog() {
        final ArrangementProject.Layer source = activeLayer();
        String[] modes = {
                "Bè quãng 3 trên (Song ca tươi sáng)",
                "Bè quãng 3 dưới (Ấm áp)",
                "Bè quãng 6 trên (Trữ tình / Bolero)",
                "Bè Dàn dây nền (Strings Pad giữ ô)"
        };
        ap.showCardListDialog(host, "Sinh bè từ " + source.name + " (" + project.scaleLabel() + ")", modes, (d, mode) -> {
            pushUndo();
            ArrangementProject.Layer harm = project.createAutoHarmonyLayer(source, mode);
            project.layers.add(harm);
            activeLayerIndex = project.layers.size() - 1;
            currentTab = TAB_LAYERS;
            refreshUi();
            showMessage("Đã tạo lớp " + harm.name + " (" + harm.notes.size() + " nốt).");
        });
    }

    // ---- Note Entry (Scale Lock Aware) ----

    private void showNoteEntryChooser() {
        String[] opts = {
                "Bàn phím nốt theo Khóa âm giai (" + project.scaleLabel() + ")",
                "Nhập nhanh chuỗi nốt / hợp âm bằng chữ (C4 E4 G4...)"
        };
        ap.showCardListDialog(host, "Ghi nốt vào Ô " + (currentBar + 1), opts, (d, which) -> {
            if (which == 0) showKeyboardEntryDialog();
            else showQuickNoteInputDialog();
        });
    }

    private final java.util.IdentityHashMap<Object,View> anchors=new java.util.IdentityHashMap<>();
    private Object focusAfter,lastFocus;
    private void anchor(Object key,View v){
        anchors.put(key,v); v.setTag(key);
    }
    void focused(Object key){lastFocus=key;}
    private double grid=.25;
    private int nextArt, nextVelocity=96, nextVib, nextTrem, nextRate=6;
    private double nextBendSemis = 0.0;
    private int nextBendShape = 0;
    private boolean nextSlideFromPrev = false;
    private int nextSfTechBank = -1, nextSfTechPreset = -1;
    private String nextSfTechName = "";
    private String nextTechLabel = "Bình thường";
    private static final String[] BEND_SHAPE_NAMES = {"Thẳng (Linear)", "Luyến cuối (End-bend)", "Luyến đầu (Start-bend)", "Nhấn võng (V-bend)"};
    private boolean namesABC, chordMode, autoPreview=true;
    private AlertDialog keysDialog;
    private LinearLayout keys;
    private Button durationButton, positionButton, modeButton, expressionButton;
    private final java.util.ArrayDeque<Double> entryPositions=new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<ArrangementProject.NoteEvent> entries=new java.util.ArrayDeque<>();
    private final java.util.ArrayList<java.util.List<ArrangementProject.NoteEvent>> copiedLayers=new java.util.ArrayList<>();
    private String pitch(int m,boolean drum){
        return drum?ArrangementProject.drumName(m):namesABC?ArrangementProject.midiToName(m):ArrangementProject.solfege(m);
    }
    private void restore(View view){
        if(view==null)return;
        view.post(()->{
            if(!destroyed && view.isShown() && view.hasWindowFocus()){
                view.requestRectangleOnScreen(new android.graphics.Rect(0,0,view.getWidth(),view.getHeight()));
                view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,null);
            }
        });
    }
    private void barActions(View v){
        anchor("bar",v);
        v.setClickable(true);
        v.setOnClickListener(x->showJumpBarDialog());
        new Actions(v,1,this).add("Nghe ô",this::playBar).add("Ô trước",()->moveBar(-1)).add("Ô sau",()->moveBar(1))
            .add("Phát từ đây",()->startPlayback(currentBar*(double)project.beatsPerBar,-1,false))
            .add("Chọn điểm A",()->markLoop(true)).add("Chọn điểm B",()->markLoop(false))
            .add("Sao chép ô này",()->{barClipboard=ArrangementProject.copyBarRange(activeLayer(),currentBar,currentBar,project.beatsPerBar);barClipboardCount=1;showMessage("Đã chép một ô");})
            .add("Dán chồng",()->{if(barClipboard.isEmpty()){showMessage("Chưa chép nốt");return;}pushUndo();ArrangementProject.pasteBarRange(activeLayer(),barClipboard,currentBar,project.beatsPerBar,false);refreshUi();})
            .add("Đặt tên đoạn",this::showSetSectionDialog);
    }
    private void playBar(){startPlayback(currentBar*(double)project.beatsPerBar,(currentBar+1.)*project.beatsPerBar,false);}
    private void markLoop(boolean a){
        if(!a&&(loopStartBar<0||currentBar<loopStartBar)){showMessage("Chọn A trước ô này");return;}
        pushUndo();
        if(a){loopStartBar=currentBar;loopEndBar=-1;}else loopEndBar=currentBar;
        project.loopA=loopStartBar;project.loopB=loopEndBar;refreshUi();
        showMessage((a?"A, ô ":"B, ô ")+(currentBar+1));
    }
    private void edit(ArrangementProject.Layer l,ArrangementProject.NoteEvent n,Runnable change){
        if(!l.notes.contains(n))return;
        int oldIndex=l.notes.indexOf(n),oldBar=currentBar;
        pushUndo();change.run();l.sortNotes();
        currentBar=(int)Math.floor((n.startBeat+1e-7)/project.beatsPerBar);
        View row=anchors.get(n);
        if(oldBar==currentBar&&row instanceof TextView&&oldIndex==l.notes.indexOf(n)){
            noteRow((TextView)row,l,n);undoBtn.setEnabled(true);undoBtn.setAlpha(1);redoBtn.setEnabled(false);redoBtn.setAlpha(.45f);saveSoon();
        }else{focusAfter=n;refreshUi();}
        if(autoPreview&&n.audio.isEmpty())renderer.audition(project,l,n);
    }
    private void nudge(ArrangementProject.Layer l,ArrangementProject.NoteEvent n,int field,int dir){
        double delta=grid*project.quarter()*dir;
        if(field==1 && dir<0 && n.startBeat==0){showMessage("Đã ở đầu bài");return;}
        edit(l,n,()->{
            if(field==0)n.midi=ArrangementProject.clamp(n.midi+dir,0,127);
            else if(field==1)n.startBeat=Math.max(0,n.startBeat+delta);
            else if(field==2)n.durationBeats=Math.max(project.quarter()/16,n.durationBeats+delta);
            else n.velocity=ArrangementProject.clamp(n.velocity+dir*5,1,127);
        });
        if (field==0) showMessage(pitch(n.midi,l.drum()));
        if (field==1) showMessage("Ô "+(currentBar+1)+", phách "+number(n.startBeat%project.beatsPerBar+1));
        if (field==2) showMessage(project.rhythm(n.durationBeats));
        if (field==3) showMessage("Lực "+n.velocity);
    }
    private void erase(ArrangementProject.Layer l,ArrangementProject.NoteEvent n){
        java.util.List<ArrangementProject.NoteEvent> list=project.notesInBar(l,currentBar);
        int i=list.indexOf(n);if(i<0)return;pushUndo();l.notes.remove(n);list.remove(i);
        focusAfter=list.isEmpty()?"bar":list.get(Math.min(i,list.size()-1));refreshUi();
    }
    private void noteRow(TextView row,ArrangementProject.Layer l,ArrangementProject.NoteEvent n){
        boolean clip=!n.audio.isEmpty();
        String value=clip?"Đoạn âm thanh":pitch(n.midi,l.drum());
        row.setText(value+", "+project.rhythm(n.durationBeats)+", phách "+number(n.startBeat%project.beatsPerBar+1)
            +", lực "+n.velocity
            +(n.sfTechPreset>=0&&!n.sfTechName.isEmpty()&&(n.techPath.isEmpty()||n.techPath.equals(l.sfPath))?", kỹ thuật "+n.sfTechName:"")
            +(n.art==0?"":", "+ArrangementProject.ART[n.art])
            +(n.slideFromPrev?", vuốt nối":"")
            +(n.bendShape>0?", "+BEND_SHAPE_NAMES[n.bendShape]:"")
            +(n.vibrato==0?"":", rung "+n.vibrato)+(n.tremolo==0?"":", tremolo "+n.tremolo));
        anchor(n,row);
        row.setOnClickListener(v->noteMenu(l,n));
        Actions a=new Actions(row,clip?3:2,this);
        if(!clip)a.steps("Cao hơn nửa cung",()->nudge(l,n,0,1),"Thấp hơn nửa cung",()->nudge(l,n,0,-1)).range(n.midi,127);
        a.add("Sang trái",()->nudge(l,n,1,-1)).add("Sang phải",()->nudge(l,n,1,1))
            .add("Ngắn hơn",()->nudge(l,n,2,-1)).add("Dài hơn",()->nudge(l,n,2,1));
        if(clip)a.add("Tách đoạn",()->split(l,n));
    }
    private String number(double v){return new java.text.DecimalFormat("0.###").format(v);}
    private void duplicate(ArrangementProject.Layer l,ArrangementProject.NoteEvent n){
        pushUndo();ArrangementProject.NoteEvent copy=n.at(n.startBeat+n.durationBeats);l.notes.add(copy);l.sortNotes();
        currentBar=(int)(copy.startBeat/project.beatsPerBar);focusAfter=copy;refreshUi();
    }
    private void split(ArrangementProject.Layer l,ArrangementProject.NoteEvent n){
        int max=(int)(n.durationBeats*16)-1;
        if(max<1){showMessage("Đoạn quá ngắn");return;}
        promptNumber("Tách sau bao nhiêu phần mười sáu phách",Math.max(1,max/2),1,max,k->edit(l,n,()->{
            double length=k/16.;ArrangementProject.NoteEvent b=n.at(n.startBeat+length);
            b.trim+=project.seconds(b.startBeat)-project.seconds(n.startBeat);
            b.durationBeats-=length;n.durationBeats=length;l.notes.add(b);
        }));
    }
    private interface Length {void set(double length);}
    private void lengthMenu(Length on){
        String[] list=java.util.Arrays.copyOf(ArrangementProject.RHYTHM,ArrangementProject.VALUES.length+1);
        list[list.length-1]="Tùy chỉnh theo phần mười sáu phách";
        choose("Trường độ",list,k->{
            if(k==list.length-1)promptNumber("Số phần mười sáu phách",16,1,4096,x->on.set(x/16.));
            else on.set(project.quarter()*ArrangementProject.VALUES[k]);
        });
    }
    private void choose(String title,String[] options,IntCallback pick){
        ap.showCardListDialog(host,title,options,(d,i)->pick.onValue(i));
    }
    private String activeTechLabel() {
        if (nextSfTechPreset >= 0 && !nextSfTechName.isEmpty()) return nextSfTechName;
        if (nextTechLabel != null && !nextTechLabel.isEmpty() && !"Bình thường".equals(nextTechLabel)) return nextTechLabel;
        if (nextVib>0 || nextTrem>0) return (nextVib>0?"Rung "+nextVib:"")+(nextTrem>0?" Tremolo "+nextTrem+"%":"");
        if (nextSlideFromPrev) return "Vuốt nối nốt (Portamento)";
        if (nextArt != 0) return ArrangementProject.ART[nextArt];
        return "Bình thường";
    }

    private void resetNextTechniques() {
        nextArt = 0; nextVib = 0; nextTrem = 0; nextRate = 6;
        nextBendSemis = 0.0; nextBendShape = 0; nextSlideFromPrev = false;
        nextSfTechBank = -1; nextSfTechPreset = -1; nextSfTechName = "";
        nextTechLabel = "Bình thường";
    }

    private void applyTechniqueToNote(ArrangementProject.NoteEvent n, InstrumentTechniques.Technique t) {
        n.techPath="";
        if (t == null) {
            n.art = 0; n.vibrato = 0; n.tremolo = 0; n.rate = 6;
            n.bendSemis = 0.0; n.bendShape = 0; n.slideFromPrev = false;
            n.sfTechBank = -1; n.sfTechPreset = -1; n.sfTechName = "";
            return;
        }
        if (t.isPresetSwitch) {
            n.sfTechBank = t.sfBank; n.sfTechPreset = t.sfPreset; n.sfTechName = t.sfName;
            n.art = 0; n.vibrato = 0; n.tremolo = 0; n.bendSemis = 0.0; n.bendShape = 0; n.slideFromPrev = false;
        } else {
            n.sfTechBank = -1; n.sfTechPreset = -1; n.sfTechName = "";
            n.art = t.art; n.vibrato = t.vibrato; n.tremolo = t.tremolo; n.rate = t.rate;
            n.bendSemis = t.bendSemis; n.bendShape = t.bendShape; n.slideFromPrev = t.slideFromPrev;
        }
    }

    private void showPresetTechniquePicker(final ArrangementProject.Layer layer,
                                           final List<InstrumentTechniques.Technique> presetTechs) {
        String[] labels = new String[presetTechs.size() + 1];
        labels[0] = "Đặt lại kỹ thuật nốt về tiếng gốc";
        for (int i = 0; i < presetTechs.size(); i++) labels[i + 1] = presetTechs.get(i).label;
        ap.showCardListDialog(host, "Kỹ thuật của " + layer.instrumentLabel(), labels, (d, which) -> {
            final InstrumentTechniques.Technique chosen = (which == 0) ? null : presetTechs.get(which - 1);
            if (chosen == null) {
                nextSfTechBank = -1; nextSfTechPreset = -1; nextSfTechName = "";
                if (nextTechLabel.startsWith("Preset:")) nextTechLabel = "Bình thường";
                updateKeys();
                refreshUi();
                showMessage("Đã đặt lại về tiếng gốc của lớp.");
                return;
            }
            String[] scopes = {
                    "Đổi tiếng mặc định của lớp sang kỹ thuật này",
                    "Dùng cho nốt sắp nhập",
                    "Áp dụng cho tất cả nốt trong Ô " + (currentBar + 1)
            };
            ap.showCardListDialog(host, chosen.label, scopes, (d2, scope) -> {
                if (scope == 0) {
                    pushUndo();resetNextTechniques();
                    layer.sfBank = chosen.sfBank;
                    layer.sfPreset = chosen.sfPreset;
                    layer.sfDisplayName = chosen.sfName;
                    showMessage("Đã chuyển lớp sang: " + chosen.sfName);
                } else if (scope == 1) {
                    nextSfTechBank = chosen.sfBank; nextSfTechPreset = chosen.sfPreset; nextSfTechName = chosen.sfName;
                    nextTechLabel = chosen.shortTitle();
                    showMessage("Đã chọn kỹ thuật tiếng: " + chosen.sfName);
                } else {
                    pushUndo();
                    List<ArrangementProject.NoteEvent> barNotes = project.notesInBar(layer, currentBar);
                    for (ArrangementProject.NoteEvent n : barNotes) {
                        if (n.audio.isEmpty()) applyTechniqueToNote(n, chosen);
                    }
                    showMessage("Đã áp dụng " + chosen.sfName + " cho " + barNotes.size() + " nốt trong Ô " + (currentBar + 1));
                }
                updateKeys();
                refreshUi();
            });
        });
    }

    private void showEngineTechniquePicker(final ArrangementProject.Layer layer,
                                           final ArrangementProject.NoteEvent targetNote,
                                           final List<InstrumentTechniques.Technique> engineTechs) {
        String[] labels = new String[engineTechs.size() + 1];
        labels[0] = "Bình thường";
        for (int i = 0; i < engineTechs.size(); i++) labels[i + 1] = engineTechs.get(i).label;
        ap.showCardListDialog(host, "Kỹ thuật diễn tấu · " + layer.instrumentLabel(), labels, (d, which) -> {
            final InstrumentTechniques.Technique chosen = (which == 0) ? null : engineTechs.get(which - 1);
            if (targetNote != null) {
                edit(layer, targetNote, () -> applyTechniqueToNote(targetNote, chosen));
                return;
            }
            String[] scopes = {"Dùng cho nốt sắp nhập", "Áp dụng cho tất cả nốt trong Ô " + (currentBar + 1)};
            ap.showCardListDialog(host, chosen == null ? "Đặt lại mặc định" : chosen.label, scopes, (d2, scope) -> {
                if (chosen == null) {
                    resetNextTechniques();
                } else {
                    nextSfTechBank = -1; nextSfTechPreset = -1; nextSfTechName = "";
                    nextArt = chosen.art; nextVib = chosen.vibrato; nextTrem = chosen.tremolo; nextRate = chosen.rate;
                    nextBendSemis = chosen.bendSemis; nextBendShape = chosen.bendShape; nextSlideFromPrev = chosen.slideFromPrev;
                    nextTechLabel = chosen.label;
                }
                if (scope == 1) {
                    pushUndo();
                    List<ArrangementProject.NoteEvent> barNotes = project.notesInBar(layer, currentBar);
                    for (ArrangementProject.NoteEvent n : barNotes) {
                        if (n.audio.isEmpty()) applyTechniqueToNote(n, chosen);
                    }
                    showMessage("Đã áp dụng cho " + barNotes.size() + " nốt trong Ô " + (currentBar + 1));
                } else {
                    showMessage("Đã chọn: " + activeTechLabel());
                }
                updateKeys();
                refreshUi();
            });
        });
    }

    private void expression(ArrangementProject.Layer l,ArrangementProject.NoteEvent n){
        boolean entry=n==null;
        ArrangementProject.Layer targetLayer = l != null ? l : activeLayer();
        int art=entry?nextArt:n.art,vib=entry?nextVib:n.vibrato,trem=entry?nextTrem:n.tremolo,rate=entry?nextRate:n.rate;
        int bs=entry?nextBendShape:n.bendShape;
        boolean sl=entry?nextSlideFromPrev:n.slideFromPrev;
        choose("Diễn tấu",new String[]{
                "Chọn nhanh kỹ thuật theo nhạc cụ...",
                ArrangementProject.ART[art],
                "Rung cao độ "+vib+" xu",
                "Tremolo "+trem+"%",
                "Tốc độ "+rate+" lần mỗi giây",
                "Dáng luyến: "+BEND_SHAPE_NAMES[bs],
                "Vuốt nối nốt trước: "+(sl?"Bật":"Tắt"),
                "Đặt lại"
        },sel->{
            if(sel==0){quickTech(targetLayer,n);return;}
            final int k=sel-1;
            IntCallback cb=x->{
                if(entry){
                    if(k==0){nextArt=x;nextTechLabel=ArrangementProject.ART[x];}
                    if(k==1)nextVib=x;if(k==2)nextTrem=x;if(k==3)nextRate=x;
                    if(k==4)nextBendShape=x;
                    if(k==5)nextSlideFromPrev=(x==1);
                    if(k==6)resetNextTechniques();
                    updateKeys();
                }else edit(targetLayer,n,()->{
                    if(k==0)n.art=x;if(k==1)n.vibrato=x;if(k==2)n.tremolo=x;if(k==3)n.rate=x;
                    if(k==4)n.bendShape=x;
                    if(k==5)n.slideFromPrev=(x==1);
                    if(k==6)applyTechniqueToNote(n,null);
                });
            };
            if(k==0)choose("Kiểu diễn tấu",ArrangementProject.ART,cb);
            else if(k==4)choose("Dáng luyến cao độ",BEND_SHAPE_NAMES,cb);
            else if(k==5)cb.onValue(sl?0:1);
            else if(k==6)cb.onValue(0);
            else promptNumber(k==1?"Biên độ rung, 100 xu bằng một nửa cung":k==2?"Độ sâu tremolo, phần trăm":"Số lần mỗi giây",k==1?vib:k==2?trem:rate,k==3?1:0,k==3?18:100,cb);
        });
    }
    private void quickTech(ArrangementProject.Layer l, ArrangementProject.NoteEvent n){
        SoundShelf.Pack selected=shelf.current(l);
        if(selected!=null && selected.tones.size()>1){
            choose("Kỹ thuật",new String[]{"Trong gói","Diễn tấu"},i->{
                if(i==0)presetTechniques(l,n);else engineTech(l,n);
            });
        }else engineTech(l,n);
    }
    private void engineTech(ArrangementProject.Layer l, ArrangementProject.NoteEvent n){
        List<InstrumentTechniques.Technique> options=InstrumentTechniques.discoverEngineTechniques(l);
        if(options.isEmpty())expression(l,n);else showEngineTechniquePicker(l,n,options);
    }
    private void noteMenu(ArrangementProject.Layer l,ArrangementProject.NoteEvent n){
        boolean clip=!n.audio.isEmpty();
        choose(clip?"Đoạn âm thanh":pitch(n.midi,l.drum()),new String[]{clip?"Tách đoạn":"Diễn tấu và rung","Trường độ","Sang trái","Sang phải","Căn vào lưới","Nhân đôi",clip?"Cắt đầu đoạn":"Cao độ, lực và luyến","Mạnh hơn","Nhẹ hơn",clip?"Nghe đoạn":"Nghe nốt",clip?"Chỉnh lực":"Kỹ thuật nhanh","Xóa"},i->{
            if(i==0){if(clip)split(l,n);else expression(l,n);}
            if(i==1)lengthMenu(x->edit(l,n,()->n.durationBeats=x));
            if(i==2||i==3)nudge(l,n,1,i==2?-1:1);
            if(i==4)edit(l,n,()->n.startBeat=snap(n.startBeat));
            if(i==5)duplicate(l,n);
            if(i==6){
                if(clip)promptNumber("Bỏ qua phần đầu, mili giây",(int)(n.trim*1000),0,7200000,x->edit(l,n,()->n.trim=x*.001));
                else showEditNoteDialog(l,n,l.drum());
            }
            if(i==7||i==8)nudge(l,n,3,i==7?1:-1);
            if(i==9){if(clip)startPlayback(n.startBeat,n.startBeat+n.length(),false);else renderer.audition(project,l,n);}
            if(i==10){if(clip)promptNumber("Lực",n.velocity,1,127,x->edit(l,n,()->n.velocity=x));else quickTech(l,n);}
            if(i==11)erase(l,n);
        });
    }
    private double snap(double b){double g=grid*project.quarter();return Math.round(b/g)*g;}
    private void layerActions(TextView card,ArrangementProject.Layer l,int index){
        anchor(l,card);card.setSelected(index==activeLayerIndex);
        new Actions(card,4,this).add(l.muted?"Bỏ tắt tiếng":"Tắt tiếng",()->{pushUndo();l.muted=!l.muted;focusAfter=l;refreshUi();})
            .add(l.solo?"Tắt nghe riêng":"Nghe riêng",()->{pushUndo();l.solo=!l.solo;focusAfter=l;refreshUi();})
            .add("Chọn nhạc cụ",()->{activeLayerIndex=index;focusAfter="sfBtn";refreshUi();indexed(()->families(l,""));})
            .add("Bộ trộn",()->showLayerSettingsDialog(l))
            .add("Hiệu ứng",()->effects(l))
            .add("Sửa nốt",()->{activeLayerIndex=index;currentTab=TAB_BAR;focusAfter="bar";refreshUi();});
    }
    private void mix(ArrangementProject.Layer l,float volume,float pan){
        pushUndo();l.volume=Math.max(0,Math.min(1.5f,l.volume+volume));l.pan=Math.max(-1,Math.min(1,l.pan+pan));View mixer=anchors.get("mix");
        if(activeSummary!=null && mixer instanceof Button){
            activeSummary.setText(layerText(l,activeLayerIndex,true));
            ((Button)mixer).setText("Bộ trộn · "+Math.round(l.volume*100)+"% · "+formatPan(l.pan));
            undoBtn.setEnabled(true);undoBtn.setAlpha(1);redoBtn.setEnabled(false);redoBtn.setAlpha(.45f);saveSoon();
        }else{focusAfter=l;refreshUi();}
    }
    private void effects(ArrangementProject.Layer l){
        int n=l.fx.length;
        String[] labels=new String[n+4];
        labels[0]="Mẫu hiệu ứng";
        for(int i=0;i<n;i++)labels[i+1]=ArrangementProject.EFFECT[i]+" "+l.fx[i]+(i<3?" dB":"%");
        labels[n+1]="Đặt mức từ ô "+(currentBar+1);
        labels[n+2]="Xóa mốc tại ô này";labels[n+3]="Đặt lại hiệu ứng";
        choose("Hiệu ứng "+l.name,labels,i->{
            if(i==0){
                ap.showCardListDialog(host,"Chọn mẫu hiệu ứng nhanh",StudioPresets.FX_NAMES,(d,pIdx)->{
                    pushUndo();StudioPresets.applyFxPreset(l,pIdx);focusAfter=l;refreshUi();
                    showMessage("Đã áp dụng mẫu: "+StudioPresets.FX_NAMES[pIdx]);
                });
            } else if(i<=n){
                int idx=i-1;
                promptNumber(labels[i],l.fx[idx],idx<3?-12:0,idx<3?12:100,x->{pushUndo();l.fx[idx]=x;focusAfter=l;refreshUi();});
            } else if(i==n+1)promptNumber("Âm lượng tương đối, phần trăm",100,0,150,g->
                promptNumber("Vị trí cộng thêm, trái âm, phải dương",0,-100,100,p->
                promptNumber("Mức vang và vọng, phần trăm",100,0,100,w->{pushUndo();l.automation.put(currentBar,new int[]{g,p,w});refreshUi();})));
            else{pushUndo();if(i==n+2)l.automation.remove(currentBar);else java.util.Arrays.fill(l.fx,0);refreshUi();}
        });
    }
    private Button key(LinearLayout group,String label,Runnable task){
        Button b=new Button(host);ap.button(b,false);b.setText(label);b.setOnClickListener(v->task.run());group.addView(b);return b;
    }
    private void showKeyboardEntryDialog(){
        if(keysDialog!=null&&keysDialog.isShowing())return;
        entryPositions.clear();entries.clear();
        if((int)(cursorBeat/project.beatsPerBar)!=currentBar)cursorBeat=currentBar*(double)project.beatsPerBar;
        ScrollView scroll=new ScrollView(host);
        LinearLayout box=ap.dialogContainer();scroll.addView(box);
        LinearLayout modeRow=new LinearLayout(host);modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeButton=new Button(host);ap.button(modeButton,false);modeButton.setOnClickListener(v->{recordKeyboardToLayer=!recordKeyboardToLayer;updateKeys();});
        modeRow.addView(modeButton,weightLp(0,4));
        Button chord=new Button(host);ap.button(chord,false);chord.setOnClickListener(v->{if(chordMode)shift(stepDuration);chordMode=!chordMode;updateKeys();});
        chordButton=chord;modeRow.addView(chord,weightLp(4,0));
        addCardWithMargin(box,modeRow,6);

        positionButton=key(box,"Vị trí",()->{cursorBeat=currentBar*(double)project.beatsPerBar;updateKeys();});
        new Actions(positionButton,5)
            .steps("Tiến một bước",()->shift(stepDuration),"Lùi một bước",()->shift(-stepDuration))
            .range((int)Math.round(cursorBeat*4), 512)
            .add("Đầu ô trước",()->shift(-project.beatsPerBar-cursorBeat%project.beatsPerBar))
            .add("Đầu ô sau",()->shift(project.beatsPerBar-cursorBeat%project.beatsPerBar))
            .add("Sau nốt cuối trong ô",()->{
                double end=currentBar*(double)project.beatsPerBar;
                for(ArrangementProject.NoteEvent n:project.notesInBar(activeLayer(),currentBar))
                    end=Math.max(end,n.startBeat+n.durationBeats);
                shift(end-cursorBeat);
            });

        durationButton=key(box,"Trường độ",()->lengthMenu(x->{stepDuration=x;updateKeys();}));
        int kdIdx=0;
        for(int ki=0;ki<ArrangementProject.VALUES.length;ki++){
            if(Math.abs(stepDuration/project.quarter()-ArrangementProject.VALUES[ki])<0.01){kdIdx=ki;break;}
        }
        new Actions(durationButton,6)
            .steps("Dài hơn",()->duration(1),"Ngắn hơn",()->duration(-1))
            .range(kdIdx,ArrangementProject.VALUES.length-1)
            .add("Chấm dôi",()->{stepDuration=Math.min(64,stepDuration*1.5);updateKeys();});

        expressionButton=key(box,"Diễn tấu",()->expression(null,null));
        Actions expAct = new Actions(expressionButton,7).add("Lực đánh",()->promptNumber("Lực đánh",nextVelocity,1,127,x->{nextVelocity=x;updateKeys();}));
        final List<InstrumentTechniques.Technique> kbTechs = InstrumentTechniques.discoverEngineTechniques(activeLayer());
        if (!kbTechs.isEmpty()) {
            expAct.add("Kỹ thuật theo nhạc cụ", () -> showEngineTechniquePicker(activeLayer(), null, kbTechs));
        }
        expAct.add("Vuốt nối nốt trước", () -> { nextSlideFromPrev = !nextSlideFromPrev; updateKeys(); })
            .add("Gảy dây",()->{nextArt=1;updateKeys();}).add("Ngân dài",()->{nextArt=2;updateKeys();})
            .add("Bật hoặc tắt rung",()->{nextVib=nextVib==0?35:0;updateKeys();})
            .add("Bật hoặc tắt tremolo",()->{nextTrem=nextTrem==0?45:0;updateKeys();})
            .add("Bình thường",()->{resetNextTechniques();updateKeys();});

        Button oct=key(box,"Quãng tám "+currentOctave,()->promptNumber("Quãng tám",currentOctave,0,8,x->{currentOctave=x;fillKeys();}));
        octaveButton=oct;
        new Actions(oct,8).steps("Tăng quãng tám",()->octave(1),"Giảm quãng tám",()->octave(-1)).range(currentOctave,8);

        keys=new LinearLayout(host);keys.setOrientation(LinearLayout.VERTICAL);box.addView(keys);

        LinearLayout kbAct1=new LinearLayout(host);kbAct1.setOrientation(LinearLayout.HORIZONTAL);
        Button restBtn=new Button(host);ap.button(restBtn,false);restBtn.setText("Nghỉ 1 bước");restBtn.setOnClickListener(v->shift(stepDuration));
        kbAct1.addView(restBtn,weightLp(0,4));
        Button eraseBtn=new Button(host);ap.button(eraseBtn,false);eraseBtn.setText("Xóa nốt vừa nhập");eraseBtn.setOnClickListener(v->eraseEntry());
        kbAct1.addView(eraseBtn,weightLp(4,0));
        addCardWithMargin(box,kbAct1,6);

        LinearLayout kbAct2=new LinearLayout(host);kbAct2.setOrientation(LinearLayout.HORIZONTAL);
        Button listenBarBtn=new Button(host);ap.button(listenBarBtn,false);listenBarBtn.setText("Nghe ô");listenBarBtn.setOnClickListener(v->playBar());
        kbAct2.addView(listenBarBtn,weightLp(0,4));
        Button stopBtn=new Button(host);ap.button(stopBtn,false);stopBtn.setText("Dừng");stopBtn.setOnClickListener(v->renderer.stop());
        kbAct2.addView(stopBtn,weightLp(4,0));
        addCardWithMargin(box,kbAct2,6);
        fillKeys();
        keysDialog=ap.showStyled(ap.dialogBuilder(host,activeLayer().name).setView(scroll).setNegativeButton("Xong",null));
        keysDialog.setOnDismissListener(d->{keysDialog=null;keys=null;entries.clear();entryPositions.clear();refreshUi();});
    }
    private Button chordButton,octaveButton;
    private void octave(int d){currentOctave=ArrangementProject.clamp(currentOctave+d,0,8);fillKeys();}
    private void duration(int dir){
        double val=stepDuration/project.quarter(),best=dir>0?8:.0625;
        for(double d:ArrangementProject.VALUES)if(dir>0?d>val+.0001&&d<best:d<val-.0001&&d>best)best=d;
        stepDuration=best*project.quarter();updateKeys();
    }
    private void shift(double by){
        cursorBeat=Math.max(0,cursorBeat+by);currentBar=(int)((cursorBeat+.000001)/project.beatsPerBar);updateKeys();
    }
    private void updateKeys(){
        View art=anchors.get("art");
        if(art instanceof Button)((Button)art).setText("Diễn tấu · "+activeTechLabel());
        if(keys==null)return;
        modeButton.setText(recordKeyboardToLayer?"Chế độ nhập nốt":"Chỉ nghe thử");
        positionButton.setText("Ô "+(currentBar+1)+", phách "+number(cursorBeat%project.beatsPerBar+1));
        durationButton.setText("Trường độ "+project.rhythm(stepDuration));
        expressionButton.setText("Diễn tấu: "+activeTechLabel()+" · lực "+nextVelocity);
        chordButton.setText(chordMode?"Kết thúc hợp âm, sang bước sau":"Bắt đầu hợp âm");
        octaveButton.setText("Quãng tám "+currentOctave);
    }
    private void fillKeys(){
        if(keys==null)return;keys.removeAllViews();updateKeys();
        boolean drum=activeLayer().drum();
        int[] kit={36,38,42,46,49,45,43,39,51,44,47,50};
        for(int i=0;i<(drum?kit.length:13);i++){
            final int m=drum?kit[i]:(currentOctave+1)*12+i;
            if(!drum&&project.scaleType>0&&!project.isMidiInScale(m))continue;
            Button button=key(keys,pitch(m,drum),()->enter(m,stepDuration,recordKeyboardToLayer));
            new Actions(button,9).add("Nhập móc đơn",()->enter(m,.5*project.quarter(),true))
                .add("Nhập móc kép",()->enter(m,.25*project.quarter(),true))
                .add("Nhập nốt đen",()->enter(m,project.quarter(),true))
                .add("Nhập nốt trắng",()->enter(m,2*project.quarter(),true))
                .add("Nhập chấm dôi",()->enter(m,1.5*stepDuration,true))
                .add("Chỉ nghe",()->enter(m,stepDuration,false)).add("Nghỉ một bước",()->shift(stepDuration))
                .add("Xóa nốt vừa nhập",this::eraseEntry);
        }
    }
    private ArrangementProject.NoteEvent fresh(double beat,double length,int m,int velocity){
        ArrangementProject.NoteEvent n=new ArrangementProject.NoteEvent(beat,length,m,velocity,nextBendSemis);
        n.art=nextArt;n.vibrato=nextVib;n.tremolo=nextTrem;n.rate=nextRate;
        n.bendShape=nextBendShape;n.slideFromPrev=nextSlideFromPrev;
        n.sfTechBank=nextSfTechBank;n.sfTechPreset=nextSfTechPreset;n.sfTechName=nextSfTechName;
        return n;
    }
    private void enter(int m,double len,boolean write){
        ArrangementProject.Layer l=activeLayer();
        ArrangementProject.NoteEvent n=fresh(cursorBeat,len,m,nextVelocity);
        renderer.audition(project,l,n);
        if(!write)return;
        pushUndo();entries.push(n);entryPositions.push(cursorBeat);l.notes.add(n);l.sortNotes();
        if(!chordMode)shift(len);
        saveSoon();
    }
    private void eraseEntry(){
        if(entries.isEmpty()){showMessage("Chưa nhập nốt");return;}
        pushUndo();activeLayer().notes.remove(entries.pop());cursorBeat=entryPositions.pop();shift(0);saveSoon();
    }
    private void options(){
        choose("Biên tập",new String[]{"Bước dịch "+project.rhythm(grid*project.quarter()),"Căn nhịp lớp đang chọn","Sao chép tất cả lớp","Dán tất cả lớp","Tốc độ từ ô này","Xóa mốc tốc độ","Nghe khi chỉnh nốt "+(autoPreview?"bật":"tắt"),"Đổi cách đọc tên nốt","Nghe riêng ô này"},i->{
            if(i==0)lengthMenu(x->grid=x/project.quarter());
            if(i==1)promptBarRange("Căn từ ô","Đến ô",(a,b)->promptNumber("Mức căn, phần trăm",100,1,100,p->{
                pushUndo();for(ArrangementProject.NoteEvent n:activeLayer().notes)if(n.startBeat>=(a-1)*project.beatsPerBar&&n.startBeat<b*project.beatsPerBar)n.startBeat+=(snap(n.startBeat)-n.startBeat)*p/100;
                activeLayer().sortNotes();refreshUi();
            }));
            if(i==2)promptBarRange("Chép từ ô","Đến ô",(a,b)->{copiedLayers.clear();for(ArrangementProject.Layer l:project.layers)copiedLayers.add(ArrangementProject.copyBarRange(l,a-1,b-1,project.beatsPerBar));showMessage("Đã chép "+copiedLayers.size()+" lớp");});
            if(i==3)pasteLayers();
            if(i==4)promptNumber("Tốc độ từ ô "+(currentBar+1),project.bpm,30,240,x->{pushUndo();project.tempos.put(currentBar,x);refreshUi();});
            if(i==5){pushUndo();project.tempos.remove(currentBar);refreshUi();}
            if(i==6){autoPreview=!autoPreview;getSharedPreferences("studio",0).edit().putBoolean("preview",autoPreview).apply();showMessage(autoPreview?"Đã bật":"Đã tắt");}
            if(i==7){namesABC=!namesABC;getSharedPreferences("studio",0).edit().putBoolean("abc",namesABC).apply();refreshUi();}
            if(i==8)playBar();
        });
    }
    private String transposeChords(String phrase){
        StringBuilder out=new StringBuilder();
        for(String chord:phrase.split(" ")){
            int[] notes=ArrangementPatterns.parseChord(chord);if(notes==null)continue;
            if(out.length()>0)out.append(" ");
            out.append(ArrangementProject.NOTE_NAMES[(notes[0]+project.scaleRoot)%12]).append(chord.substring(1));
        }
        return out.toString();
    }
    private boolean ready(){
        for(ArrangementProject.Layer l:project.layers)if(l.missing()){
            choose("Thiếu bộ tiếng của "+l.name,new String[]{"Chọn lại tiếng","Mở kho âm thanh"},i->{if(i==0)showSoundPickerForLayer(l);else soundFontStoreUi.openStoreHome();});
            return false;
        }
        return true;
    }
    private void loops(){
        choose("Mẫu nhạc",new String[]{"Bolero","Ballad","EDM","Hip-hop","Jazz","Valse","Lặp ô đang chọn của lớp"},i->{
            if(i==6){
                List<ArrangementProject.NoteEvent> clip=ArrangementProject.copyBarRange(activeLayer(),currentBar,currentBar,project.beatsPerBar);
                if(clip.isEmpty()){showMessage("Ô trống");return;}
                promptNumber("Số lần lặp",4,1,64,times->{pushUndo();for(int j=1;j<=times;j++)ArrangementProject.pasteBarRange(activeLayer(),clip,currentBar+j,project.beatsPerBar,false);refreshUi();});return;
            }
            if(project.beatsPerBar!=(i==5?3:4)||project.denominator!=4){showMessage(i==5?"Chọn nhịp 3/4 trước":"Chọn nhịp 4/4 trước");return;}
            String progression=transposeChords(new String[]{"Am Dm E7 Am","C G Am F","Am F C G","Am G F E7","Dm7 G7 Cmaj7 A7","C F G7 C"}[i]);
            ArrangementProject.Layer chords=new ArrangementProject.Layer("Đệm "+progression,new int[]{11,0,14,1,1,2}[i]);
            ArrangementProject.Layer bass=new ArrangementProject.Layer("Bass",i==2||i==3?13:4);
            ArrangementProject.Layer drum=new ArrangementProject.Layer("Trống",5);
            ArrangementPatterns.generateChordAndBass(progression,new int[]{5,0,16,12,11,9}[i],currentBar,project.beatsPerBar,chords,bass,true,true);
            ArrangementPatterns.generateDrumPattern(drum,new int[]{2,0,9,6,8,4}[i],currentBar,4,project.beatsPerBar,true,true);
            ArrangementProject draft=new ArrangementProject();draft.bpm=project.bpm;draft.beatsPerBar=project.beatsPerBar;
            draft.layers.add(chords);draft.layers.add(bass);draft.layers.add(drum);
            renderer.playArrangementAsync(draft,currentBar*(double)project.beatsPerBar,(currentBar+4.)*project.beatsPerBar,false,false,null);
            AlertDialog confirm=ap.showStyled(ap.dialogBuilder(host,"Thêm bốn ô "+progression+" vào ba lớp mới?")
                .setPositiveButton("Thêm",(d,w)->{pushUndo();project.layers.addAll(draft.layers);refreshUi();}).setNegativeButton("Hủy",null));
            confirm.setOnDismissListener(d->renderer.stop());
        });
    }
    private void importAudio(){
        pickInputJava("Chọn tệp âm thanh",uri->{
            if(uri==null)return;
            String id=project.uid;
            File out=new File(getFilesDir(),java.util.UUID.randomUUID()+".pcm");
            showMessage("Đang nhập âm thanh");
            io.execute(()->{
                try{
                    double seconds=AudioClips.decode(host,uri,out);
                    ui.post(()->{
                        if(destroyed||!id.equals(project.uid)){out.delete();return;}
                        pushUndo();
                        double start=currentBar*(double)project.beatsPerBar;
                        ArrangementProject.Layer l=new ArrangementProject.Layer(documentName(uri.toString()),0);
                        ArrangementProject.NoteEvent n=new ArrangementProject.NoteEvent(start,project.beatAt(project.seconds(start)+seconds)-start,60,100);
                        n.audio=out.getAbsolutePath();l.notes.add(n);project.layers.add(l);activeLayerIndex=project.layers.size()-1;
                        currentTab=TAB_BAR;focusAfter=n;refreshUi();
                    });
                }catch(Exception ex){ui.post(()->showMessage("Lỗi nhập âm thanh. "+ex.getMessage()));}
            });
        });
    }
    private void stems(){
        if(!ready())return;
        pickFolderJava(uri->{
            if(uri==null||uri.getPath()==null)return;
            ArrangementProject data=project.snapshot();
            io.execute(()->{
                int count=0;
                try{
                    for(ArrangementProject.Layer l:data.layers){
                        if(l.notes.isEmpty())continue;
                        File target=SharedFiles.reserve(new File(uri.getPath()),(++count)+" "+l.name.replaceAll("[^\\p{L}0-9 ._-]","_")+".wav");
                        if(!renderer.exportWav(data,l,target)){target.delete();throw new IOException(l.name);}
                    }
                    final int total=count;ui.post(()->showMessage("Đã xuất "+total+" lớp"));
                }catch(Exception e){ui.post(()->showMessage("Lỗi xuất lớp. "+e.getMessage()));}
            });
        });
    }
    private LiveKeys live;
    private AlertDialog liveDialog;
    private int countIn=4;
    private void performance(){
        choose("Biểu diễn",new String[]{"Bàn phím trực tiếp","Đàn MIDI đã kết nối","Đếm vào "+countIn+" phách"},i->{
            if(i==0){openLive(null,null,0);return;}
            if(i==2){promptNumber("Số phách đếm vào",countIn,0,16,n->countIn=n);return;}
            android.media.midi.MidiManager manager=host.getSystemService(android.media.midi.MidiManager.class);
            if(manager==null){showMessage("Máy không hỗ trợ MIDI");return;}
            List<String> names=new ArrayList<>();
            List<Runnable> ports=new ArrayList<>();
            for(android.media.midi.MidiDeviceInfo info:manager.getDevices()){
                for(int j=0;j<info.getOutputPortCount();j++){
                    int port=j;
                    names.add(info.getProperties().getString("name","Đàn MIDI")+" · cổng "+(port+1));
                    ports.add(()->openLive(manager,info,port));
                }
            }
            if(ports.isEmpty()){showMessage("Chưa có đàn MIDI. Kết nối USB hoặc MIDI Bluetooth trong hệ thống");return;}
            choose("Nguồn MIDI",names.toArray(new String[0]),k->ports.get(k).run());
        });
    }
    private void openLive(android.media.midi.MidiManager manager,android.media.midi.MidiDeviceInfo info,int port){
        ArrangementProject.Layer layer=activeLayer();
        double base=currentBar*(double)project.beatsPerBar;
        long[] origin={0};
        boolean[] changed={false};
        long[] starts=new long[128];
        int[] forces=new int[128];
        LiveKeys device=new LiveKeys(layer.builtInInstrument,new LiveKeys.Listener(){
            public void press(int m,int velocity,long time){
                if(origin[0]==0||time<origin[0])return;
                starts[m]=time;forces[m]=velocity;
            }
            public void release(int m,long time){
                if(starts[m]==0)return;
                double s=project.seconds(base);
                double pos=project.beatAt(s+(starts[m]-origin[0])*1e-9);
                double end=project.beatAt(s+(time-origin[0])*1e-9);
                starts[m]=0;
                if(!changed[0]){pushUndo();changed[0]=true;}
                layer.notes.add(fresh(pos,Math.max(.0625,end-pos),layer.drum()?m:project.snapMidiToScale(m),forces[m]));
                saveSoon();
            }
            public void problem(String detail){showMessage(detail);}
        });
        if(!device.available()){device.close();showMessage("Không mở được đầu ra trực tiếp");return;}
        live=device;
        if(layer.hasSoundFont()&&soundFontSynth!=null){
            final java.io.File sfFile=new java.io.File(layer.sfPath);
            final int sfBank=layer.sfBank,sfPreset=layer.sfPreset;
            io.execute(()->{if(live==device)device.loadSoundFont(soundFontSynth,sfFile,sfBank,sfPreset);});
        }
        if(info!=null)device.connect(manager,info,port);
        LinearLayout layout=ap.dialogContainer();
        Button start=new Button(host);ap.button(start,true);layout.addView(start);start.setText("Bắt đầu nhập MIDI");
        start.setOnClickListener(v->{
            if(origin[0]!=0){liveDialog.dismiss();return;}
            double dt=project.seconds(base+1)-project.seconds(base);
            long now=System.nanoTime();origin[0]=now+Math.round(dt*1e9*countIn);
            for(int k=0;k<countIn;k++){
                ui.postDelayed(()->{
                    if(live==device){
                        device.click();
                    }
                },Math.round(1000*dt*k));
            }
            start.setText("Kết thúc nhập MIDI");
        });
        LinearLayout board=new LinearLayout(host);board.setOrientation(LinearLayout.VERTICAL);layout.addView(board);
        for(int line=0;line<4;line++){
            LinearLayout row=new LinearLayout(host);board.addView(row);
            for(int col=0;col<3;col++){
                int m=layer.drum()?new int[]{36,38,42,46,49,45,43,39,51,44,47,50}[line*3+col]:(currentOctave+1)*12+line*3+col;
                Button b=new Button(host);b.setText(pitch(m,layer.drum()));ap.button(b,false);
                b.setOnClickListener(v->{device.note(m,nextVelocity,System.nanoTime());ui.postDelayed(()->device.note(m,0,System.nanoTime()),200);});
                b.setOnTouchListener((view,event)->{
                    int action=event.getActionMasked();
                    if(action==android.view.MotionEvent.ACTION_DOWN){device.note(m,nextVelocity,System.nanoTime());view.setPressed(true);}
                    else if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL){device.note(m,0,System.nanoTime());view.setPressed(false);}
                    return true;
                });
                row.addView(b,weightLp(1,1));
            }
        }
        ScrollView scroll=new ScrollView(host);scroll.addView(layout);
        liveDialog=ap.showStyled(ap.dialogBuilder(host,"Biểu diễn · "+layer.instrumentLabel()).setView(scroll).setNegativeButton("Xong",null));
        liveDialog.setOnDismissListener(d->{device.close();live=null;liveDialog=null;layer.sortNotes();if(!destroyed)refreshUi();});
    }
    boolean acceptsCommands(){return !destroyed&&renderer!=null&&host!=null&&host.hasWindowFocus();}
    void command(int which){
        if(!acceptsCommands())return;
        switch(which){
            case 0:togglePlayback();break;
            case 1:playBar();break;
            case 2:moveBar(-1);break;
            case 3:moveBar(1);break;
            case 4:case 5:activeLayerIndex=Math.max(0,Math.min(project.layers.size()-1,activeLayerIndex+(which==4?-1:1)));refreshUi();showMessage(activeLayer().name);break;
            case 6:showKeyboardEntryDialog();break;
            case 7:performUndo();break;
            case 8:performRedo();break;
            case 9:markLoop(true);break;
            case 10:markLoop(false);break;
            case 11:metronomeEnabled=!metronomeEnabled;refreshUi();showMessage(metronomeEnabled?"Bật nhịp":"Tắt nhịp");break;
            case 12:pushUndo();activeLayer().solo=!activeLayer().solo;refreshUi();break;
            case 13:try{project.saveToFile(new File(projectsDir(),project.uid+".mproj.json"));showMessage("Đã lưu");}catch(IOException ex){showMessage("Lỗi lưu dự án");}break;
            case 14:List<ArrangementProject.NoteEvent> notes=project.notesInBar(activeLayer(),currentBar);if(!notes.isEmpty())erase(activeLayer(),notes.get(notes.size()-1));break;
        }
    }
    private void showQuickNoteInputDialog() {
        final ArrangementProject.Layer layer = activeLayer();
        final boolean isDrum = layer.drum();
        String hint = isDrum ? "Ví dụ: Kick HiHat Snare HiHat" : "Ví dụ: C4 E4 G4 C5 hoặc C4:2 R:1 F4:1";
        String scaleWarn = project.scaleType > 0
                ? (" (Đang bật Khóa âm giai: " + project.scaleLabel() + " — nốt ngoài tông sẽ tự nắn)")
                : "";
        promptText("Nhập chuỗi nốt vào Ô " + (currentBar + 1) + "\n" + hint + scaleWarn, "", txt -> {
            pushUndo();
            double start = currentBar * (double) project.beatsPerBar;
            ArrangementProject.appendQuickText(layer, txt, start, 96, project);
            refreshUi();
            showMessage("Đã ghi nốt vào Ô " + (currentBar + 1) + ".");
        });
    }

    // ---- Smart Arranger ----

    private void showScaleLockDialog() {
        ap.showCardListDialog(host, "Chọn gốc âm giai (Scale Root)", ArrangementProject.NOTE_NAMES, (d, rootIdx) ->
                ap.showCardListDialog(host, "Chọn loại âm giai", ArrangementProject.SCALE_NAMES, (d2, typeIdx) -> {
                    pushUndo();
                    project.scaleRoot = rootIdx;
                    project.scaleType = typeIdx;
                    refreshUi();
                    showMessage("Đã đặt: " + project.scaleLabel());
                }));
    }

    private void showChordProgressionHelper() {
        String[] labels = new String[ArrangementPatterns.CHORD_SUGGESTIONS.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = ArrangementPatterns.CHORD_SUGGESTIONS[i][0] + ": " + transposeChords(ArrangementPatterns.CHORD_SUGGESTIONS[i][1]);
        }
        ap.showCardListDialog(host, "Chọn vòng hợp âm mẫu", labels, (d, which) -> {
            final String prog = transposeChords(ArrangementPatterns.CHORD_SUGGESTIONS[which][1]);
            choose(ArrangementPatterns.CHORD_SUGGESTIONS[which][0],
                    new String[]{"Nghe thử vòng hợp âm (4 ô nhịp)", "Đưa vào trình phối đệm (24 điệu)"},
                    opt -> {
                        if (opt == 0) {
                            ArrangementProject preview = StudioPresets.buildChordPreviewProject(project, activeLayer(), prog, 0);
                            if (ready()) {
                                renderer.playArrangementAsync(preview, 0.0, 4.0 * preview.beatsPerBar, false, false, null);
                            }
                            AlertDialog dlg = ap.showStyled(ap.dialogBuilder(host, "Đang nghe thử: " + prog)
                                    .setPositiveButton("Dùng vòng hợp âm này", (d2, w2) -> showAccompanimentDialog(prog))
                                    .setNegativeButton("Đóng", null));
                            dlg.setOnDismissListener(d2 -> renderer.stop());
                        } else {
                            showAccompanimentDialog(prog);
                        }
                    });
        });
    }

    private void showAccompanimentDialog(final String initialProg) {
        promptText("Nhập vòng hợp âm (cách nhau bằng dấu cách)", initialProg, prog ->
                ap.showCardListDialog(host, "Chọn kiểu đệm (24 điệu)", ArrangementPatterns.ACCOMPANIMENT_STYLES, (d, styleIdx) ->
                        promptNumber("Số lần lặp vòng hợp âm", 2, 1, 16, repeats ->
                                promptNumber("Bắt đầu từ Ô nhịp", currentBar + 1, 1, 999, startBar -> {
                                    pushUndo();
                                    ArrangementProject.Layer target = new ArrangementProject.Layer("Đệm "+prog,1);
                                    ArrangementProject.Layer bassLayer = new ArrangementProject.Layer(
                                            "Bass (" + ArrangementPatterns.ACCOMPANIMENT_STYLES[styleIdx] + ")",
                                            NativeAudioEngine.INST_WARM_BASS);
                                    int chordCount = Math.max(1, prog.replace('|', ' ').replace(',', ' ').trim().split("\\s+").length);
                                    int added = 0;
                                    for (int r = 0; r < repeats; r++) {
                                        added += ArrangementPatterns.generateChordAndBass(
                                                prog, styleIdx, (startBar - 1) + r * chordCount, project.beatsPerBar, target, bassLayer, true, true);
                                    }
                                    if(!target.notes.isEmpty())project.layers.add(target);
                                    if (!bassLayer.notes.isEmpty()) {
                                        project.layers.add(bassLayer);
                                    }
                                    refreshUi();
                                    showMessage("Đã tạo "+target.notes.size()+" nốt đệm và "+bassLayer.notes.size()+" nốt bass");
                                }))));
    }

    private void showDrumGeneratorDialog() {
        ap.showCardListDialog(host, "Chọn điệu trống (tự động báo trống mỗi 4 ô)", ArrangementPatterns.DRUM_STYLES, (d, styleIdx) ->
                promptNumber("Số ô nhịp trống cần tạo", 8, 1, 64, bars ->
                        promptNumber("Bắt đầu từ Ô nhịp", currentBar + 1, 1, 999, startBar -> {
                            pushUndo();
                            ArrangementProject.Layer drumLayer = null;
                            for (ArrangementProject.Layer l : project.layers) {
                                if (l.builtInInstrument == NativeAudioEngine.INST_DRUM_KIT) {
                                    drumLayer = l;
                                    break;
                                }
                            }
                            if (drumLayer == null) {
                                drumLayer = new ArrangementProject.Layer("Trống: " + ArrangementPatterns.DRUM_STYLES[styleIdx], NativeAudioEngine.INST_DRUM_KIT);
                                project.layers.add(drumLayer);
                            }
                            ArrangementPatterns.generateDrumPattern(drumLayer, styleIdx, startBar - 1, bars, project.beatsPerBar, true, true);
                            refreshUi();
                            showMessage("Đã tạo " + bars + " ô trống (" + ArrangementPatterns.DRUM_STYLES[styleIdx] + ").");
                        })));
    }

    private void showTempoAndTimeSigDialog() {
        String[] opts = {
                "Đổi nhịp độ Tempo (hiện: " + project.bpm + " BPM)",
                "Đổi số phách mỗi ô (hiện: " + project.meter() + ")"
        };
        ap.showCardListDialog(host, "Nhịp độ & Nhịp phách", opts, (d, which) -> {
            if (which == 0) {
                promptNumber("Nhịp độ BPM (30..240)", project.bpm, 30, 240, val -> {
                    pushUndo();
                    project.bpm = val;
                    refreshUi();
                });
            } else {
                final int[] beats = {2, 3, 4, 5, 6};
                String[] bLabels = {"2/4", "3/4 (Valse)", "4/4 (Phổ biến)", "5/4", "6/8 (6 phách)"};
                ap.showCardListDialog(host, "Số phách mỗi ô", bLabels, (d2, i) -> {
                    pushUndo();
                    project.beatsPerBar = beats[i];project.denominator=i==4?8:4;stepDuration=project.quarter();
                    refreshUi();
                });
            }
        });
    }

    // ---- Project, MIDI & Multi-Format Export ----

    private void showProjectDialog() {
        String[] opts = {
                "Tạo dự án mới",
                "Đổi tên dự án (" + project.name + ")",
                "Lưu dự án (.mproj.json)",
                "Mở dự án đã lưu..."
        };
        ap.showCardListDialog(host, "Quản lý dự án", opts, (d, which) -> {
            if (which == 0) {
                pushUndo();
                project = ArrangementProject.createDefault();
                currentBar = 0;restoreSettings();copiedLayers.clear();
                activeLayerIndex = 0;
                refreshUi();
            } else if (which == 1) {
                promptText("Tên bài phối", project.name, txt -> {
                    pushUndo();
                    project.name = txt;
                    refreshUi();
                });
            } else if (which == 2) {
                String safe = project.uid+".mproj.json";
                File out = new File(projectsDir(), safe);
                try {
                    project.saveToFile(out);
                    showMessage("Đã lưu "+project.name);
                } catch (Exception e) {
                    showMessage("Lỗi lưu dự án: " + e.getMessage());
                }
            } else {
                File[] list = projectsDir().listFiles((dir,name)->name.endsWith(".mproj.json"));
                if (list == null || list.length == 0) {
                    showMessage("Chưa có dự án nào được lưu.");
                    return;
                }
                String[] names = new String[list.length];
                for (int i = 0; i < list.length; i++) {
                    try{names[i]=ArrangementProject.loadFromFile(list[i]).name+" · "+java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(list[i].lastModified()));}
                    catch(IOException ex){names[i]=list[i].getName();}
                }
                ap.showCardListDialog(host, "Mở dự án", names, (d2, i) -> {
                    try {
                        pushUndo();
                        project = ArrangementProject.loadFromFile(list[i]);
                        currentBar = 0;restoreSettings();copiedLayers.clear();
                        activeLayerIndex = 0;
                        refreshUi();
                        showMessage("Đã mở: " + project.name);
                    } catch (Exception e) {
                        showMessage("Không mở được dự án: " + e.getMessage());
                    }
                });
            }
        });
    }

    private void importMidiFlow() {
        pickInputJava("Chọn tệp MIDI (.mid) từ bộ nhớ để nhập và tách lớp.", uri -> {
            if(uri==null)return;
            final String name = documentName(uri.toString());
            io.execute(() -> {
                try (InputStream in = openDocumentInput(uri)) {
                    final ArrangementProject imported = ArrangementProject.importMidi(in, name);
                    ui.post(() -> {
                        pushUndo();
                        project = imported;
                        currentBar = 0;restoreSettings();copiedLayers.clear();
                        activeLayerIndex = 0;
                        currentTab = TAB_LAYERS;
                        refreshUi();
                        showMessage("Đã nhập MIDI \"" + project.name + "\" (" + project.layers.size() + " lớp).");
                    });
                } catch (Exception e) {
                    ui.post(() -> showMessage("Lỗi nhập MIDI: " + e.getMessage()));
                }
            });
        });
    }

    private void exportMidiFlow() {
        String defName = project.name.replaceAll("[^\\p{L}0-9 ._-]+", "_") + ".mid";
        pickSaveJava(defName, "Chọn nơi lưu tệp MIDI (.mid).", uri -> {
            if(uri==null)return;
            final String name = documentName(uri.toString());
            final ArrangementProject data=project.snapshot();
            io.execute(() -> {
                try {
                    File tmp = new File(getFilesDir(), "export_tmp.mid");
                    data.exportMidi(tmp);
                    copyFileToUri(tmp, uri);
                    ui.post(() -> showMessage("Đã xuất MIDI: " + name));
                } catch (Exception e) {
                    ui.post(() -> showMessage("Lỗi xuất MIDI: " + e.getMessage()));
                }
            });
        });
    }

    private void showExportAudioDialog() {
        if(!ready())return;
        final ArrangementRenderer.ExportFormat[] formats = Build.VERSION.SDK_INT>=29?ArrangementRenderer.ExportFormat.values():java.util.Arrays.copyOf(ArrangementRenderer.ExportFormat.values(),4);
        String[] labels = new String[formats.length];
        for (int i = 0; i < formats.length; i++) {
            labels[i] = formats[i].label;
        }
        ap.showCardListDialog(host, "Chọn định dạng xuất âm thanh", labels, (d, fmtIdx) -> {
            final ArrangementRenderer.ExportFormat fmt = formats[fmtIdx];
            String[] scope = {"Xuất toàn bài phối (Mix đầy đủ)", "Chỉ xuất riêng lớp đang chọn (" + activeLayer().name + ")"};
            ap.showCardListDialog(host, "Phạm vi xuất (" + fmt.ext.toUpperCase(Locale.ROOT) + ")", scope, (d2, scIdx) -> {
                final ArrangementProject data=project.snapshot();final ArrangementProject.Layer singleLayer = (scIdx == 1) ? data.layers.get(activeLayerIndex) : null;
                String base = project.name.replaceAll("[^\\p{L}0-9 ._-]+", "_");
                if (singleLayer != null) base += "_" + singleLayer.name.replaceAll("[^\\p{L}0-9 ._-]+", "_");
                String defFile = base + fmt.ext;
                pickSaveJava(defFile, "Chọn nơi lưu tệp " + fmt.label + ".", uri -> {
                    if(uri==null)return;
                    final String name = documentName(uri.toString());
                    final AlertDialog progress = ap.showStyled(ap.dialogBuilder(host, "Đang xuất " + fmt.label)
                            .setMessage("Đang xuất âm thanh…")
                            .setCancelable(false));
                    io.execute(() -> {
                        try {
                            File tmp = new File(getFilesDir(), "export_audio_tmp" + fmt.ext);
                            boolean ok = renderer.exportAudio(data, singleLayer, tmp, fmt);
                            if (!ok || !tmp.isFile()) {
                                throw new IOException("Bộ mã hóa không tạo được tệp.");
                            }
                            copyFileToUri(tmp, uri);
                            ui.post(() -> {
                                if (progress.isShowing()) progress.dismiss();
                                showMessage("Đã xuất xong: " + name);
                            });
                        } catch (Exception e) {
                            ui.post(() -> {
                                if (progress.isShowing()) progress.dismiss();
                                showMessage("Lỗi xuất âm thanh: " + e.getMessage());
                            });
                        }
                    });
                });
            });
        });
    }

    private void showMasterFxDialog() {
        String[] opts = {
                "Độ vang phòng (Reverb): " + Math.round(renderer.getReverbWet() * 100) + "%",
                "Tiếng vọng Stereo (Delay): " + Math.round(renderer.getDelayWet() * 100) + "%"
        };
        ap.showCardListDialog(host, "Hiệu ứng toàn bài", opts, (d, which) -> {
            if (which == 0) {
                final float[] vals = {0.0f, 0.12f, 0.25f, 0.45f, 0.70f};
                String[] labels = {"Tắt (0%)", "Nhẹ phòng nhỏ (12%)", "Vừa phòng thu (25%)", "Rộng hội trường (45%)", "Sâu nhà thờ (70%)"};
                ap.showCardListDialog(host, "Chọn độ vang Reverb", labels, (d2, i) -> {
                    pushUndo();project.reverb=vals[i];renderer.setMasterFx(0.88f, vals[i], renderer.getDelayWet(), 0.30f, 0.30f);
                    refreshUi();
                    showMessage("Đã đặt Reverb: " + labels[i]);
                });
            } else {
                final float[] vals = {0.0f, 0.15f, 0.30f, 0.50f};
                String[] labels = {"Tắt (0%)", "Nhẹ (15%)", "Vừa (30%)", "Rõ (50%)"};
                ap.showCardListDialog(host, "Chọn tiếng vọng Stereo Delay", labels, (d2, i) -> {
                    pushUndo();project.delay=vals[i];renderer.setMasterFx(0.88f, renderer.getReverbWet(), vals[i], 0.30f, 0.32f);
                    refreshUi();
                    showMessage("Đã đặt Delay: " + labels[i]);
                });
            }
        });
    }

    // ---- Prompt Helpers ----

    private interface TextCallback { void onText(String text); }
    private interface IntCallback { void onValue(int val); }
    private interface RangeCallback { void onRange(int fromBar, int toBar); }

    private void promptText(String title, String def, TextCallback cb) {
        LinearLayout box = ap.dialogContainer();
        final EditText input = new EditText(host);
        input.setText(def == null ? "" : def);
        input.setId(View.generateViewId());
        TextView label=new TextView(host);
        label.setText(title);label.setLabelFor(input.getId());ap.styleInfo(label);
        box.addView(label);
        input.setMinHeight(ap.dp(48));ap.input(input);
        box.addView(input);
        ap.showStyled(ap.dialogBuilder(host, null)
                .setView(box)
                .setPositiveButton("Xong", (d, w) -> cb.onText(input.getText().toString().trim()))
                .setNegativeButton("Hủy", null));
    }

    private void promptNumber(String title, int def, int min, int max, IntCallback cb) {
        LinearLayout box = ap.dialogContainer();
        final EditText input = new EditText(host);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(String.valueOf(def));input.selectAll();
        input.setId(View.generateViewId());
        TextView label=new TextView(host);
        label.setText(title);label.setLabelFor(input.getId());ap.styleInfo(label);
        box.addView(label);
        input.setMinHeight(ap.dp(48));ap.input(input);
        box.addView(input);
        ap.showStyled(ap.dialogBuilder(host, null)
                .setView(box)
                .setPositiveButton("Xong", (d, w) -> {
                    int v = parseIntSafe(input.getText().toString(), def);
                    cb.onValue(Math.max(min, Math.min(max, v)));
                })
                .setNegativeButton("Hủy", null));
    }

    private void promptBarRange(String titleA, String titleB, RangeCallback cb) {
        int defA = currentBar + 1;
        int defB = Math.max(defA, Math.min(Math.max(1, project.totalBars()), defA + 3));
        promptNumber(titleA + " (1 trở lên)", defA, 1, 999, a ->
                promptNumber(titleB + " (>= " + a + ")", Math.max(a, defB), a, 999, b -> cb.onRange(a, b)));
    }

    private void showNativeMissingError(NativeAudioEngine.NativeEngineMissingException err) {
        ScrollView sv = new ScrollView(host);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(ap.background);
        box.setPadding(ap.dp(16), ap.dp(16), ap.dp(16), ap.dp(16));

        TextView head = new TextView(host);
        head.setText("Lỗi thiếu thư viện C++17 (libmeridian_instrumental.so)");
        ap.styleTitle(head);
        box.addView(head);

        TextView detail = new TextView(host);
        detail.setText(err.getMessage());
        ap.styleInfo(detail);
        detail.setPadding(0, ap.dp(12), 0, ap.dp(16));
        box.addView(detail);

        Button copyBtn = new Button(host);
        copyBtn.setText("Sao chép chi tiết lỗi cho người build");
        ap.button(copyBtn, true);
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) host.getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Meridian C++ Engine Error", err.getMessage()));
                showMessage("Đã sao chép chi tiết lỗi thiếu thư viện C++.");
            }
        });
        addCardWithMargin(box, copyBtn, 8);

        Button closeBtn = new Button(host);
        closeBtn.setText("Đóng ứng dụng");
        ap.button(closeBtn, false);
        closeBtn.setOnClickListener(v -> host.finish());
        addCardWithMargin(box, closeBtn, 8);

        sv.addView(box);
        host.setContentView(sv);
    }

    // ---- Shared Storage & Helpers ----

    boolean hasSharedStorageAccess() {
        return access != null && access.storageGranted();
    }

    private SharedFileBrowser.Result pendingDocument;
    private boolean systemPicker(String name, SharedFileBrowser.Result result) {
        if (pendingDocument != null) return true;
        Intent intent = new Intent(name == null ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(name == null ? "*/*" : "application/octet-stream");
        if (name != null) intent.putExtra(Intent.EXTRA_TITLE, name);
        try {
            pendingDocument = result;
            host.startActivityForResult(intent, 23117);
            return true;
        } catch (RuntimeException e) {
            pendingDocument = null;
            return false;
        }
    }

    @Override public void onActivityResult(int code, int result, Intent data) {
        if (code != 23117 || pendingDocument == null) return;
        SharedFileBrowser.Result action = pendingDocument;
        pendingDocument = null;
        if (!destroyed && result == Activity.RESULT_OK && data != null && data.getData()!=null)
            action.selected(data.getData());
    }

    void pickInputJava(String explanation, SharedFileBrowser.Result result) {
        if (systemPicker(null, result)) return;
        access.explainStorage(explanation, () ->
                new SharedFileBrowser(this, SharedFileBrowser.Mode.OPEN, "", result).open());
    }

    void pickSaveJava(String defaultName, String explanation, SharedFileBrowser.Result result) {
        if (systemPicker(defaultName, result)) return;
        access.explainStorage(explanation, () ->
                new SharedFileBrowser(this, SharedFileBrowser.Mode.SAVE, defaultName, result).open());
    }

    void pickFolderJava(SharedFileBrowser.Result result) {
        access.explainStorage("Chọn thư mục lưu trong bộ nhớ dùng chung.", () ->
                new SharedFileBrowser(this, SharedFileBrowser.Mode.FOLDER, "", result).open());
    }

    private void copyFileToUri(File src, Uri uri) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = ("file".equals(uri.getScheme()) && uri.getPath() != null)
                     ? new FileOutputStream(new File(uri.getPath()))
                     : getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException("Không mở được luồng ghi tệp.");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    public InputStream openDocumentInput(Uri uri) throws IOException {
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            return new FileInputStream(new File(uri.getPath()));
        }
        return getContentResolver().openInputStream(uri);
    }

    public String documentName(String uriString) {
        if (uriString == null) return "";
        Uri u = Uri.parse(uriString);
        if ("content".equals(u.getScheme())) {
            try (android.database.Cursor cursor=getContentResolver().query(u,new String[]{"_display_name"},null,null,null)) {
                if (cursor!=null && cursor.moveToFirst() && cursor.getString(0)!=null) return cursor.getString(0);
            } catch (RuntimeException ignored) {}
        }
        String p = u.getPath();
        if (p != null) {
            int slash = p.lastIndexOf('/');
            if (slash >= 0 && slash + 1 < p.length()) return p.substring(slash + 1);
        }
        return uriString;
    }

    public void showMessage(String message) {
        if (destroyed || host == null || host.isFinishing()) return;
        Toast.makeText(host, message, Toast.LENGTH_SHORT).show();
    }

    private static String formatPan(float pan) {
        if (Math.abs(pan) < 0.05f) return "Chính giữa";
        return pan < 0 ? ("Trái " + Math.round(-pan * 100) + "%") : ("Phải " + Math.round(pan * 100) + "%");
    }

    private static int parseIntSafe(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }

    // ---- PluginActivityDelegate Lifecycle ----

    @Override
    public void onResume() {
        if (access != null) access.resume();
        if (soundFontLibrary!=null && !indexing && !destroyed)reloadShelf();
    }

    public void onPause() {
        if(liveDialog!=null)liveDialog.dismiss();
        autosaveQuietly();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (access != null) access.onPermissionsResult(code);
    }

    @Override
    public boolean onBackPressed() {
        if (renderer != null && renderer.isPlaying()) {
            renderer.stop();
            refreshUi();
            return true;
        }
        if (currentTab != TAB_BAR) {
            currentTab = TAB_BAR;
            if (bodyScroll != null) bodyScroll.scrollTo(0, 0);
            refreshUi();
            return true;
        }
        return false;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        if(live!=null)live.close();
        autosaveQuietly();
        if (renderer != null) renderer.shutdown();
        if (soundFontStoreUi != null) soundFontStoreUi.shutdown();
        Commands.unbind(this);
        if (access != null) access.removeOverlay();
        scanner.shutdownNow();afterIndex=null;io.shutdownNow();
        if (soundFontSynth!=null) new Thread(soundFontSynth::closeAll,"Studio-close").start();
    }
}
