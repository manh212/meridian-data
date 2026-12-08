package com.Braille;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import com.google.android.accessibility.talkback.keyboardecho.BrailleKeyboardEchoSettings;
import com.google.android.accessibility.utils.input.TextEventFilter;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.Braille.MultiSwipe;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    public static final String ACT_BACKSPACE = "BACKSPACE";
    public static final String ACT_CLEAR_ALL = "CLEAR_ALL";
    public static final String ACT_CYCLE_ECHO = "CYCLE_ECHO";
    public static final String ACT_CYCLE_FEEDBACK = "CYCLE_FEEDBACK";
    public static final String ACT_CYCLE_SELECTION_MENU = "CYCLE_SELECTION_MENU";
    public static final String ACT_DELETE_LINE = "DELETE_LINE";
    public static final String ACT_DELETE_WORD = "DELETE_WORD";
    public static final String ACT_DELETE_CHAR_AT_CURSOR = "DELETE_CHAR_AT_CURSOR";
    public static final String ACT_DELETE_WORD_AT_CURSOR = "DELETE_WORD_AT_CURSOR";
    public static final String ACT_MOVE_LINE_START = "MOVE_LINE_START";
    public static final String ACT_MOVE_LINE_END = "MOVE_LINE_END";
    public static final String ACT_MOVE_LINE_BOUNDARY_NEXT = "MOVE_LINE_BOUNDARY_NEXT";
    public static final String ACT_CHECK_SPELLING_FULL = "CHECK_SPELLING_FULL";
    public static final String ACT_NEXT_SPELLING_ERROR = "NEXT_SPELLING_ERROR";
    public static final String ACT_ENTER = "ENTER";
    public static final String ACT_EXEC_SELECTION_MENU = "EXEC_SELECTION_MENU";
    public static final String ACT_EXIT_KEYBOARD = "EXIT_KEYBOARD";
    public static final String ACT_MOVE_CHAR_NEXT = "MOVE_CHAR_NEXT";
    public static final String ACT_MOVE_CHAR_PREV = "MOVE_CHAR_PREV";
    public static final String ACT_MOVE_END = "MOVE_END";
    public static final String ACT_MOVE_LINE_NEXT = "MOVE_LINE_NEXT";
    public static final String ACT_MOVE_LINE_PREV = "MOVE_LINE_PREV";
    public static final String ACT_MOVE_START = "MOVE_START";
    public static final String ACT_MOVE_WORD_NEXT = "MOVE_WORD_NEXT";
    public static final String ACT_MOVE_WORD_PREV = "MOVE_WORD_PREV";
    public static final String ACT_NONE = "NONE";
    public static final String ACT_READ_CHAR = "READ_CHAR";
    public static final String ACT_READ_LINE = "READ_LINE";
    public static final String ACT_READ_WORD = "READ_WORD";
    public static final String ACT_SET_MARK = "SET_MARK";
    public static final String ACT_SPACE = "SPACE";
    public static final String ACT_SPEAK_STATS = "SPEAK_STATS";
    public static final String ACT_SPEAK_TEXT = "SPEAK_TEXT";
    public static final String ACT_START_CALIBRATION = "START_CALIBRATION";
    public static final String ACT_TOGGLE_AUTO_CAPITALIZE = "TOGGLE_AUTO_CAPITALIZE";
    public static final String ACT_TOGGLE_CAPITALIZE_LINE = "TOGGLE_CAPITALIZE_LINE";
    public static final String ACT_TOGGLE_EMOJI = "TOGGLE_EMOJI";
    public static final String ACT_TOGGLE_PRIVACY = "TOGGLE_PRIVACY";
    public static final String ACT_TOGGLE_SPEAK_PASSWORD = "TOGGLE_SPEAK_PASSWORD";
    private static final String ALPHABET_EXPORT_HEADER = "BRAILLE_ALPHABET_V1";
    private static final long CALIBRATION_HOLD_MS = 1500;
    private static final long DEFAULT_GESTURE_DELAY_MS = 500;
    private static final long DEFAULT_LETTER_DELAY_MS = 500;
    private static final long DOUBLE_SPACE_THRESHOLD_MS = 600;
    private static final long DOUBLE_SWIPE_CONFIRM_MS = 2500;
    private static final int ECHO_CHAR_AND_WORD = 0;
    private static final int ECHO_CHAR_ONLY = 1;
    private static final int ECHO_NONE = 3;
    private static final int ECHO_WORD_ONLY = 2;
    private static final String EMOJI_EXPORT_HEADER = "BRAILLE_EMOJI_V1";
    private static final long EXPLORE_HOLD_DOT_MS = 230;
    private static final int FEEDBACK_BOTH = 0;
    private static final int FEEDBACK_NONE = 3;
    private static final int FEEDBACK_SOUND_ONLY = 2;
    private static final int FEEDBACK_VIBRATE_ONLY = 1;
    public static final String GES_DOT1_DOWN = "DOT1_DOWN";
    public static final String GES_DOT1_LEFT = "DOT1_LEFT";
    public static final String GES_DOT1_RIGHT = "DOT1_RIGHT";
    public static final String GES_DOT1_UP = "DOT1_UP";
    public static final String GES_DOT2_DOWN = "DOT2_DOWN";
    public static final String GES_DOT2_LEFT = "DOT2_LEFT";
    public static final String GES_DOT2_RIGHT = "DOT2_RIGHT";
    public static final String GES_DOT2_UP = "DOT2_UP";
    public static final String GES_DOT3_DOWN = "DOT3_DOWN";
    public static final String GES_DOT3_LEFT = "DOT3_LEFT";
    public static final String GES_DOT3_RIGHT = "DOT3_RIGHT";
    public static final String GES_DOT3_UP = "DOT3_UP";
    public static final String GES_DOT4_DOWN = "DOT4_DOWN";
    public static final String GES_DOT4_LEFT = "DOT4_LEFT";
    public static final String GES_DOT4_RIGHT = "DOT4_RIGHT";
    public static final String GES_DOT4_UP = "DOT4_UP";
    public static final String GES_DOT5_DOWN = "DOT5_DOWN";
    public static final String GES_DOT5_LEFT = "DOT5_LEFT";
    public static final String GES_DOT5_RIGHT = "DOT5_RIGHT";
    public static final String GES_DOT5_UP = "DOT5_UP";
    public static final String GES_DOT6_DOWN = "DOT6_DOWN";
    public static final String GES_DOT6_LEFT = "DOT6_LEFT";
    public static final String GES_DOT6_RIGHT = "DOT6_RIGHT";
    public static final String GES_DOT6_UP = "DOT6_UP";
    public static final String GES_GLOBAL_DOWN_1 = "GLOBAL_DOWN_1";
    public static final String GES_GLOBAL_DOWN_2 = "GLOBAL_DOWN_2";
    public static final String GES_GLOBAL_LEFT_1 = "GLOBAL_LEFT_1";
    public static final String GES_GLOBAL_LEFT_2 = "GLOBAL_LEFT_2";
    public static final String GES_GLOBAL_RIGHT_1 = "GLOBAL_RIGHT_1";
    public static final String GES_GLOBAL_RIGHT_2 = "GLOBAL_RIGHT_2";
    public static final String GES_GLOBAL_UP_1 = "GLOBAL_UP_1";
    public static final String GES_GLOBAL_UP_2 = "GLOBAL_UP_2";
    private static final String PREFS_NAME = "BraillePhoneBreakthroughV2Prefs";
    private static final int REQUEST_EXPORT_ALPHABET_FILE = 4104;
    private static final int REQUEST_EXPORT_EMOJI_FILE = 4106;
    private static final int REQUEST_IMPORT_ALPHABET_FILE = 4105;
    private static final int REQUEST_IMPORT_EMOJI_FILE = 4107;
    private static final int REQUEST_PICK_SOUND = 4101;
    private static final int REQUEST_PICK_SOUND_CAPITAL = 4102;
    private static final int REQUEST_PICK_SOUND_SPACE = 4103;
    private static final int SOUND_SLOT_CAPITAL = 1;
    private static final int SOUND_SLOT_SPACE = 2;
    private static final int SOUND_SLOT_TYPING = 0;
    private static final String[][] VIET_VOWELS = {new String[]{"a", "á", "à", "ả", "ã", "ạ"}, new String[]{"ă", "ắ", "ằ", "ẳ", "ẵ", "ặ"}, new String[]{"â", "ấ", "ầ", "ẩ", "ẫ", "ậ"}, new String[]{"e", "é", "è", "ẻ", "ẽ", "ẹ"}, new String[]{"ê", "ế", "ề", "ể", "ễ", "ệ"}, new String[]{"i", "í", "ì", "ỉ", "ĩ", "ị"}, new String[]{"o", "ó", "ò", "ỏ", "õ", "ọ"}, new String[]{"ô", "ố", "ồ", "ổ", "ỗ", "ộ"}, new String[]{"ơ", "ớ", "ờ", "ở", "ỡ", "ợ"}, new String[]{"u", "ú", "ù", "ủ", "ũ", "ụ"}, new String[]{"ư", "ứ", "ừ", "ử", "ữ", "ự"}, new String[]{"y", "ý", "ỳ", "ỷ", "ỹ", "ỵ"}};
    private ArrayAdapter<String> alphabetListAdapter;
    private BraillePhoneCanvasView brailleCanvasView;
    private Button btnTabAlphabet;
    private Button btnTabEmoji;
    private Button btnTabGesture;
    private Button btnTabPhoneOptions;
    private Button btnTabSound;
    private Button btnTabVoice;
    private Button btnVoiceEngine;
    private Button btnVoiceName;
    private boolean capitalizeLine;
    private boolean capitalizeLinePending;
    private MediaPlayer customSoundPlayer;
    private ArrayAdapter<String> emojiListAdapter;
    private FrameLayout fullScreenKeyboardContainer;
    private ArrayAdapter<String> gestureListAdapter;
    private boolean gesturePractice;
    private Grade2Buffer grade2Buffer;
    private ChordTimingQueue insertionQueue;
    private KeyboardSetup keyboardSetup;
    private ListView lvAlphabet;
    private ListView lvEmoji;
    private ListView lvGestures;
    private LinearLayout mainScreenContainer;
    private SharedPreferences prefs;
    private boolean replayingGrade2;
    private RadioGroup rgVibrationLevel;
    private LinearLayout sectionAlphabetLayout;
    private LinearLayout sectionEmojiLayout;
    private LinearLayout sectionGestureLayout;
    private ScrollView sectionPhoneOptionsLayout;
    private ScrollView sectionSoundLayout;
    private ScrollView sectionSoundMenuLayout;
    private ScrollView sectionVibrationLayout;
    private ScrollView sectionVoiceLayout;
    private FrameLayout tabContentHolder;
    private long tapCommandUntil;
    private EditText testInputField;
    private ToneGenerator toneGenerator;
    private TextView tvCapitalSoundName;
    private TextView tvCustomSoundName;
    private TextView tvSpaceSoundName;
    private TextView tvVirtualInputDisplay;
    private String undoAfter;
    private String undoBefore;
    private int undoCursor;
    private TextView vibrationStatusText;
    private Vibrator vibrator;
    private final StringBuilder textBuffer = new StringBuilder();
    private int cursorPos = 0;
    private final BrailleTextOperations.NavigationState navigationState = new BrailleTextOperations.NavigationState();
    private int swipeDistanceDp = BrailleSpeedSettings.DEFAULT_SWIPE_DISTANCE_DP;
    private int longSwipeDistanceDp = BrailleSpeedSettings.DEFAULT_LONG_SWIPE_DISTANCE_DP;
    private boolean distinguishSwipeLength = false;
    private int markPos = -1;
    private final String[] selectionMenuOptions = {"Đọc vùng chọn", "Sao chép (Copy)", "Cắt (Cut)", "Dán (Paste)", "Xóa vùng chọn", "Chọn tất cả văn bản", "Đóng bàn phím"};
    private int currentSelectionMenuIndex = 0;
    private boolean nextCharCapital = false;
    private boolean capsLockWord = false;
    private String carriedToneName = (String) null;
    private int carriedToneCursor = -1;
    private boolean carriedToneUsed = false;
    private long letterDelayMs = 500;
    private long gestureDelayMs = 500;
    private boolean numberModeActive = false;
    private long lastSpaceTimeMs = 0;
    private long lastDeleteLineRequestMs = 0;
    private long lastClearAllRequestMs = 0;
    private boolean usePerDotGestures = true;
    private boolean slateAndStylusMode = false;
    private boolean invertKeyboard180 = false;
    private boolean autoCapitalize = true;
    private boolean doubleSpacePeriod = true;
    private boolean speakPasswordChars = false;
    private boolean privacyScreenActive = false;
    private int feedbackMode = 0;
    private int echoMode = 0;
    private boolean useCalibratedPoints = false;
    private boolean calibrationDirty = false;
    private final float[] calDotX = new float[7];
    private final float[] calDotY = new float[7];
    private boolean isKeyboardActive = false;
    private final LinkedHashMap<String, String> charToDotsMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> dotsToCharMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> gestureActionMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> gestureNameMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> actionNameMap = new LinkedHashMap<>();
    private int currentSettingsTab = 0;
    private int capitalSignCount = 0;
    private boolean capsLockSticky = false;
    private int vibrationLevel = 1;
    private String selectedTtsEngine = "";
    private String selectedTtsVoice = "";
    private String pendingVoiceMessage = (String) null;
    private boolean useCustomSound = false;
    private String customSoundUri = "";
    private final SoundSlot capitalSlot = new SoundSlot();
    private final SoundSlot spaceSlot = new SoundSlot();
    private boolean customSoundFailedNotified = false;
    private final List<String> gestureKeysList = new ArrayList();
    private final List<String> gestureDisplayList = new ArrayList();
    private final List<String> alphabetKeysList = new ArrayList();
    private final List<String> alphabetDisplayList = new ArrayList();
    private final LinkedHashMap<String, String> emojiToDotsMap = new LinkedHashMap<>();
    private final List<String> emojiKeysList = new ArrayList();
    private final List<String> emojiDisplayList = new ArrayList();
    private final boolean[] pendingChordDots = new boolean[9];
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable singleFingerCommitRunnable = new Runnable() {


        @Override // java.lang.Runnable
        public void run() {
            MainActivity mainActivity = MainActivity.this;
            if (mainActivity.hasActiveTouchPointers()) {
                return;
            }
            mainActivity.commitPendingDotsNow();
        }
    };

    private static class FingerTrace implements MultiSwipe.Trace {
        float currentX;
        float currentY;
        long downTime;
        int pointerId;
        int startDot;
        float startX;
        float startY;

        @Override // com.Braille.MultiSwipe.Trace
        public int pointerId() {
            return this.pointerId;
        }

        @Override // com.Braille.MultiSwipe.Trace
        public int startDot() {
            return this.startDot;
        }

        @Override // com.Braille.MultiSwipe.Trace
        public long startTime() {
            return this.downTime;
        }

        @Override // com.Braille.MultiSwipe.Trace
        public float startX() {
            return this.startX;
        }

        @Override // com.Braille.MultiSwipe.Trace
        public float startY() {
            return this.startY;
        }
    }

    private static class SoundSlot {
        boolean failedNotified;
        MediaPlayer player;
        String uri = "";
    }

    private void armTapCommand() {
        if (!GestureOptions.commands(this)) {
            announceDotLocator("Hãy bật cử chỉ chạm và giữ trong Cài đặt bàn phím.");
        } else {
            this.tapCommandUntil = SystemClock.uptimeMillis() + 5000;
            announceDotLocator("Chế độ lệnh. Chạm nhanh hoặc giữ từ một đến ba chấm rồi nhấc trong năm giây.");
        }
    }

    private void cancelInsertionQueue() {
        ChordTimingQueue chordTimingQueue = this.insertionQueue;
        if (chordTimingQueue != null) {
            chordTimingQueue.cancel();
        }
    }

    private String capitalizeLineTextIfNeeded(String str) {
        if (!this.capitalizeLinePending) {
            return str;
        }
        if (!this.capitalizeLine) {
            this.capitalizeLinePending = false;
            return str;
        }
        if (str == null) {
            return str;
        }
        int length = str.length();
        for (int i = 0; i < length; i++) {
            char charAt = str.charAt(i);
            if (Character.isLetter(charAt)) {
                char upperCase = Character.toUpperCase(charAt);
                StringBuilder sb = new StringBuilder(str);
                sb.setCharAt(i, upperCase);
                String sb2 = sb.toString();
                this.capitalizeLinePending = false;
                return sb2;
            }
        }
        return str;
    }

    private boolean captureGrade2(String str) {
        if (this.replayingGrade2 || !TableMode.contractions(this)) {
            return false;
        }
        if (str.matches("[1-6]{1,6}")) {
            Grade2Buffer grade2Buffer = this.grade2Buffer;
            if (grade2Buffer == null) {
                grade2Buffer = new Grade2Buffer();
                this.grade2Buffer = grade2Buffer;
            }
            if (grade2Buffer.size() < 32) {
                grade2Buffer.add(str);
                speakTyping(Grade2Read.cell(this, grade2Buffer, str), true);
                return true;
            }
        }
        replayGrade2();
        return false;
    }

    private void clearSelectionForWriting() {
        this.markPos = -1;
        announceDotLocator("Đã bỏ chọn văn bản.");
    }

    private boolean consumeTapCommand(String str) {
        String str2;
        if (!GestureOptions.commands(this)) {
            return false;
        }
        long j = this.tapCommandUntil;
        this.tapCommandUntil = 0L;
        if (j == 0 || SystemClock.uptimeMillis() >= j) {
            return false;
        }
        int length = str.length();
        if (length == 1) {
            str2 = "TAP_";
        } else {
            if (length > 3 || length <= 0) {
                return false;
            }
            str2 = "CHORD_";
        }
        if (executeExtraSwipe(str2.concat(str))) {
            return true;
        }
        announceDotLocator("Tổ hợp này chưa gán lệnh.");
        return true;
    }

    private void cycleInputTable() {
        TableMode.cycle(this);
        announceDotLocator(TableMode.describe(this));
    }

    private void deleteForwardCharacter() {
        String str;
        int i = this.cursorPos;
        int i2 = this.markPos;
        if (i2 < 0 || i == i2) {
            StringBuilder sb = this.textBuffer;
            int length = sb.length();
            if (i < 0 || i >= length) {
                str = "Không có ký tự sau con trỏ.";
            } else {
                sb.delete(i, Character.charCount(sb.codePointAt(i)) + i);
                this.markPos = -1;
                updateVirtualInputDisplay();
                str = "Đã xóa sau con trỏ.";
            }
        } else {
            str = "Hãy bỏ vùng chọn trước khi xóa sau con trỏ.";
        }
        announceDotLocator(str);
    }

    private String describeCharForSpeech(char c) {
        return c == ' ' ? "dấu cách" : c == '\n' ? "xuống dòng" : c == ',' ? "phẩy" : c == '.' ? "chấm" : c == '!' ? "chấm than" : c == '?' ? "chấm hỏi" : c == ';' ? "chấm phẩy" : c == ':' ? "hai chấm" : (c == '-' || c == 8208 || c == 8209 || c == 8211 || c == 8212 || c == 8722) ? "gạch ngang" : c == '/' ? "gạch chéo" : c == '\\' ? "gạch chéo ngược" : c == '(' ? "mở ngoặc" : c == ')' ? "đóng ngoặc" : c == '[' ? "mở ngoặc vuông" : c == ']' ? "đóng ngoặc vuông" : c == '{' ? "mở ngoặc nhọn" : c == '}' ? "đóng ngoặc nhọn" : c == '\"' ? "ngoặc kép" : c == '\'' ? "nháy đơn" : c == '+' ? "cộng" : c == '=' ? "bằng" : c == '%' ? "phần trăm" : c == '&' ? "và" : c == '@' ? "a còng" : c == '#' ? "thăng" : c == '_' ? "gạch dưới" : c == '$' ? "đô la" : c == '*' ? "sao" : c == '^' ? "mũ" : c == '~' ? "ngã" : c == '|' ? "gạch đứng" : c == '`' ? "dấu huyền" : c == '<' ? "nhỏ hơn" : c == '>' ? "lớn hơn" : c == 8230 ? "dấu ba chấm" : c == 8226 ? "dấu đầu dòng" : c == 8216 ? "nháy đơn mở" : c == 8217 ? "nháy đơn đóng" : c == 8220 ? "ngoặc kép mở" : c == 8221 ? "ngoặc kép đóng" : Character.isUpperCase(c) ? String.valueOf(c).concat(" hoa") : String.valueOf(c);
    }

    private String describeTextForSpeech(String str) {
        if (str != null) {
            if (str.length() == 1) {
                String describeCharForSpeech = describeCharForSpeech(str.charAt(0));
                if (!describeCharForSpeech.equals(str)) {
                    return describeCharForSpeech;
                }
            }
            String speechLabelFor = BrailleSequenceController.speechLabelFor(str);
            if (speechLabelFor != null) {
                return speechLabelFor;
            }
        }
        return str;
    }

    private String dotLocatorOpeningMessage() {
        this.tapCommandUntil = 0L;
        BraillePhoneCanvasView braillePhoneCanvasView = this.brailleCanvasView;
        return (braillePhoneCanvasView == null || !braillePhoneCanvasView.armDotLocator()) ? "Bàn phím chữ nổi sẵn sàng." : "Dò chấm 1 và 4. Rê một ngón, rồi nhấc để gõ.";
    }

    private void executeAction(String str) {
        flushInsertionQueue();
        if ("UNDO_LAST_EDIT".equals(str)) {
            executeActionInternal(str);
            return;
        }
        StringBuilder sb = this.textBuffer;
        String sb2 = sb.toString();
        int i = this.cursorPos;
        executeActionInternal(str);
        String sb3 = sb.toString();
        if (sb2.equals(sb3)) {
            return;
        }
        this.undoBefore = sb2;
        this.undoAfter = sb3;
        this.undoCursor = i;
    }

    private boolean executeWritingAction(String str) {
        int command = TextGestureEdits.command(str);
        if (command >= 0) {
            StringBuilder sb = this.textBuffer;
            int i = this.cursorPos;
            String sb2 = sb.toString();
            int edit = TextGestureEdits.edit(sb, i, command);
            boolean contentEquals = sb2.contentEquals(sb);
            if (!contentEquals) {
                this.cursorPos = edit;
                this.markPos = -1;
                updateVirtualInputDisplay();
            }
            announceDotLocator(TextGestureEdits.status(command, !contentEquals));
            return true;
        }
        if ("TOGGLE_CAPS_LOCK".equals(str)) {
            toggleCapsLock();
            return true;
        }
        if ("READ_CURSOR_CONTEXT".equals(str)) {
            readCursorContext();
            return true;
        }
        if ("READ_PREVIOUS_TYPED_WORD".equals(str)) {
            readPreviousTypedWord();
            return true;
        }
        if ("READ_KEYBOARD_STATUS".equals(str)) {
            readKeyboardStatus();
            return true;
        }
        if ("READ_SELECTED_TEXT".equals(str)) {
            readSelectionForWriting();
            return true;
        }
        if ("CLEAR_TEXT_SELECTION".equals(str)) {
            clearSelectionForWriting();
            return true;
        }
        if ("UNDO_LAST_EDIT".equals(str)) {
            undoLastEdit();
            return true;
        }
        if ("ARM_TAP_COMMAND".equals(str)) {
            armTapCommand();
            return true;
        }
        if ("MOVE_LINE_START".equals(str)) {
            moveCurrentLineEdge(false);
            return true;
        }
        if ("MOVE_LINE_END".equals(str)) {
            moveCurrentLineEdge(true);
            return true;
        }
        if ("TOGGLE_GRADE2".equals(str)) {
            toggleGrade2Input();
            return true;
        }
        if ("G2_READ_BUFFER".equals(str)) {
            readPendingGrade2();
            return true;
        }
        if ("DELETE_CHAR_FORWARD".equals(str)) {
            deleteForwardCharacter();
            return true;
        }
        if ("TOGGLE_MUSIC_SYMBOLS".equals(str)) {
            toggleMusicSymbols();
            return true;
        }
        if ("TOGGLE_SCIENCE_SYMBOLS".equals(str)) {
            announceDotLocator(ScienceMenu.status(ScienceMenu.toggle(this)));
            return true;
        }
        if (!"SELECT_TABLE_MODE".equals(str)) {
            return false;
        }
        this.grade2Buffer = null;
        cycleInputTable();
        return true;
    }

    private void flushInsertionQueue() {
        ChordTimingQueue chordTimingQueue = this.insertionQueue;
        if (chordTimingQueue != null) {
            chordTimingQueue.flush();
        }
    }

    private boolean handleGrade2Action(String action) {
        if ("G2_READ_BUFFER".equals(action)) {
            readPendingGrade2();
            return true;
        }
        Grade2Buffer buffer = this.grade2Buffer;
        if (buffer == null || buffer.size() == 0) {
            return false;
        }
        if ("BACKSPACE".equals(action)) {
            buffer.removeLast();
            announceDotLocator("Đã bỏ ô cuối.");
            return true;
        }
        if ("G2_CANCEL".equals(action)) {
            this.grade2Buffer = null;
            announceDotLocator("Đã hủy chuỗi gõ tắt.");
            return true;
        }
        int direction = "G2_NEXT".equals(action) ? 1 : ("G2_PREVIOUS".equals(action) ? -1 : 0);
        boolean isSpace = "SPACE".equals(action);
        boolean isCommit = "G2_COMMIT".equals(action);
        if (direction != 0 || isSpace || isCommit) {
            String[] candidates = buffer.candidates(this);
            if (candidates != null && candidates.length > 0) {
                int len = candidates.length;
                int choice = buffer.getChoice();
                if (direction == 0 && (choice >= 0 || len == 1)) {
                    int idx = Math.max(choice, 0);
                    String chosen = candidates[idx];
                    this.grade2Buffer = null;
                    insertTextAtCursor(chosen);
                    speakTyping(chosen, true);
                    return !isSpace;
                }
                int nextIdx;
                if (direction < 0) {
                    int base = choice < 0 ? len : choice;
                    nextIdx = (base - 1 + len) % len;
                } else {
                    nextIdx = (choice + 1) % len;
                }
                buffer.choose(nextIdx);
                announceDotLocator("Kết quả gõ tắt: " + candidates[nextIdx]);
                return true;
            }
            if (direction != 0) {
                announceDotLocator("Không có kết quả trong bảng gõ tắt.");
                return true;
            }
            replayGrade2();
            return !isSpace;
        }
        replayGrade2();
        return false;
    }

    private boolean isNumericSeparator(String str) {
        return ",".equals(str) || ".".equals(str) || "-".equals(str) || ":".equals(str) || "/".equals(str) || ";".equals(str) || "‐".equals(str) || "‑".equals(str) || "–".equals(str) || "—".equals(str) || "−".equals(str);
    }

    private void moveCurrentLineEdge(boolean z) {
        this.cursorPos = LineEdge.position(this.textBuffer.toString(), this.cursorPos, z);
        updateVirtualInputDisplay();
        announceDotLocator(z ? "Cuối dòng hiện tại." : "Đầu dòng hiện tại.");
    }

    public String normalizeDotsString(String str) {
        return BrailleSequenceController.normalizeMapping(str);
    }

    private void queueInputChord(String str) {
        ChordTimingQueue chordTimingQueue = this.insertionQueue;
        if (chordTimingQueue == null) {
            chordTimingQueue = new ChordTimingQueue(this);
            this.insertionQueue = chordTimingQueue;
        }
        chordTimingQueue.submit(str);
    }

    private void readCursorContext() {
        announceDotLocator(CursorSpeech.describe(this.textBuffer.toString(), this.cursorPos));
    }

    private void readKeyboardStatus() {
        StringBuilder sb;
        String str;
        if (EightDotMode.isEnabled(this)) {
            str = EightDotMode.useCalibrated(this) ? "Bàn phím 8 chấm. Bố cục đã hiệu chuẩn. " : "Bàn phím 8 chấm. Lưới cố định. ";
            sb = new StringBuilder(str);
        } else {
            sb = new StringBuilder("Bàn phím 6 chấm. ");
            str = this.useCalibratedPoints ? "Bố cục đã hiệu chuẩn. " : "Lưới cố định. ";
        }
        sb.append(str);
        sb.append(this.capsLockSticky ? "Caps Lock đang bật." : "Caps Lock đang tắt.");
        announceDotLocator(sb.toString());
    }

    private void readPendingGrade2() {
        Grade2Buffer grade2Buffer = this.grade2Buffer;
        announceDotLocator((grade2Buffer == null || grade2Buffer.size() == 0) ? "Chưa có ô gõ tắt." : "Ô ".concat(TextUtils.join(", ô ", grade2Buffer.cells())));
    }

    private void readPreviousTypedWord() {
        String wordBeforeCursor = getWordBeforeCursor();
        if (wordBeforeCursor.length() == 0) {
            wordBeforeCursor = "Không có từ trước con trỏ.";
        }
        announceDotLocator(wordBeforeCursor);
    }

    private void readSelectionForWriting() {
        int length;
        int i = this.cursorPos;
        String sb = this.textBuffer.toString();
        int i2 = this.markPos;
        announceDotLocator((i2 < 0 || i2 > (length = sb.length()) || i < 0 || i > length || i == i2) ? "Chưa có vùng chọn." : sb.substring(Math.min(i, i2), Math.max(i, i2)));
    }

    private void refreshVibrationStatus() {
        TextView textView = this.vibrationStatusText;
        if (textView != null) {
            textView.setText(SettingsAdditions.vibrationStatus(this.feedbackMode));
        }
    }

    private void replayGrade2() {
        Grade2Buffer grade2Buffer = this.grade2Buffer;
        if (grade2Buffer != null) {
            this.grade2Buffer = null;
            String[] cells = grade2Buffer.cells();
            this.replayingGrade2 = true;
            for (String str : cells) {
                processBrailleChord(str);
            }
            this.replayingGrade2 = false;
        }
    }

    private boolean reportPracticeGesture(String str, String str2) {
        boolean z = this.gesturePractice;
        if (!z) {
            return z;
        }
        if ("ARM_TAP_COMMAND".equals(str2)) {
            armTapCommand();
        } else {
            String str3 = this.gestureNameMap.get(str);
            if (str3 == null) {
                str3 = str;
            }
            String str4 = this.actionNameMap.get(str2);
            if (str4 == null) {
                str4 = "Chưa gán lệnh";
            }
            announceDotLocator(str3.concat(". ").concat(str4));
        }
        return true;
    }

    public void resetAllGestureAssignments() {
        resetDefaultGestures();
        LinkedHashMap<String, String> linkedHashMap = this.gestureNameMap;
        LinkedHashMap<String, String> linkedHashMap2 = this.gestureActionMap;
        for (String str : linkedHashMap.keySet()) {
            if (!linkedHashMap2.containsKey(str)) {
                linkedHashMap2.put(str, ACT_NONE);
            }
        }
    }

    private void seedDefaultSymbolsOnce() {
        if (!SettingRead.getBoolean(this.prefs, "sequence_defaults_removed_v131", false)) {
            BrailleSequenceController.removeDefaultSymbols(this.charToDotsMap);
            SharedPreferences.Editor edit = this.prefs.edit();
            edit.putBoolean("sequence_defaults_removed_v131", true);
            edit.apply();
            saveAlphabetSettings();
        }
        if (!SettingRead.getBoolean(this.prefs, "sequence_defaults_v1", false)) {
            BrailleSequenceController.seedDefaultSymbols(this.charToDotsMap);
            SharedPreferences.Editor edit2 = this.prefs.edit();
            edit2.putBoolean("sequence_defaults_v1", true);
            edit2.apply();
            saveAlphabetSettings();
        }
        if (SettingRead.getBoolean(this.prefs, "sequence_defaults_v2", false)) {
            return;
        }
        BrailleSequenceController.seedAdditionalSymbolsV2(this.charToDotsMap);
        SharedPreferences.Editor edit3 = this.prefs.edit();
        edit3.putBoolean("sequence_defaults_v2", true);
        edit3.apply();
        saveAlphabetSettings();
    }

    private void toggleCapsLock() {
        boolean z = !this.capsLockSticky;
        this.capsLockSticky = z;
        this.capsLockWord = false;
        this.nextCharCapital = false;
        announceDotLocator(z ? "Đã bật Caps Lock." : "Đã tắt Caps Lock.");
    }

    private void toggleGrade2Input() {
        announceDotLocator(Grade2Settings.toggle(this) ? "Đã bật gõ tắt cấp 2." : "Đã tắt gõ tắt cấp 2.");
    }

    private void toggleMusicSymbols() {
        announceDotLocator(MusicModeSettings.toggle(this) ? "Đã bật bảng ký hiệu thanh nhạc." : "Đã tắt bảng ký hiệu thanh nhạc.");
    }

    private boolean tryMusicSymbol(String str) {
        if (this.replayingGrade2) {
            return false;
        }
        if (TableMode.music(this)) {
            insertTextAtCursor(MusicBraille.output(this, str));
            speakTyping(MusicBraille.speech(this, str), true);
            return true;
        }
        if (!MusicModeSettings.isEnabled(this)) {
            return false;
        }
        String lookup = MusicSymbols.lookup(this, str);
        if (lookup == null || lookup.isEmpty()) {
            announceDotLocator("Tổ hợp này chưa có ký hiệu thanh nhạc.");
            return true;
        }
        insertTextAtCursor(lookup);
        announceDotLocator(lookup);
        return true;
    }

    private boolean tryScienceSymbol(String str) {
        String str2;
        if (this.replayingGrade2 || ScienceMenu.mode(this) == 0) {
            return false;
        }
        String[] cell = ScienceReference.cell(str);
        if (cell != null) {
            insertTextAtCursor(cell[0]);
            str2 = cell[1];
        } else {
            str2 = "Chế độ chữ nổi khoa học sử dụng chấm 1 đến 6.";
        }
        announceDotLocator(str2);
        return true;
    }

    private void undoLastEdit() {
        String str;
        String str2 = this.undoAfter;
        if (str2 != null) {
            StringBuilder sb = this.textBuffer;
            if (str2.equals(sb.toString())) {
                String str3 = this.undoBefore;
                sb.setLength(0);
                sb.append(str3);
                this.cursorPos = this.undoCursor;
                this.undoBefore = null;
                this.undoAfter = null;
                this.markPos = -1;
                updateVirtualInputDisplay();
                str = "Đã hoàn tác.";
                announceDotLocator(str);
            }
        }
        str = "Không có chỉnh sửa để hoàn tác.";
        announceDotLocator(str);
    }

    private void updateBranchPrefixButtonText(Button button) {
        int i = SettingRead.getInt(this.prefs, "branch_prefix_window_ms", 1000);
        button.setText("Tốc độ nhận tổ hợp nhánh: " + (i == 500 ? "Nhanh (0,5 giây; bấm để đổi)" : i == 1500 ? "Chậm (1,5 giây; bấm để đổi)" : "Vừa (1 giây; bấm để đổi)"));
    }

    private LinearLayout wrapMainContent(LinearLayout linearLayout) {
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        int dp = dp(10);
        linearLayout2.setPadding(dp, dp, dp, dp);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(linearLayout, -1, -2);
        linearLayout2.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        linearLayout2.addView(this.tabContentHolder, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        return linearLayout2;
    }

    public void announceDotLocator(String str) {
        speak(str, true);
    }

    public void cancelPendingDots() {
        clearPendingDots();
    }

    public void clearTestInput() {
        EditText editText = this.testInputField;
        if (editText != null) {
            editText.setText("");
        }
    }

    public void commitTimedChord(String str) {
        processBrailleChord(str);
    }

    boolean consumeHoldCommand(String str) {
        boolean isTapCommandArmed = isTapCommandArmed();
        if (!isTapCommandArmed) {
            return isTapCommandArmed;
        }
        this.tapCommandUntil = 0L;
        if (!executeExtraSwipe(str)) {
            cancelPendingDots();
            announceDotLocator("Cử chỉ chạm và giữ này chưa gán lệnh.");
        }
        return true;
    }

    public void cycleBranchPrefixSpeed(Button button) {
        int i = SettingRead.getInt(this.prefs, "branch_prefix_window_ms", 1000);
        this.prefs.edit().putInt("branch_prefix_window_ms", i == 1000 ? 500 : i == 500 ? 1500 : 1000).apply();
        updateBranchPrefixButtonText(button);
        speak(button.getText().toString(), true);
    }

    public boolean executeExtraSwipe(String str) {
        SharedPreferences sharedPreferences;
        if (!GestureOptions.visible(this, str) || (sharedPreferences = this.prefs) == null) {
            return false;
        }
        String action = MultiSwipe.action(sharedPreferences, str);
        if (reportPracticeGesture(str, action)) {
            clearPendingDots();
            return true;
        }
        if (ACT_NONE.equals(action)) {
            return false;
        }
        clearPendingDots();
        executeAction(action);
        return true;
    }

    public boolean hasActiveTouchPointers() {
        BraillePhoneCanvasView braillePhoneCanvasView = this.brailleCanvasView;
        return (braillePhoneCanvasView == null || braillePhoneCanvasView.activeFingers.isEmpty()) ? false : true;
    }

    boolean isTapCommandArmed() {
        return GestureOptions.commands(this) && this.tapCommandUntil > SystemClock.uptimeMillis();
    }

    @Override // android.app.Activity, android.view.Window.Callback
    public void onWindowFocusChanged(boolean z) {
        KeyboardSetup keyboardSetup;
        super.onWindowFocusChanged(z);
        if (!z || (keyboardSetup = this.keyboardSetup) == null) {
            return;
        }
        keyboardSetup.refresh();
    }

    public void openDotPractice() {
        enterFullScreenKeyboardMode();
        BraillePhoneCanvasView braillePhoneCanvasView = this.brailleCanvasView;
        if (braillePhoneCanvasView != null) {
            braillePhoneCanvasView.startDotPractice();
        }
    }

    public void openGesturePractice() {
        enterFullScreenKeyboardMode();
        this.brailleCanvasView.prepareGesturePractice();
        this.gesturePractice = true;
        announceDotLocator("Thực hành cử chỉ. Bàn phím đọc cử chỉ và chức năng đã gán. Bấm Quay lại để thoát.");
    }

    public void openOrderedCalibration() {
        enterFullScreenKeyboardMode();
        BraillePhoneCanvasView braillePhoneCanvasView = this.brailleCanvasView;
        if (braillePhoneCanvasView != null) {
            braillePhoneCanvasView.startOrderedCalibration();
        }
    }

    public void openPositionTest() {
        enterFullScreenKeyboardMode();
        BraillePhoneCanvasView braillePhoneCanvasView = this.brailleCanvasView;
        if (braillePhoneCanvasView != null) {
            braillePhoneCanvasView.startPositionTest();
        }
    }

    public void openSingleDotAdjustment(int i) {
        enterFullScreenKeyboardMode();
        BraillePhoneCanvasView braillePhoneCanvasView = this.brailleCanvasView;
        if (braillePhoneCanvasView != null) {
            SingleDotTask.post(braillePhoneCanvasView, i);
        }
    }

    public void openTextPractice() {
        startPracticeEditor();
    }

    public void reloadLayoutProfile() {
        loadSavedSettings();
        announceDotLocator("Đã dùng bố cục đã lưu.");
    }

    public void resetEightDotGrid() {
        EightDotMode.resetPoints(this);
        announceDotLocator("Đã chuyển bố cục 8 chấm về lưới mặc định.");
    }

    public void saveOrderedCalibration(float[] fArr, float[] fArr2) {
        System.arraycopy(fArr, 0, this.calDotX, 0, 7);
        System.arraycopy(fArr2, 0, this.calDotY, 0, 7);
        this.useCalibratedPoints = true;
        this.calibrationDirty = true;
        savePhoneOptions();
    }

    public void showGrade2Help() {
        try {
            CatalogPanels.open(this, 1);
        } catch (LinkageError | RuntimeException e) {
            showBrailleError("Bảng gõ tắt", e);
        }
    }

    public void showGuide25() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Hướng dẫn sử dụng");
        builder.setMessage("1. Mở Cài đặt bàn phím để bật và chọn Bàn phím chữ nổi trong Android. Khi đã chọn, bấm dòng Đang dùng Bàn phím chữ nổi để mở lại hai bước.\n\n2. Chọn bố cục 6 hoặc 8 chấm. Mở Hiệu chuẩn từng chấm rồi đặt và nhấc ngón theo số chấm được đọc. Dùng Thử vị trí các chấm để nghe số chấm khi chạm. Bấm Quay lại để thoát.\n\n3. Trong Cài đặt cử chỉ, gán Mở chế độ lệnh chạm chấm cho một cử chỉ vuốt. Gán chức năng cho một dòng Chạm chấm hoặc Chạm tổ hợp trong chế độ lệnh. Vuốt để mở, sau đó đặt đồng thời từ một đến ba chấm và nhấc trong năm giây. Chế độ lệnh chỉ áp dụng cho lượt chạm tiếp theo.\n\n4. Gán Chuyển bảng nhập trong Cài đặt cử chỉ. Mỗi lần gọi sẽ chuyển lần lượt giữa gõ thường, Toán, Vật lý và Hóa học. Các bảng nằm riêng trên màn hình chính. Có thể bật đồng thời gõ tắt cấp 2 và cấp 3.\n\n5. Trong bảng tra cứu, chọn một mục rồi bấm Nhập thử. Tích các chấm và bấm Kiểm tra ô. Với mục có thể chỉnh sửa, chọn Sửa để mở trình sửa, hoặc nhấn giữ để mở xác nhận xóa ở bảng cho phép xóa.\n\n6. Mở Âm thanh và Rung để nghe thử và thử rung. Dùng Sao lưu và khôi phục để lưu cài đặt trước khi chuyển máy.");
        builder.setPositiveButton("Đóng", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    public void showMusicTable() {
        try {
            CatalogPanels.open(this, 2);
        } catch (LinkageError | RuntimeException e) {
            showBrailleError("Bảng âm nhạc", e);
        }
    }

    public void showScienceTable() {
        try {
            CatalogPanels.open(this, 3);
        } catch (LinkageError | RuntimeException e) {
            showBrailleError("Bảng ký hiệu Toán, Lý, Hóa", e);
        }
    }

    protected void startPracticeEditor() {
        enterFullScreenKeyboardMode();
        announceDotLocator("Ô tập riêng. Hãy gõ tiếng Việt, thử sửa và đọc lại. Bấm Quay lại khi xong.");
    }

    private interface SpeedSliderListener {
        void onValueChanged(int value);
    }

    private SeekBar addSpeedSlider(
            LinearLayout parent,
            String title,
            String unit,
            int min,
            int max,
            int value,
            SpeedSliderListener listener) {
        TextView label = new TextView(this);
        label.setTextColor(-1);
        label.setPadding(dp(8), dp(10), dp(8), dp(4));
        label.setText(title + ": " + value + " " + unit);
        parent.addView(label);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(Math.max(0, Math.min(max - min, value - min)));
        bar.setContentDescription(title);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int actual = min + progress;
                label.setText(title + ": " + actual + " " + unit);
                if (fromUser) {
                    listener.onValueChanged(actual);
                    saveMeridianSpeedSettings();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        AssistantTools.registerSlider(bar, min, max, unit, actual -> { listener.onValueChanged(actual); saveMeridianSpeedSettings(); });
        parent.addView(bar);
        return bar;
    }

    private void saveMeridianSpeedSettings() {
        this.prefs.edit()
                .putInt(BrailleSpeedSettings.KEY_LETTER_DELAY, (int) this.letterDelayMs)
                .putInt(BrailleSpeedSettings.KEY_GESTURE_DELAY, (int) this.gestureDelayMs)
                .putInt(BrailleSpeedSettings.KEY_SWIPE_DISTANCE, this.swipeDistanceDp)
                .putInt(BrailleSpeedSettings.KEY_LONG_SWIPE_DISTANCE, this.longSwipeDistanceDp)
                .putBoolean(BrailleSpeedSettings.KEY_DISTINGUISH_SWIPE_LENGTH, this.distinguishSwipeLength)
                .putBoolean("swipe_long_larger", this.distinguishSwipeLength)
                .apply();
    }

    private void showTypingSpeedSettings() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(8), dp(12), dp(18));
        scroll.addView(content);
        final SeekBar letter = addSpeedSlider(content, "Độ trễ nhập chữ", "ms",
                BrailleSpeedSettings.MIN_LETTER_DELAY_MS, BrailleSpeedSettings.MAX_LETTER_DELAY_MS,
                (int) this.letterDelayMs, value -> this.letterDelayMs = value);
        final SeekBar shortDistance = addSpeedSlider(content,
                "Khoảng cách tối thiểu để nhận vuốt", "dp",
                BrailleSpeedSettings.MIN_SWIPE_DISTANCE_DP, BrailleSpeedSettings.MAX_SWIPE_DISTANCE_DP,
                this.swipeDistanceDp, value -> this.swipeDistanceDp = value);
        final SeekBar time = addSpeedSlider(content, "Thời gian nhận cử chỉ", "ms",
                BrailleSpeedSettings.MIN_GESTURE_DELAY_MS, BrailleSpeedSettings.MAX_GESTURE_DELAY_MS,
                (int) this.gestureDelayMs, value -> this.gestureDelayMs = value);
        CheckBox distinct = new CheckBox(this);
        distinct.setText("Phân biệt vuốt ngắn và vuốt dài");
        distinct.setChecked(this.distinguishSwipeLength);
        OptionSpeech.attach(distinct, (buttonView, checked) -> {
            this.distinguishSwipeLength = checked;
            saveMeridianSpeedSettings();
            refreshGestureListView();
        });
        content.addView(distinct);
        final SeekBar longDistance = addSpeedSlider(content, "Ngưỡng vuốt dài", "dp",
                BrailleSpeedSettings.MIN_LONG_SWIPE_DISTANCE_DP,
                BrailleSpeedSettings.MAX_LONG_SWIPE_DISTANCE_DP,
                this.longSwipeDistanceDp, value -> this.longSwipeDistanceDp = value);
        Button reset = new Button(this);
        reset.setAllCaps(false);
        reset.setText("Khôi phục tốc độ mặc định");
        reset.setOnClickListener(v -> {
            this.letterDelayMs = BrailleSpeedSettings.DEFAULT_LETTER_DELAY_MS;
            this.gestureDelayMs = BrailleSpeedSettings.DEFAULT_GESTURE_DELAY_MS;
            this.swipeDistanceDp = BrailleSpeedSettings.DEFAULT_SWIPE_DISTANCE_DP;
            this.longSwipeDistanceDp = BrailleSpeedSettings.DEFAULT_LONG_SWIPE_DISTANCE_DP;
            this.distinguishSwipeLength = false;
            letter.setProgress((int) this.letterDelayMs - BrailleSpeedSettings.MIN_LETTER_DELAY_MS);
            shortDistance.setProgress(this.swipeDistanceDp - BrailleSpeedSettings.MIN_SWIPE_DISTANCE_DP);
            time.setProgress((int) this.gestureDelayMs - BrailleSpeedSettings.MIN_GESTURE_DELAY_MS);
            longDistance.setProgress(this.longSwipeDistanceDp - BrailleSpeedSettings.MIN_LONG_SWIPE_DISTANCE_DP);
            distinct.setChecked(false);
            saveMeridianSpeedSettings();
            speak("Đã khôi phục tốc độ mặc định", true);
        });
        content.addView(reset);
        new AlertDialog.Builder(this).setTitle("Tăng tốc khi nhập")
                .setView(scroll).setPositiveButton("Đóng", null).show();
    }

    private boolean handleMeridianTextAction(String actionCode) {
        String text = this.textBuffer.toString();
        if (ACT_DELETE_CHAR_AT_CURSOR.equals(actionCode)) {
            BrailleTextOperations.Range range = this.navigationState.focusedCharacter(text, this.cursorPos);
            if (range.isEmpty()) {
                speak("Không có ký tự để xóa", true);
            } else {
                String deleted = text.substring(range.start, range.end);
                this.textBuffer.delete(range.start, range.end);
                this.cursorPos = range.start;
                triggerFeedback(this.brailleCanvasView, 40L, 26, 60);
                speak("Đã xóa ký tự " + deleted, true);
            }
            this.navigationState.reset();
            return true;
        }
        if (ACT_DELETE_WORD_AT_CURSOR.equals(actionCode)) {
            BrailleTextOperations.Range range = BrailleTextOperations.wordAt(text, this.cursorPos);
            if (range.isEmpty()) {
                speak("Không có từ để xóa", true);
            } else {
                String deleted = text.substring(range.start, range.end);
                this.textBuffer.delete(range.start, range.end);
                this.cursorPos = range.start;
                triggerFeedback(this.brailleCanvasView, 55L, 26, 85);
                speak("Đã xóa từ " + deleted, true);
            }
            this.navigationState.reset();
            return true;
        }
        if (ACT_MOVE_LINE_START.equals(actionCode)) {
            this.cursorPos = BrailleTextOperations.lineStart(text, this.cursorPos);
            this.navigationState.reset();
            speak("Đầu dòng", true);
            return true;
        }
        if (ACT_MOVE_LINE_END.equals(actionCode)) {
            this.cursorPos = BrailleTextOperations.lineEnd(text, this.cursorPos);
            this.navigationState.reset();
            speak("Cuối dòng", true);
            return true;
        }
        if (ACT_CHECK_SPELLING_FULL.equals(actionCode)) {
            if (!BrailleMeridianBridge.checkSpellingFullField()) {
                speak("Chưa sẵn sàng kiểm tra chính tả tiếng Việt của Meridian.", true);
            }
            return true;
        }
        if (ACT_NEXT_SPELLING_ERROR.equals(actionCode)) {
            if (!BrailleMeridianBridge.navigateToSpellingError(true)) {
                speak("Không tìm thấy lỗi chính tả tiếp theo hoặc kiểm tra chính tả chưa bật.", true);
            }
            return true;
        }
                if (ACT_MOVE_LINE_BOUNDARY_NEXT.equals(actionCode)) {
            int pos = this.navigationState.nextLineBoundary(text, this.cursorPos);
            this.cursorPos = pos;
            int start = BrailleTextOperations.lineStart(text, pos);
            int end = BrailleTextOperations.lineEnd(text, pos);
            String line = text.substring(start, end);
            speak(line.isEmpty() ? "Dòng trống" : line, true);
            return true;
        }
        return false;
    }

    private void showBrailleError(String title, Throwable error) {
        Log.e("BrailleMain", title, error);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(error != null && error.getMessage() != null ? error.getMessage() : "Đã xảy ra lỗi.")
                .setPositiveButton("Đóng", null)
                .show();
    }

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        String str = "đọc cài đặt";
        try {
            this.prefs = getSharedPreferences(PREFS_NAME, 0);
            initDefaultMaps();
            loadSavedSettings();
            seedDefaultSymbolsOnce();
            loadEmojiSettings();
            setContentView(buildRootInterface());
            AssistantTools.consume(this, getIntent());
            switchSettingsTab(0);
            str = "cập nhật ô nhập";
            updateVirtualInputDisplay();
            try {
                initFeedbackEngines();
            } catch (LinkageError | RuntimeException e) {
                Log.w("BrailleStartup", "Audio feedback unavailable", e);
            }
        } catch (LinkageError | RuntimeException e2) {
            showBrailleError(str, e2);
        }
    }

    private void initFeedbackEngines() {
        try {
            this.vibrator = (Vibrator) getSystemService("vibrator");
        } catch (Throwable th) {
        }
        try {
            this.toneGenerator = new ToneGenerator(AudioManager.STREAM_ACCESSIBILITY, 85);
        } catch (Throwable th2) {
        }
        if (TableMode.contractions(this)) {
            Grade2Buffer.preloadAsync(this);
        }
    }

    private ScrollView buildSection6Voice() {
        ScrollView scrollView = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(12), dp(12), dp(12), dp(16));
        TextView note = new TextView(this);
        note.setText("Bàn phím chữ nổi sử dụng trực tiếp giọng nói của trình đọc màn hình Meridian.");
        layout.addView(note);
        scrollView.addView(layout);
        return scrollView;
    }

    public void triggerFeedback(View view, long j, int i, int i2) {
        triggerFeedback(view, j, i, i2, 0);
    }

    private void triggerFeedback(View view, long j, int i, int i2, int i3) {
        boolean z = this.feedbackMode == 0 || this.feedbackMode == 1;
        boolean z2 = this.feedbackMode == 0 || this.feedbackMode == 2;
        if (z) {
            vibrateForLevel(view, j);
        }
        if (z2) {
            if (i3 != 1 || !playSlot(this.capitalSlot)) {
                if (i3 != 2 || !playSlot(this.spaceSlot)) {
                    if (i3 == 0 && this.useCustomSound && this.customSoundUri != null && this.customSoundUri.length() > 0) {
                        playCustomSound();
                    } else {
                        if (this.toneGenerator == null || i < 0) {
                            return;
                        }
                        try {
                            this.toneGenerator.startTone(i, i2);
                        } catch (Throwable th) {
                        }
                    }
                }
            }
        }
    }

    public void speak(String str, boolean z) {
        if (str != null && str.length() != 0) {
            BrailleMeridianBridge.speak(str, z);
        }
    }

    private void speakTyping(String str, boolean z) {
        this.echoMode = BrailleKeyboardEchoSettings.read(this);
        this.swipeDistanceDp = BrailleSpeedSettings.swipeDistance(this.prefs);
        this.longSwipeDistanceDp = BrailleSpeedSettings.longSwipeDistance(this.prefs);
        this.distinguishSwipeLength = LongSwipeSettings.isEnabled(this);
        if (this.echoMode == TextEventFilter.PREF_ECHO_NONE
                || BrailleKeyboardEchoSettings.isTypingSilent(this.echoMode)) {
            return;
        }
        speak(str, z);
    }

    private void initDefaultMaps() {
        this.gestureNameMap.clear();
        this.gestureNameMap.put(GES_DOT1_DOWN, "Chấm 1: Vuốt Sang Phải");
        this.gestureNameMap.put(GES_DOT1_UP, "Chấm 1: Vuốt Sang Trái");
        this.gestureNameMap.put(GES_DOT1_LEFT, "Chấm 1: Vuốt Lên");
        this.gestureNameMap.put(GES_DOT1_RIGHT, "Chấm 1: Vuốt Xuống");
        this.gestureNameMap.put(GES_DOT2_DOWN, "Chấm 2: Vuốt Sang Phải");
        this.gestureNameMap.put(GES_DOT2_UP, "Chấm 2: Vuốt Sang Trái");
        this.gestureNameMap.put(GES_DOT2_LEFT, "Chấm 2: Vuốt Lên");
        this.gestureNameMap.put(GES_DOT2_RIGHT, "Chấm 2: Vuốt Xuống");
        this.gestureNameMap.put(GES_DOT3_DOWN, "Chấm 3: Vuốt Sang Phải");
        this.gestureNameMap.put(GES_DOT3_UP, "Chấm 3: Vuốt Sang Trái");
        this.gestureNameMap.put(GES_DOT3_LEFT, "Chấm 3: Vuốt Lên");
        this.gestureNameMap.put(GES_DOT3_RIGHT, "Chấm 3: Vuốt Xuống");
        this.gestureNameMap.put(GES_DOT4_DOWN, "Chấm 4: Vuốt Sang Phải");
        this.gestureNameMap.put(GES_DOT4_UP, "Chấm 4: Vuốt Sang Trái");
        this.gestureNameMap.put(GES_DOT4_LEFT, "Chấm 4: Vuốt Lên");
        this.gestureNameMap.put(GES_DOT4_RIGHT, "Chấm 4: Vuốt Xuống");
        this.gestureNameMap.put(GES_DOT5_DOWN, "Chấm 5: Vuốt Sang Phải");
        this.gestureNameMap.put(GES_DOT5_UP, "Chấm 5: Vuốt Sang Trái");
        this.gestureNameMap.put(GES_DOT5_LEFT, "Chấm 5: Vuốt Lên");
        this.gestureNameMap.put(GES_DOT5_RIGHT, "Chấm 5: Vuốt Xuống");
        this.gestureNameMap.put(GES_DOT6_DOWN, "Chấm 6: Vuốt Sang Phải");
        this.gestureNameMap.put(GES_DOT6_UP, "Chấm 6: Vuốt Sang Trái");
        this.gestureNameMap.put(GES_DOT6_LEFT, "Chấm 6: Vuốt Lên");
        this.gestureNameMap.put(GES_DOT6_RIGHT, "Chấm 6: Vuốt Xuống");
        this.gestureNameMap.put(GES_GLOBAL_DOWN_2, "Vuốt 2 ngón: Xuống Dưới");
        this.gestureNameMap.put(GES_GLOBAL_UP_2, "Vuốt 2 ngón: Lên Trên");
        this.gestureNameMap.put(GES_GLOBAL_LEFT_2, "Vuốt 2 ngón: Sang Trái");
        this.gestureNameMap.put(GES_GLOBAL_RIGHT_2, "Vuốt 2 ngón: Sang Phải");
        this.actionNameMap.clear();
        this.actionNameMap.put(ACT_SPACE, "Thêm dấu cách");
        this.actionNameMap.put(ACT_BACKSPACE, "Xóa 1 ký tự");
        this.actionNameMap.put(ACT_DELETE_WORD, "Xóa 1 từ trước con trỏ");
        this.actionNameMap.put(ACT_DELETE_CHAR_AT_CURSOR, "Xóa ký tự đang trỏ tới");
        this.actionNameMap.put(ACT_DELETE_WORD_AT_CURSOR, "Xóa từ đang trỏ tới");
        this.actionNameMap.put(ACT_MOVE_LINE_START, "Di chuyển: Về đầu dòng hiện tại");
        this.actionNameMap.put(ACT_MOVE_LINE_END, "Di chuyển: Về cuối dòng hiện tại");
        this.actionNameMap.put(ACT_MOVE_LINE_BOUNDARY_NEXT, "Di chuyển: Lần lượt đầu và cuối từng dòng");
        this.actionNameMap.put(ACT_CHECK_SPELLING_FULL, "Kiểm tra chính tả tiếng Việt toàn ô nhập");
        this.actionNameMap.put(ACT_NEXT_SPELLING_ERROR, "Nhảy tới lỗi chính tả tiếng Việt tiếp theo");
        this.actionNameMap.put(ACT_DELETE_LINE, "Xóa dòng hiện tại (Vuốt 2 lần)");
        this.actionNameMap.put(ACT_CLEAR_ALL, "Xóa toàn bộ văn bản (Vuốt 2 lần)");
        this.actionNameMap.put(ACT_ENTER, "Xuống dòng");
        this.actionNameMap.put(ACT_MOVE_CHAR_NEXT, "Ký tự tiếp theo");
        this.actionNameMap.put(ACT_MOVE_CHAR_PREV, "Ký tự trước đó");
        this.actionNameMap.put(ACT_MOVE_WORD_NEXT, "Từ tiếp theo");
        this.actionNameMap.put(ACT_MOVE_WORD_PREV, "Từ trước đó");
        this.actionNameMap.put(ACT_MOVE_LINE_NEXT, "Dòng tiếp theo");
        this.actionNameMap.put(ACT_MOVE_LINE_PREV, "Dòng trước đó");
        this.actionNameMap.put(ACT_MOVE_START, "Về đầu văn bản");
        this.actionNameMap.put(ACT_MOVE_END, "Về cuối văn bản");
        this.actionNameMap.put(ACT_READ_CHAR, "Đọc Ký tự tại con trỏ");
        this.actionNameMap.put(ACT_READ_WORD, "Đọc Từ tại con trỏ");
        this.actionNameMap.put(ACT_READ_LINE, "Đọc Dòng hiện tại");
        this.actionNameMap.put(ACT_SPEAK_TEXT, "Đọc Toàn bộ văn bản");
        this.actionNameMap.put(ACT_SPEAK_STATS, "Đọc Số ký tự, số từ, số dòng");
        this.actionNameMap.put(ACT_SET_MARK, "Đặt mốc chọn văn bản");
        this.actionNameMap.put(ACT_CYCLE_SELECTION_MENU, "Duyệt menu Sao chép / Cắt / Dán");
        this.actionNameMap.put(ACT_EXEC_SELECTION_MENU, "Thực hiện mục menu đã chọn");
        this.actionNameMap.put(ACT_TOGGLE_PRIVACY, "Bật/tắt ẩn màn hình");
        this.actionNameMap.put(ACT_TOGGLE_SPEAK_PASSWORD, "Đọc mật khẩu");
        this.actionNameMap.put(ACT_TOGGLE_AUTO_CAPITALIZE, "Viết hoa chữ cái đầu câu");
        this.actionNameMap.put(ACT_TOGGLE_CAPITALIZE_LINE, "Viết hoa chữ cái đầu dòng");
        this.actionNameMap.put(ACT_CYCLE_FEEDBACK, "Đổi chế độ phản hồi");
        this.actionNameMap.put(ACT_CYCLE_ECHO, "Đổi chế độ đọc khi gõ");
        this.actionNameMap.put(ACT_EXIT_KEYBOARD, "Đóng bàn phím");
        this.actionNameMap.put(ACT_TOGGLE_EMOJI, "Chuyển bảng chữ cái / bảng biểu tượng cảm xúc");
        this.actionNameMap.put(ACT_NONE, "Không làm gì");
        this.actionNameMap.put("LOCATE_INDEX_DOTS", "Dò vị trí chấm 1 và 4");
        this.actionNameMap.put("PLACE_DOTS_IN_ORDER", "Hiệu chuẩn từng chấm");
        this.actionNameMap.put("TOGGLE_CAPS_LOCK", "Bật hoặc tắt Caps Lock");
        this.actionNameMap.put("READ_CURSOR_CONTEXT", "Đọc quanh con trỏ");
        this.actionNameMap.put("READ_PREVIOUS_TYPED_WORD", "Đọc từ trước con trỏ");
        this.actionNameMap.put("READ_KEYBOARD_STATUS", "Đọc trạng thái bàn phím");
        this.actionNameMap.put("READ_SELECTED_TEXT", "Đọc vùng chọn");
        this.actionNameMap.put("CLEAR_TEXT_SELECTION", "Bỏ chọn văn bản");
        this.actionNameMap.put("UNDO_LAST_EDIT", "Hoàn tác chỉnh sửa");
        this.gestureNameMap.put("DOT7_UP", "Chấm 7 vuốt lên");
        this.gestureNameMap.put("DOT7_DOWN", "Chấm 7 vuốt xuống");
        this.gestureNameMap.put("DOT7_LEFT", "Chấm 7 vuốt trái");
        this.gestureNameMap.put("DOT7_RIGHT", "Chấm 7 vuốt phải");
        this.gestureNameMap.put("DOT8_UP", "Chấm 8 vuốt lên");
        this.gestureNameMap.put("DOT8_DOWN", "Chấm 8 vuốt xuống");
        this.gestureNameMap.put("DOT8_LEFT", "Chấm 8 vuốt trái");
        this.gestureNameMap.put("DOT8_RIGHT", "Chấm 8 vuốt phải");
        LinkedHashMap<String, String> linkedHashMap = this.gestureNameMap;
        ExtraSwipes.addNames(linkedHashMap);
        MultiSwipe.addNames(linkedHashMap);
        this.actionNameMap.put("ARM_TAP_COMMAND", "Mở chế độ lệnh chạm chấm");
        this.actionNameMap.put("G2_NEXT", "Gõ tắt: nghe kết quả tiếp theo");
        this.actionNameMap.put("G2_CANCEL", "Gõ tắt: hủy chuỗi");
        this.actionNameMap.put("G2_COMMIT", "Gõ tắt: chốt từ");
        this.actionNameMap.put("MOVE_LINE_START", "Về đầu dòng hiện tại");
        this.actionNameMap.put("MOVE_LINE_END", "Về cuối dòng hiện tại");
        this.actionNameMap.put("TOGGLE_GRADE2", "Bật hoặc tắt gõ tắt cấp 2");
        this.actionNameMap.put("G2_READ_BUFFER", "Gõ tắt: đọc các ô đang nhập");
        LinkedHashMap<String, String> linkedHashMap2 = this.gestureNameMap;
        ChordCommandNames.add(linkedHashMap2);
        HoldCommands.addNames(linkedHashMap2);
        this.actionNameMap.put("DELETE_CHAR_FORWARD", "Xóa ký tự sau con trỏ");
        this.actionNameMap.put("G2_PREVIOUS", "Gõ tắt: nghe kết quả trước đó");
        this.actionNameMap.put("TOGGLE_MUSIC_SYMBOLS", "Bật hoặc tắt bảng ký hiệu thanh nhạc");
        LinkedHashMap<String, String> linkedHashMap3 = this.actionNameMap;
        linkedHashMap3.put("TOGGLE_SCIENCE_SYMBOLS", "Bật hoặc tắt bảng Toán, Lý, Hóa");
        linkedHashMap3.put("SELECT_TABLE_MODE", "Chuyển bảng nhập");
        TextGestureEdits.addNames(this.actionNameMap);
        resetDefaultGestures();
        resetDefaultVietnameseBraille();
    }

    private void resetDefaultGestures() {
        this.gestureActionMap.clear();
        this.gestureActionMap.put(GES_DOT1_DOWN, ACT_MOVE_CHAR_NEXT);
        this.gestureActionMap.put(GES_DOT1_UP, ACT_MOVE_CHAR_PREV);
        this.gestureActionMap.put(GES_DOT1_LEFT, ACT_READ_CHAR);
        this.gestureActionMap.put(GES_DOT1_RIGHT, ACT_CYCLE_FEEDBACK);
        this.gestureActionMap.put(GES_DOT2_DOWN, ACT_MOVE_WORD_NEXT);
        this.gestureActionMap.put(GES_DOT2_UP, ACT_MOVE_WORD_PREV);
        this.gestureActionMap.put(GES_DOT2_LEFT, ACT_READ_WORD);
        this.gestureActionMap.put(GES_DOT2_RIGHT, ACT_CYCLE_ECHO);
        this.gestureActionMap.put(GES_DOT3_DOWN, ACT_MOVE_LINE_NEXT);
        this.gestureActionMap.put(GES_DOT3_UP, ACT_MOVE_LINE_PREV);
        this.gestureActionMap.put(GES_DOT3_LEFT, ACT_READ_LINE);
        this.gestureActionMap.put(GES_DOT3_RIGHT, ACT_TOGGLE_EMOJI);
        this.gestureActionMap.put(GES_DOT4_DOWN, ACT_SPACE);
        this.gestureActionMap.put(GES_DOT4_UP, ACT_BACKSPACE);
        this.gestureActionMap.put(GES_DOT4_LEFT, ACT_TOGGLE_PRIVACY);
        this.gestureActionMap.put(GES_DOT4_RIGHT, ACT_ENTER);
        this.gestureActionMap.put(GES_DOT5_DOWN, ACT_SPACE);
        this.gestureActionMap.put(GES_DOT5_UP, ACT_DELETE_WORD);
        this.gestureActionMap.put(GES_DOT5_LEFT, ACT_SET_MARK);
        this.gestureActionMap.put(GES_DOT5_RIGHT, ACT_EXIT_KEYBOARD);
        this.gestureActionMap.put(GES_DOT6_DOWN, ACT_CYCLE_SELECTION_MENU);
        this.gestureActionMap.put(GES_DOT6_UP, ACT_DELETE_LINE);
        this.gestureActionMap.put(GES_DOT6_LEFT, ACT_EXEC_SELECTION_MENU);
        this.gestureActionMap.put(GES_DOT6_RIGHT, ACT_SPEAK_TEXT);
        this.gestureActionMap.put(GES_GLOBAL_DOWN_1, ACT_SPACE);
        this.gestureActionMap.put(GES_GLOBAL_UP_1, ACT_BACKSPACE);
        this.gestureActionMap.put(GES_GLOBAL_LEFT_1, ACT_TOGGLE_PRIVACY);
        this.gestureActionMap.put(GES_GLOBAL_RIGHT_1, ACT_SPEAK_TEXT);
        this.gestureActionMap.put(GES_GLOBAL_DOWN_2, ACT_ENTER);
        this.gestureActionMap.put(GES_GLOBAL_UP_2, ACT_DELETE_WORD);
        this.gestureActionMap.put(GES_GLOBAL_LEFT_2, ACT_EXIT_KEYBOARD);
        this.gestureActionMap.put(GES_GLOBAL_RIGHT_2, ACT_NONE);
        MultiSwipe.addDefaults(this.gestureActionMap);
    }

    public void resetDefaultVietnameseBraille() {
        this.charToDotsMap.clear();
        this.charToDotsMap.put("a", "1");
        this.charToDotsMap.put("ă", "345");
        this.charToDotsMap.put("â", "16");
        this.charToDotsMap.put("b", "12");
        this.charToDotsMap.put("c", "14");
        this.charToDotsMap.put("d", "145");
        this.charToDotsMap.put("đ", "2346");
        this.charToDotsMap.put("e", "15");
        this.charToDotsMap.put("ê", "126");
        this.charToDotsMap.put("f", "124");
        this.charToDotsMap.put("g", "1245");
        this.charToDotsMap.put("h", "125");
        this.charToDotsMap.put("i", "24");
        this.charToDotsMap.put("j", "245");
        this.charToDotsMap.put("k", "13");
        this.charToDotsMap.put("l", "123");
        this.charToDotsMap.put("m", "134");
        this.charToDotsMap.put("n", "1345");
        this.charToDotsMap.put("o", "135");
        this.charToDotsMap.put("ô", "1456");
        this.charToDotsMap.put("ơ", "246");
        this.charToDotsMap.put("p", "1234");
        this.charToDotsMap.put("q", "12345");
        this.charToDotsMap.put("r", "1235");
        this.charToDotsMap.put("s", "234");
        this.charToDotsMap.put("t", "2345");
        this.charToDotsMap.put("u", "136");
        this.charToDotsMap.put("ư", "1256");
        this.charToDotsMap.put("v", "1236");
        this.charToDotsMap.put("w", "2456");
        this.charToDotsMap.put("x", "1346");
        this.charToDotsMap.put("y", "13456");
        this.charToDotsMap.put("z", "1356");
        this.charToDotsMap.put("dấu sắc", "35");
        this.charToDotsMap.put("dấu huyền", "56");
        this.charToDotsMap.put("dấu hỏi", "26");
        this.charToDotsMap.put("dấu ngã", "36");
        this.charToDotsMap.put("dấu nặng", "6");
        this.charToDotsMap.put("dấu viết hoa", "46");
        this.charToDotsMap.put("dấu báo số", "3456");
        this.charToDotsMap.put(",", "2");
        this.charToDotsMap.put(".", "256");
        this.charToDotsMap.put("?", "236");
        this.charToDotsMap.put("!", "235");
        this.charToDotsMap.put(":", "25");
        this.charToDotsMap.put(";", "23");
        this.charToDotsMap.put("-", "356");
        BrailleSequenceController.seedDefaultSymbols(this.charToDotsMap);
        rebuildDotsLookupMap();
    }

    private void rebuildDotsLookupMap() {
        this.dotsToCharMap.clear();
        String[] strArr = {"dấu viết hoa", "dấu báo số"};
        for (int i = 0; i < strArr.length; i++) {
            String str = this.charToDotsMap.get(strArr[i]);
            if (str != null) {
                String normalizeDotsString = normalizeDotsString(str);
                if (normalizeDotsString.length() > 0 && !this.dotsToCharMap.containsKey(normalizeDotsString)) {
                    this.dotsToCharMap.put(normalizeDotsString, strArr[i]);
                }
            }
        }
        for (Map.Entry<String, String> entry : this.charToDotsMap.entrySet()) {
            String key = entry.getKey();
            String normalize = EmojiDots.normalize(entry.getValue());
            if (normalize.length() > 0 && !this.dotsToCharMap.containsKey(normalize)) {
                this.dotsToCharMap.put(normalize, key);
            }
        }
    }

    private void loadSavedSettings() {
        String string;
        this.usePerDotGestures = SettingRead.getBoolean(this.prefs, "use_per_dot_gestures", true);
        this.slateAndStylusMode = SettingRead.getBoolean(this.prefs, "slate_and_stylus", false);
        this.invertKeyboard180 = SettingRead.getBoolean(this.prefs, "invert_180", false);
        this.autoCapitalize = SettingRead.getBoolean(this.prefs, "auto_capitalize", true);
        this.capitalizeLine = SettingRead.getBoolean(this.prefs, "capitalize_line", false);
        this.doubleSpacePeriod = SettingRead.getBoolean(this.prefs, "double_space_period", true);
        this.speakPasswordChars = SettingRead.getBoolean(this.prefs, "speak_password_chars", false);
        this.privacyScreenActive = SettingRead.getBoolean(this.prefs, "privacy_screen", false);
        this.feedbackMode = SettingsAdditions.normalizeFeedbackMode(SettingRead.getInt(this.prefs, "feedback_mode", 0));
        this.echoMode = BrailleKeyboardEchoSettings.read(this);
        this.letterDelayMs = Math.min(Math.max(SettingRead.getInt(this.prefs, "letter_delay_ms", 500), 1), 1000);
        this.gestureDelayMs = Math.min(Math.max(SettingRead.getInt(this.prefs, "gesture_delay_ms", 500), 200), 500);
        this.useCustomSound = SettingRead.getBoolean(this.prefs, "use_custom_sound", false);
        this.customSoundUri = SettingRead.getString(this.prefs, "custom_sound_uri", "");
        if (this.customSoundUri == null) {
            this.customSoundUri = "";
        }
        this.capitalSlot.uri = SettingRead.getString(this.prefs, "custom_sound_capital_uri", "");
        this.spaceSlot.uri = SettingRead.getString(this.prefs, "custom_sound_space_uri", "");
        if (this.capitalSlot.uri == null) {
            this.capitalSlot.uri = "";
        }
        if (this.spaceSlot.uri == null) {
            this.spaceSlot.uri = "";
        }
        migrateSoundsToPrivateStorage();
        this.vibrationLevel = SettingRead.getInt(this.prefs, "vibration_level", 1);
        this.useCalibratedPoints = SettingRead.getBoolean(this.prefs, "use_calibrated_points", false);
        for (int i = 1; i <= 6; i++) {
            this.calDotX[i] = SettingRead.getFloat(this.prefs, new StringBuffer().append("cal_x_").append(i).toString(), 0.0f);
            this.calDotY[i] = SettingRead.getFloat(this.prefs, new StringBuffer().append("cal_y_").append(i).toString(), 0.0f);
        }
        for (String str : this.gestureNameMap.keySet()) {
            String string2 = SettingRead.getString(this.prefs, new StringBuffer().append("ges_").append(str).toString(), (String) null);
            if (ACT_START_CALIBRATION.equals(string2)) {
                string2 = ACT_NONE;
            }
            if (string2 != null && this.actionNameMap.containsKey(string2)) {
                this.gestureActionMap.put(str, string2);
            }
        }
        String string3 = SettingRead.getString(this.prefs, "custom_char_keys", (String) null);
        if (string3 != null) {
            this.charToDotsMap.clear();
        }
        if (string3 != null && string3.length() > 0) {
            for (String str2 : string3.split("\u001f")) {
                if (str2 != null && str2.length() > 0 && (string = SettingRead.getString(this.prefs, new StringBuffer().append("char_dots_").append(str2).toString(), (String) null)) != null && string.length() > 0) {
                    this.charToDotsMap.put(str2, normalizeDotsString(string));
                }
            }
        }
        fixHyphenDotsConflict();
        ensureEmojiToggleGesture();
        rebuildDotsLookupMap();
    }

    public void savePhoneOptions() {
        SharedPreferences.Editor edit = this.prefs.edit();
        edit.putBoolean("use_per_dot_gestures", this.usePerDotGestures);
        edit.putBoolean("slate_and_stylus", this.slateAndStylusMode);
        edit.putBoolean("invert_180", this.invertKeyboard180);
        edit.putBoolean("auto_capitalize", this.autoCapitalize);
        edit.putBoolean("capitalize_line", this.capitalizeLine);
        edit.putBoolean("double_space_period", this.doubleSpacePeriod);
        edit.putBoolean("speak_password_chars", this.speakPasswordChars);
        edit.putBoolean("privacy_screen", this.privacyScreenActive);
        edit.putInt("feedback_mode", this.feedbackMode);
        edit.putInt("letter_delay_ms", (int) this.letterDelayMs);
        edit.putInt("gesture_delay_ms", (int) this.gestureDelayMs);
        if (this.calibrationDirty) {
            edit.putBoolean("use_calibrated_points", this.useCalibratedPoints);
            for (int i = 1; i <= 6; i++) {
                edit.putFloat(new StringBuffer().append("cal_x_").append(i).toString(), this.calDotX[i]);
                edit.putFloat(new StringBuffer().append("cal_y_").append(i).toString(), this.calDotY[i]);
            }
            this.calibrationDirty = false;
        }
        edit.putBoolean("use_custom_sound", this.useCustomSound);
        edit.putString("custom_sound_uri", this.customSoundUri);
        edit.putString("custom_sound_capital_uri", this.capitalSlot.uri);
        edit.putString("custom_sound_space_uri", this.spaceSlot.uri);
        edit.apply();
    }

    public void saveGestureSettings() {
        SharedPreferences.Editor edit = this.prefs.edit();
        for (Map.Entry<String, String> entry : this.gestureActionMap.entrySet()) {
            edit.putString(new StringBuffer().append("ges_").append(entry.getKey()).toString(), entry.getValue());
        }
        edit.apply();
    }

    public void resetDefaultEmoji() {
        this.emojiToDotsMap.clear();
        this.emojiToDotsMap.put("😀", "1");
        this.emojiToDotsMap.put("😂", "2");
        this.emojiToDotsMap.put("😢", "3");
        this.emojiToDotsMap.put("😡", "4");
        this.emojiToDotsMap.put("👍", "5");
        this.emojiToDotsMap.put("❤️", "6");
        EmojiPack23.addMissing(this.emojiToDotsMap);
    }

    public String describeEmoji(String str) {
        String label = EmojiPack23.label(str);
        return label != null ? label : "😀".equals(str) ? "mặt cười" : "😂".equals(str) ? "cười ra nước mắt" : "😢".equals(str) ? "mặt khóc" : "😡".equals(str) ? "mặt giận dữ" : "👍".equals(str) ? "giơ ngón cái, thích" : ("❤️".equals(str) || "❤".equals(str)) ? "trái tim" : str;
    }

    private String emojiLabel(String str) {
        String describeEmoji = describeEmoji(str);
        return describeEmoji.equals(str) ? str : new StringBuffer().append(new StringBuffer().append(describeEmoji).append(" ").toString()).append(str).toString();
    }

    private void loadEmojiSettings() {
        String string;
        resetDefaultEmoji();
        String string2 = SettingRead.getString(this.prefs, "emoji_keys", (String) null);
        if (string2 != null) {
            this.emojiToDotsMap.clear();
            if (string2.length() > 0) {
                for (String str : string2.split("\u001f")) {
                    if (str != null && str.length() > 0 && (string = SettingRead.getString(this.prefs, new StringBuffer().append("emoji_dots_").append(str).toString(), (String) null)) != null && string.length() > 0) {
                        String normalize = EmojiDots.normalize(string);
                        if (normalize.length() > 0) {
                            this.emojiToDotsMap.put(str, normalize);
                        }
                    }
                }
            }
        }
        SharedPreferences sharedPreferences = this.prefs;
        if (sharedPreferences != null && !SettingRead.getBoolean(sharedPreferences, "emoji_pack_25_applied", false)) {
            EmojiPack23.addMissing(this.emojiToDotsMap);
            saveEmojiSettings();
            SharedPreferences.Editor edit = sharedPreferences.edit();
            edit.putBoolean("emoji_pack_25_applied", true);
            edit.apply();
        }
        rebuildDotsLookupMap();
    }

    public void saveEmojiSettings() {
        SharedPreferences.Editor edit = this.prefs.edit();
        StringBuilder sb = new StringBuilder();
        boolean z = true;
        for (Map.Entry<String, String> entry : this.emojiToDotsMap.entrySet()) {
            if (!z) {
                sb.append("\u001f");
            }
            z = false;
            sb.append(entry.getKey());
            edit.putString(new StringBuffer().append("emoji_dots_").append(entry.getKey()).toString(), entry.getValue());
        }
        edit.putString("emoji_keys", sb.toString());
        edit.apply();
    }

    public String findEmojiDotsConflict(String str, String str2) {
        for (Map.Entry<String, String> entry : this.emojiToDotsMap.entrySet()) {
            if (!entry.getKey().equals(str2) && str.equals(EmojiDots.normalize(entry.getValue()))) {
                return entry.getKey();
            }
        }
        return (String) null;
    }

    private void ensureEmojiToggleGesture() {
        if (!this.gestureActionMap.containsValue(ACT_TOGGLE_EMOJI) && ACT_SPEAK_STATS.equals(this.gestureActionMap.get(GES_DOT3_RIGHT))) {
            this.gestureActionMap.put(GES_DOT3_RIGHT, ACT_TOGGLE_EMOJI);
        }
    }

    private LinearLayout buildSection7Emoji() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText("Bảng biểu tượng cảm xúc hoạt động độc lập với bảng chữ cái: cùng một số chấm có thể là chữ ở bảng chữ cái và là biểu tượng ở bảng này. Khi gõ, dùng cử chỉ Chuyển bảng chữ cái / bảng biểu tượng cảm xúc (mặc định: Chấm 3 vuốt xuống) để chuyển qua lại. Bấm vào biểu tượng để sửa số chấm, nhấn giữ để xóa:");
        textView.setTextColor(-3355444);
        textView.setTextSize(2, 14);
        textView.setPadding(0, 0, 0, dp(4));
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        Button button = new Button(this);
        button.setText("+ Thêm biểu tượng mới");
        button.setAllCaps(false);
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.showAddEmojiDialog();
            }
        });
        Button button2 = new Button(this);
        button2.setText("Khôi phục mặc định");
        button2.setAllCaps(false);
        button2.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.resetDefaultEmoji();
                MainActivity.this.saveEmojiSettings();
                MainActivity.this.refreshEmojiListView();
                MainActivity.this.speak("Đã khôi phục bảng biểu tượng cảm xúc mặc định", true);
            }
        });
        linearLayout2.addView(button, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout2.addView(button2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout2);
        Button button3 = new Button(this);
        button3.setText("Xuất ra tệp (lưu vào Download)");
        button3.setAllCaps(false);
        button3.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.exportEmojiToFile();
            }
        });
        Button button4 = new Button(this);
        button4.setText("Nhập từ tệp");
        button4.setAllCaps(false);
        button4.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.importEmojiFromFile();
            }
        });
        new LinearLayout.LayoutParams(-1, -2);
        new LinearLayout.LayoutParams(-1, -2);
        this.lvEmoji = new ListView(this);
        this.emojiListAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, this.emojiDisplayList) {


            @Override // android.widget.ArrayAdapter, android.widget.Adapter
            public View getView(int i, View view, ViewGroup viewGroup) {
                View view2 = super.getView(i, view, viewGroup);
                TextView textView2 = (TextView) view2.findViewById(android.R.id.text1);
                textView2.setTextColor(-1);
                textView2.setTextSize(2, 16);
                return view2;
            }
        };
        this.lvEmoji.setAdapter((ListAdapter) this.emojiListAdapter);
        this.lvEmoji.setOnItemClickListener(new AdapterView.OnItemClickListener() {


            @Override // android.widget.AdapterView.OnItemClickListener
            public void onItemClick(AdapterView<?> adapterView, View view, int i, long j) {
                if (i < 0 || i >= MainActivity.this.emojiKeysList.size()) {
                    return;
                }
                MainActivity.this.showEditEmojiDotsDialog((String) MainActivity.this.emojiKeysList.get(i));
            }
        });
        this.lvEmoji.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {


            @Override // android.widget.AdapterView.OnItemLongClickListener
            public boolean onItemLongClick(AdapterView<?> adapterView, View view, int i, long j) {
                if (i >= 0 && i < MainActivity.this.emojiKeysList.size()) {
                    MainActivity.this.showDeleteEmojiDialog((String) MainActivity.this.emojiKeysList.get(i));
                }
                return true;
            }
        });
        linearLayout.addView(this.lvEmoji, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        refreshEmojiListView();
        return linearLayout;
    }

    public void refreshEmojiListView() {
        this.emojiKeysList.clear();
        this.emojiDisplayList.clear();
        for (Map.Entry<String, String> entry : this.emojiToDotsMap.entrySet()) {
            this.emojiKeysList.add(entry.getKey());
            this.emojiDisplayList.add(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Biểu tượng: ").append(emojiLabel(entry.getKey())).toString()).append("\nChấm: ").toString()).append(entry.getValue()).toString());
        }
        if (this.emojiListAdapter != null) {
            this.emojiListAdapter.notifyDataSetChanged();
        }
    }

    public void showAddEmojiDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(16), dp(8), dp(16), dp(8));
        EditText editText = new EditText(this);
        editText.setHint("Nhập biểu tượng cảm xúc (ví dụ: 😎)");
        linearLayout.addView(editText);
        EditText editText2 = new EditText(this);
        editText2.setHint("Nhập số chấm từ 1 đến 8 (ví dụ: 12)");
        editText2.setInputType(2);
        linearLayout.addView(editText2);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Thêm biểu tượng mới");
        builder.setView(linearLayout);
        builder.setPositiveButton("Lưu", (DialogInterface.OnClickListener) null);
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        AlertDialog create = builder.create();
        create.show();
        create.getButton(-1).setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                String trim = editText.getText().toString().trim();
                MainActivity mainActivity = MainActivity.this;
                String normalize = EmojiDots.normalize(editText2.getText().toString().trim());
                if (trim.length() == 0 || normalize.length() == 0) {
                    Toast.makeText(MainActivity.this, "Vui lòng nhập đầy đủ biểu tượng và số chấm!", 0).show();
                    return;
                }
                if (trim.length() > 16) {
                    Toast.makeText(MainActivity.this, "Biểu tượng quá dài, chỉ nhập một biểu tượng!", 0).show();
                    return;
                }
                String findEmojiDotsConflict = MainActivity.this.findEmojiDotsConflict(normalize, trim);
                if (findEmojiDotsConflict != null) {
                    String stringBuffer = new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Không thể thêm '").append(MainActivity.this.describeEmoji(trim)).toString()).append("': tổ hợp chấm ").toString()).append(normalize).toString()).append(" đã được dùng cho '").toString()).append(MainActivity.this.describeEmoji(findEmojiDotsConflict)).toString()).append("'. Hãy nhập tổ hợp khác.").toString();
                    MainActivity.this.speak(stringBuffer, true);
                    Toast.makeText(MainActivity.this, stringBuffer, 1).show();
                } else {
                    MainActivity.this.emojiToDotsMap.put(trim, normalize);
                    MainActivity.this.saveEmojiSettings();
                    MainActivity.this.refreshEmojiListView();
                    create.dismiss();
                    MainActivity.this.speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Đã thêm ").append(MainActivity.this.describeEmoji(trim)).toString()).append(" với chấm ").toString()).append(normalize).toString(), true);
                }
            }
        });
    }

    public void showEditEmojiDotsDialog(String str) {
        String str2 = this.emojiToDotsMap.get(str);
        String describeEmoji = describeEmoji(str);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(new StringBuffer().append("Sửa số chấm cho: ").append(emojiLabel(str)).toString());
        builder.setMessage(new StringBuffer().append(new StringBuffer().append("Bạn muốn nhập số chấm nào cho '").append(describeEmoji).toString()).append("'? (Chỉ nhập các số từ 1 đến 8, ví dụ: 12)").toString());
        EditText editText = new EditText(this);
        editText.setInputType(2);
        editText.setText(str2 != null ? str2 : "");
        editText.setSelection(editText.getText().length());
        builder.setView(editText);
        builder.setPositiveButton("Lưu", (DialogInterface.OnClickListener) null);
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        AlertDialog create = builder.create();
        create.show();
        create.getButton(-1).setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity mainActivity = MainActivity.this;
                String normalize = EmojiDots.normalize(editText.getText().toString().trim());
                if (normalize.length() != 0) {
                    String findEmojiDotsConflict = MainActivity.this.findEmojiDotsConflict(normalize, str);
                    if (findEmojiDotsConflict != null) {
                        String stringBuffer = new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Không thể dùng: tổ hợp chấm ").append(normalize).toString()).append(" đã được dùng cho '").toString()).append(MainActivity.this.describeEmoji(findEmojiDotsConflict)).toString()).append("'. Hãy nhập tổ hợp khác.").toString();
                        MainActivity.this.speak(stringBuffer, true);
                        Toast.makeText(MainActivity.this, stringBuffer, 1).show();
                        return;
                    } else {
                        MainActivity.this.emojiToDotsMap.put(str, normalize);
                        MainActivity.this.saveEmojiSettings();
                        MainActivity.this.refreshEmojiListView();
                        create.dismiss();
                        MainActivity.this.speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Đã lưu ").append(describeEmoji).toString()).append(" là chấm ").toString()).append(normalize).toString(), true);
                        return;
                    }
                }
                MainActivity.this.speak("Số chấm không hợp lệ, hãy nhập từ 1 đến 8", true);
                Toast.makeText(MainActivity.this, "Chỉ nhập các số từ 1 đến 8!", 0).show();
            }
        });
    }

    public void showDeleteEmojiDialog(String str) {
        String str2 = this.emojiToDotsMap.get(str);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(new StringBuffer().append("Xóa biểu tượng: ").append(emojiLabel(str)).toString());
        builder.setMessage(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Bạn có chắc muốn xóa '").append(describeEmoji(str)).toString()).append("' (chấm ").toString()).append(str2 != null ? str2 : "").toString()).append(") khỏi bảng biểu tượng không?").toString());
        builder.setPositiveButton("Xóa", new DialogInterface.OnClickListener() {


            @Override // android.content.DialogInterface.OnClickListener
            public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.emojiToDotsMap.remove(str);
                MainActivity.this.saveEmojiSettings();
                MainActivity.this.refreshEmojiListView();
                MainActivity.this.speak(new StringBuffer().append(new StringBuffer().append("Đã xóa ").append(MainActivity.this.describeEmoji(str)).toString()).append(" khỏi bảng biểu tượng").toString(), true);
            }
        });
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    private String buildEmojiExportText() {
        StringBuilder sb = new StringBuilder();
        sb.append(EMOJI_EXPORT_HEADER).append("\n");
        for (Map.Entry<String, String> entry : this.emojiToDotsMap.entrySet()) {
            String key = entry.getKey();
            if (key != null && key.length() != 0 && key.indexOf(10) < 0 && key.indexOf(13) < 0 && key.indexOf(61) < 0) {
                String normalize = EmojiDots.normalize(entry.getValue());
                if (normalize.length() != 0) {
                    sb.append(key).append("=").append(normalize).append("\n");
                }
            }
        }
        return sb.toString();
    }

    private LinkedHashMap<String, String> parseEmojiExportText(String str) {
        if (str == null) {
            return (LinkedHashMap) null;
        }
        String[] split = str.split("\\r?\\n");
        LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<>();
        boolean z = false;
        for (String str2 : split) {
            String trim = str2.trim();
            if (trim.length() != 0) {
                if (!z) {
                    if (trim.equals(EMOJI_EXPORT_HEADER)) {
                        z = true;
                    }
                } else {
                    int lastIndexOf = trim.lastIndexOf(61);
                    if (lastIndexOf > 0) {
                        String substring = trim.substring(0, lastIndexOf);
                        String normalize = EmojiDots.normalize(trim.substring(lastIndexOf + 1));
                        if (substring.length() != 0 && normalize.length() != 0) {
                            linkedHashMap.put(substring, normalize);
                        }
                    }
                }
            }
        }
        return (!z || linkedHashMap.isEmpty()) ? (LinkedHashMap) null : linkedHashMap;
    }

    public void exportEmojiToFile() {
        try {
            Intent intent = new Intent("android.intent.action.CREATE_DOCUMENT");
            intent.addCategory("android.intent.category.OPENABLE");
            intent.setType("text/plain");
            intent.putExtra("android.intent.extra.TITLE", "BangBieuTuongBraille.txt");
            startActivityForResult(intent, REQUEST_EXPORT_EMOJI_FILE);
            speak("Hãy chọn thư mục Download hoặc nơi muốn lưu tệp, rồi bấm Lưu", true);
        } catch (Throwable th) {
            speak("Không mở được hộp thoại lưu tệp", true);
            Toast.makeText(this, "Không mở được hộp thoại lưu tệp", 1).show();
        }
    }

    private void writeEmojiToUri(Uri uri) {
        OutputStream outputStream = (OutputStream) null;
        try {
            try {
                outputStream = getContentResolver().openOutputStream(uri);
            } catch (Throwable th) {
                if (outputStream != null) {
                    try {
                        outputStream.close();
                    } catch (Throwable th2) {
                    }
                }
                throw th;
            }
        } catch (Throwable th3) {
            speak("Không lưu được tệp", true);
            Toast.makeText(this, "Không lưu được tệp", 1).show();
        }
        try {
            if (outputStream == null) {
                throw new IOException("Không mở được luồng ghi");
            }
            outputStream.write(buildEmojiExportText().getBytes("UTF-8"));
            outputStream.flush();
            speak("Đã lưu tệp bảng biểu tượng cảm xúc. Bạn có thể mở thư mục chứa tệp để chia sẻ.", true);
            Toast.makeText(this, "Đã lưu tệp bảng biểu tượng cảm xúc", 1).show();
        } catch (Throwable th5) {
            speak("Không lưu được tệp", true);
            Toast.makeText(this, "Không lưu được tệp", 1).show();
        } finally {
            if (outputStream != null) {
                try {
                    outputStream.close();
                } catch (Throwable th4) {
                }
            }
        }
    }

    public void importEmojiFromFile() {
        try {
            Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
            intent.addCategory("android.intent.category.OPENABLE");
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_IMPORT_EMOJI_FILE);
            speak("Hãy chọn tệp bảng biểu tượng cảm xúc đã lưu", true);
        } catch (Throwable th) {
            speak("Không mở được hộp thoại chọn tệp", true);
            Toast.makeText(this, "Không mở được hộp thoại chọn tệp", 1).show();
        }
    }

    private void handleImportedEmojiFile(Uri uri) {
        String readTextFromUri = readTextFromUri(uri);
        if (readTextFromUri == null) {
            speak("Không đọc được tệp", true);
            Toast.makeText(this, "Không đọc được tệp", 1).show();
            return;
        }
        if (readTextFromUri.length() > 0 && readTextFromUri.charAt(0) == 65279) {
            readTextFromUri = readTextFromUri.substring(1);
        }
        LinkedHashMap<String, String> parseEmojiExportText = parseEmojiExportText(readTextFromUri);
        if (parseEmojiExportText != null) {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Nhập bảng biểu tượng từ tệp");
            builder.setMessage(new StringBuffer().append(new StringBuffer().append("Tệp có ").append(parseEmojiExportText.size()).toString()).append(" biểu tượng. Chọn Gộp để giữ các biểu tượng hiện có, hoặc Thay thế toàn bộ để dùng đúng bảng trong tệp. Biểu tượng nào trùng tổ hợp chấm sẽ bị bỏ qua.").toString());
            builder.setPositiveButton("Gộp", new DialogInterface.OnClickListener() {


                @Override // android.content.DialogInterface.OnClickListener
                public void onClick(DialogInterface dialogInterface, int i) {
                    MainActivity.this.applyImportedEmoji(parseEmojiExportText, false);
                }
            });
            builder.setNeutralButton("Thay thế toàn bộ", new DialogInterface.OnClickListener() {


                @Override // android.content.DialogInterface.OnClickListener
                public void onClick(DialogInterface dialogInterface, int i) {
                    MainActivity.this.applyImportedEmoji(parseEmojiExportText, true);
                }
            });
            builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
            builder.show();
            return;
        }
        speak("Tệp không đúng định dạng bảng biểu tượng cảm xúc", true);
        Toast.makeText(this, "Tệp không đúng định dạng bảng biểu tượng cảm xúc!", 1).show();
    }

    public void applyImportedEmoji(LinkedHashMap<String, String> linkedHashMap, boolean z) {
        if (linkedHashMap == null || linkedHashMap.isEmpty()) {
            speak("Dữ liệu bảng biểu tượng không hợp lệ", true);
            Toast.makeText(this, "Dữ liệu không đúng định dạng bảng biểu tượng!", 1).show();
            return;
        }
        if (z) {
            this.emojiToDotsMap.clear();
        }
        int i = 0;
        int i2 = 0;
        for (Map.Entry<String, String> entry : linkedHashMap.entrySet()) {
            if (findEmojiDotsConflict(entry.getValue(), entry.getKey()) != null) {
                i2++;
            } else {
                this.emojiToDotsMap.put(entry.getKey(), entry.getValue());
                i++;
            }
        }
        saveEmojiSettings();
        refreshEmojiListView();
        String stringBuffer = new StringBuffer().append(new StringBuffer().append(z ? "Đã thay thế bảng biểu tượng bằng " : "Đã gộp thêm ").append(i).toString()).append(" biểu tượng").toString();
        if (i2 > 0) {
            stringBuffer = new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(stringBuffer).append(". Bỏ qua ").toString()).append(i2).toString()).append(" biểu tượng vì trùng tổ hợp chấm").toString();
        }
        speak(stringBuffer, true);
    }

    public void saveAlphabetSettings() {
        SharedPreferences.Editor edit = this.prefs.edit();
        StringBuilder sb = new StringBuilder();
        boolean z = true;
        for (Map.Entry<String, String> entry : this.charToDotsMap.entrySet()) {
            if (!z) {
                sb.append("\u001f");
            }
            z = false;
            sb.append(entry.getKey());
            edit.putString(new StringBuffer().append("char_dots_").append(entry.getKey()).toString(), entry.getValue());
        }
        edit.putString("custom_char_keys", sb.toString());
        edit.apply();
        rebuildDotsLookupMap();
    }

    private View buildRootInterface() {
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.setBackgroundColor(Color.parseColor("#121212"));
        frameLayout.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
        this.mainScreenContainer = buildMainScreen();
        this.fullScreenKeyboardContainer = buildFullScreenKeyboard();
        this.fullScreenKeyboardContainer.setVisibility(8);
        frameLayout.addView(this.mainScreenContainer, new FrameLayout.LayoutParams(-1, -1));
        frameLayout.addView(this.fullScreenKeyboardContainer, new FrameLayout.LayoutParams(-1, -1));
        return frameLayout;
    }

    private LinearLayout buildMainScreen() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        EditText editText = new EditText(this);
        this.testInputField = editText;
        editText.setHint("Nhập thử tại đây");
        editText.setInputType(131073);
        editText.setMinLines(2);
        editText.setSaveEnabled(false);
        linearLayout.addView(editText, new LinearLayout.LayoutParams(-1, -2));
        Button button = new Button(this);
        button.setText("Xóa nội dung");
        button.setAllCaps(false);
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.clearTestInput();
            }
        });
        linearLayout.addView(button, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        linearLayout2.setPadding(0, 0, 0, dp(6));
        this.btnTabGesture = createTabButton("Cài đặt cử chỉ");
        this.btnTabAlphabet = createTabButton("Cài đặt bảng chữ và kí hiệu");
        this.btnTabPhoneOptions = createTabButton("Cài đặt bàn phím");
        this.btnTabSound = createTabButton("Âm thanh và Rung");
        this.btnTabVoice = createTabButton("Cài đặt giọng nói");
        this.btnTabEmoji = createTabButton("Cài đặt biểu tượng");
        this.btnTabGesture.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(1);
                MainActivity.this.speak("Cài đặt cử chỉ. Bấm vào từng cử chỉ để chọn chức năng. Bấm nút quay lại để trở về menu.", true);
            }
        });
        this.btnTabAlphabet.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(2);
                MainActivity.this.speak("Cài đặt bảng chữ cái chữ nổi tiếng Việt. Bấm vào chữ để sửa số chấm, nhấn giữ để xóa. Bấm nút quay lại để trở về menu.", true);
            }
        });
        this.btnTabPhoneOptions.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(3);
                MainActivity.this.speak("Cài đặt bàn phím và nhập liệu, gồm độ trễ viết chữ, độ trễ cử chỉ và các tùy chọn khác. Bấm nút quay lại để trở về menu.", true);
            }
        });
        this.btnTabSound.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(4);
                MainActivity.this.speak("Âm thanh và Rung. Gồm hai mục: Thiết lập âm thanh và Chọn mức độ rung. Bấm nút quay lại để trở về menu.", true);
            }
        });
        linearLayout2.addView(this.btnTabPhoneOptions, new LinearLayout.LayoutParams(-1, -2));
        this.btnTabVoice.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(5);
                MainActivity.this.speak("Cài đặt giọng nói. Chọn công cụ giọng nói trước, sau đó chọn giọng đọc, rồi bấm Lưu. Bấm nút quay lại để trở về menu.", true);
            }
        });
        linearLayout2.addView(this.btnTabSound, new LinearLayout.LayoutParams(-1, -2));
        this.btnTabEmoji.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(6);
                MainActivity.this.speak("Cài đặt biểu tượng cảm xúc. Bấm vào biểu tượng để sửa số chấm, nhấn giữ để xóa. Bấm nút quay lại để trở về menu.", true);
            }
        });
        linearLayout2.addView(this.btnTabEmoji, new LinearLayout.LayoutParams(-1, -2));
        linearLayout2.addView(this.btnTabGesture, new LinearLayout.LayoutParams(-1, -2));
        linearLayout2.addView(this.btnTabAlphabet, new LinearLayout.LayoutParams(-1, -2));
        linearLayout.addView(linearLayout2);
        this.sectionGestureLayout = buildSection2Gestures();
        this.sectionAlphabetLayout = buildSection3Alphabet();
        this.sectionPhoneOptionsLayout = buildSection4PhoneOptions();
        this.sectionSoundLayout = buildSection5Sound();
        this.sectionSoundMenuLayout = buildSection4SoundMenu();
        this.sectionVibrationLayout = buildSection8Vibration();
        this.sectionVoiceLayout = buildSection6Voice();
        this.sectionEmojiLayout = buildSection7Emoji();
        this.tabContentHolder = new FrameLayout(this);
        Grade2HelpButton.addTo(this, linearLayout);
        MusicTableButton.addTo(this, linearLayout);
        CatalogPanels.addMainButtons(this, linearLayout);
        this.tabContentHolder.addView(this.sectionGestureLayout, new FrameLayout.LayoutParams(-1, -1));
        this.tabContentHolder.addView(this.sectionAlphabetLayout, new FrameLayout.LayoutParams(-1, -1));
        this.tabContentHolder.addView(this.sectionPhoneOptionsLayout, new FrameLayout.LayoutParams(-1, -1));
        this.tabContentHolder.addView(this.sectionSoundLayout, new FrameLayout.LayoutParams(-1, -1));
        this.tabContentHolder.addView(this.sectionSoundMenuLayout, new FrameLayout.LayoutParams(-1, -1));
        this.tabContentHolder.addView(this.sectionVibrationLayout, new FrameLayout.LayoutParams(-1, -1));
        this.tabContentHolder.addView(this.sectionVoiceLayout, new FrameLayout.LayoutParams(-1, -1));
        this.tabContentHolder.addView(this.sectionEmojiLayout, new FrameLayout.LayoutParams(-1, -1));
        Button btnMeridianBackup = createTabButton("Sao lưu và khôi phục (Meridian)");
        btnMeridianBackup.setOnClickListener(view -> {
            if (!BrailleMeridianBridge.openBackupSettings(MainActivity.this)) {
                speak("Không mở được màn hình Sao lưu của Meridian.", true);
            }
        });
        linearLayout.addView(btnMeridianBackup, new LinearLayout.LayoutParams(-1, -2));
        GuideButton25.addTo(this, linearLayout);
        return wrapMainContent(linearLayout);
    }

    private Button createTabButton(String str) {
        Button button = new Button(this);
        button.setText(str);
        button.setAllCaps(false);
        button.setTextColor(-1);
        button.setTextSize(2, 13);
        return button;
    }

    private FrameLayout buildFullScreenKeyboard() {
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.setBackgroundColor(-16777216);
        this.brailleCanvasView = new BraillePhoneCanvasView(this, this);
        this.brailleCanvasView.setContentDescription("Bàn phím chữ nổi");
        frameLayout.addView(this.brailleCanvasView, new FrameLayout.LayoutParams(-1, -1));
        return frameLayout;
    }

    private ScrollView buildSection4SoundMenu() {
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(6), dp(6), dp(6), dp(16));
        DotLocatorSettings.addCheckBox(this, linearLayout);
        TextView textView = new TextView(this);
        textView.setText("Chọn một mục để thiết lập:");
        textView.setTextColor(-3355444);
        textView.setTextSize(2, 14);
        textView.setPadding(0, 0, 0, dp(8));
        linearLayout.addView(textView);
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText("Thiết lập âm thanh");
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(7);
                MainActivity.this.speak("Thiết lập âm thanh. Chọn tệp âm thanh từ quản lý tệp tin để phát khi nhập liệu, hoặc dùng âm thanh hệ thống mặc định. Bấm nút quay lại để trở về menu Âm thanh và Rung.", true);
            }
        });
        SettingsAdditions.addPreview(linearLayout, button, "Nghe thử", new AnonymousClass100000035(this));
        Button button2 = new Button(this);
        button2.setAllCaps(false);
        button2.setText("Chọn mức độ rung");
        button2.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.switchSettingsTab(8);
                MainActivity.this.speak("Chọn mức độ rung: nhẹ, trung bình hoặc mạnh. Bấm nút quay lại để trở về menu Âm thanh và Rung.", true);
            }
        });
        SettingsAdditions.addPreview(linearLayout, button2, "Thử rung", new AnonymousClass100000033(this));
        scrollView.addView(linearLayout);
        return scrollView;
    }

    private ScrollView buildSection8Vibration() {
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(6), dp(6), dp(6), dp(16));
        TextView textView = new TextView(this);
        this.vibrationStatusText = textView;
        textView.setTextColor(-3355444);
        textView.setTextSize(2, 14);
        textView.setPadding(0, 0, 0, dp(8));
        linearLayout.addView(textView);
        this.rgVibrationLevel = new RadioGroup(this);
        String[] strArr = {"Mức độ rung nhẹ", "Mức độ rung trung bình", "Mức độ rung mạnh"};
        for (int i = 0; i < strArr.length; i++) {
            RadioButton radioButton = new RadioButton(this);
            radioButton.setId(7101 + i);
            radioButton.setText(strArr[i]);
            radioButton.setTextColor(-1);
            radioButton.setTextSize(2, 16);
            radioButton.setPadding(dp(8), dp(12), dp(8), dp(12));
            this.rgVibrationLevel.addView(radioButton);
        }
        this.rgVibrationLevel.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {


            @Override // android.widget.RadioGroup.OnCheckedChangeListener
            public void onCheckedChanged(RadioGroup radioGroup, int i2) {
                int i3 = i2 - 7101;
                if (i3 >= 0 && i3 <= 2 && i3 != MainActivity.this.vibrationLevel) {
                    MainActivity.this.vibrationLevel = i3;
                    MainActivity.this.prefs.edit().putInt("vibration_level", MainActivity.this.vibrationLevel).apply();
                    MainActivity.this.vibrateForLevel(radioGroup, 60L);
                    MainActivity.this.speak(new StringBuffer().append("Đã chọn ").append(MainActivity.this.vibrationLevelName(MainActivity.this.vibrationLevel)).toString(), true);
                }
            }
        });
        linearLayout.addView(this.rgVibrationLevel);
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText("Thử rung");
        button.setOnClickListener(new AnonymousClass100000033(this));
        linearLayout.addView(button);
        refreshVibrationSection();
        scrollView.addView(linearLayout);
        return scrollView;
    }

    /* renamed from: com.Braille.MainActivity$100000033, reason: invalid class name */
    class AnonymousClass100000033 implements View.OnClickListener {
        private final MainActivity this$0;

        AnonymousClass100000033(MainActivity mainActivity) {
            this.this$0 = mainActivity;
        }

        @Override // android.view.View.OnClickListener
        public void onClick(View view) {
            this.this$0.vibrateForLevel(view, 60L);
            if (this.this$0.feedbackMode < 2) {
                this.this$0.speak(this.this$0.vibrationLevelName(this.this$0.vibrationLevel), true);
            } else {
                this.this$0.speak("Phản hồi rung khi gõ đang tắt.", true);
            }
        }
    }

    public String vibrationLevelName(int i) {
        return i == 0 ? "mức độ rung nhẹ" : i == 2 ? "mức độ rung mạnh" : "mức độ rung trung bình";
    }

    private void refreshVibrationSection() {
        this.vibrationLevel = SettingRead.getInt(this.prefs, "vibration_level", 1);
        refreshVibrationStatus();
        if (this.rgVibrationLevel != null) {
            this.rgVibrationLevel.check(7101 + this.vibrationLevel);
        }
    }

    public void vibrateForLevel(View view, long j) {
        if (view != null) {
            try {
                view.performHapticFeedback(this.vibrationLevel == 0 ? 3 : 0, 3);
            } catch (Throwable th) {
            }
        }
        if (this.vibrator == null || j <= 0) {
            return;
        }
        long j2 = j;
        if (this.vibrationLevel == 0) {
            j2 = Math.max(12L, j / 2);
        } else if (this.vibrationLevel == 2) {
            j2 = Math.min(500L, j * 3);
        }
        try {
            this.vibrator.vibrate(j2);
        } catch (Throwable th2) {
        }
    }

    private ScrollView buildSection5Sound() {
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(6), dp(6), dp(6), dp(16));
        TextView textView = new TextView(this);
        textView.setText("Chọn một tệp âm thanh từ quản lý tệp tin để phát mỗi khi gõ. Nếu không chọn, ứng dụng dùng âm thanh hệ thống mặc định.");
        textView.setTextColor(-3355444);
        textView.setTextSize(2, 14);
        textView.setPadding(0, 0, 0, dp(8));
        linearLayout.addView(textView);
        this.tvCustomSoundName = new TextView(this);
        this.tvCustomSoundName.setTextColor(-1);
        this.tvCustomSoundName.setTextSize(2, 16);
        this.tvCustomSoundName.setPadding(0, 0, 0, dp(8));
        linearLayout.addView(this.tvCustomSoundName);
        updateCustomSoundLabel();
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText("Chọn tệp âm thanh từ quản lý tệp tin");
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.pickCustomSound();
            }
        });
        linearLayout.addView(button);
        Button button2 = new Button(this);
        button2.setAllCaps(false);
        button2.setText("Nghe thử âm thanh khi gõ");
        button2.setOnClickListener(new AnonymousClass100000035(this));
        linearLayout.addView(button2);
        Button button3 = new Button(this);
        button3.setAllCaps(false);
        button3.setText("Dùng lại âm thanh hệ thống mặc định");
        button3.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.useSystemSoundAgain();
            }
        });
        linearLayout.addView(button3);
        addSoundSlotControls(linearLayout, 1, "Âm thanh khi viết hoa");
        addSoundSlotControls(linearLayout, 2, "Âm thanh khi viết dấu cách");
        scrollView.addView(linearLayout);
        return scrollView;
    }

    /* renamed from: com.Braille.MainActivity$100000035, reason: invalid class name */
    class AnonymousClass100000035 implements View.OnClickListener {
        private final MainActivity this$0;

        AnonymousClass100000035(MainActivity mainActivity) {
            this.this$0 = mainActivity;
        }

        @Override // android.view.View.OnClickListener
        public void onClick(View view) {
            this.this$0.previewTypingSound();
        }
    }

    private String copySoundToPrivateStorage(Uri uri, String str) {
        InputStream inputStream = (InputStream) null;
        FileOutputStream fileOutputStream = (FileOutputStream) null;
        try {
            try {
                File file = new File(getFilesDir(), new StringBuffer().append("sounds_").append(str).toString());
                if (!file.exists()) {
                    file.mkdirs();
                }
                File[] listFiles = file.listFiles();
                if (listFiles != null) {
                    for (File file2 : listFiles) {
                        file2.delete();
                    }
                }
                String soundDisplayName = getSoundDisplayName(uri);
                if (soundDisplayName == null || soundDisplayName.length() == 0) {
                    soundDisplayName = "sound";
                }
                File file3 = new File(file, soundDisplayName.replace("/", "_"));
                InputStream openInputStream = getContentResolver().openInputStream(uri);
                if (openInputStream == null) {
                    String str2 = (String) null;
                    if (openInputStream != null) {
                        try {
                            openInputStream.close();
                        } catch (Throwable th) {
                        }
                    }
                    if (fileOutputStream != null) {
                        try {
                            fileOutputStream.close();
                        } catch (Throwable th2) {
                        }
                    }
                    return str2;
                }
                FileOutputStream fileOutputStream2 = new FileOutputStream(file3);
                byte[] bArr = new byte[16384];
                while (true) {
                    int read = openInputStream.read(bArr);
                    if (read == -1) {
                        break;
                    }
                    fileOutputStream2.write(bArr, 0, read);
                }
                fileOutputStream2.flush();
                String uri2 = Uri.fromFile(file3).toString();
                if (openInputStream != null) {
                    try {
                        openInputStream.close();
                    } catch (Throwable th3) {
                    }
                }
                if (fileOutputStream2 != null) {
                    try {
                        fileOutputStream2.close();
                    } catch (Throwable th4) {
                    }
                }
                return uri2;
            } catch (Throwable th5) {
                if (inputStream != null) {
                    try {
                        inputStream.close();
                    } catch (Throwable th6) {
                    }
                }
                if (fileOutputStream != null) {
                    try {
                        fileOutputStream.close();
                    } catch (Throwable th7) {
                    }
                }
                throw th5;
            }
        } catch (Throwable th8) {
            String str3 = (String) null;
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (Throwable th9) {
                }
            }
            if (fileOutputStream != null) {
                try {
                    fileOutputStream.close();
                } catch (Throwable th10) {
                }
            }
            return str3;
        }
    }

    private void migrateSoundsToPrivateStorage() {
        String copySoundToPrivateStorage;
        String copySoundToPrivateStorage2;
        String copySoundToPrivateStorage3;
        if (this.customSoundUri != null && this.customSoundUri.startsWith("content:") && (copySoundToPrivateStorage3 = copySoundToPrivateStorage(Uri.parse(this.customSoundUri), "typing")) != null) {
            this.customSoundUri = copySoundToPrivateStorage3;
            this.prefs.edit().putString("custom_sound_uri", copySoundToPrivateStorage3).apply();
        }
        if (this.capitalSlot.uri != null && this.capitalSlot.uri.startsWith("content:") && (copySoundToPrivateStorage2 = copySoundToPrivateStorage(Uri.parse(this.capitalSlot.uri), "capital")) != null) {
            this.capitalSlot.uri = copySoundToPrivateStorage2;
            this.prefs.edit().putString("custom_sound_capital_uri", copySoundToPrivateStorage2).apply();
        }
        if (this.spaceSlot.uri == null || !this.spaceSlot.uri.startsWith("content:") || (copySoundToPrivateStorage = copySoundToPrivateStorage(Uri.parse(this.spaceSlot.uri), "space")) == null) {
            return;
        }
        this.spaceSlot.uri = copySoundToPrivateStorage;
        this.prefs.edit().putString("custom_sound_space_uri", copySoundToPrivateStorage).apply();
    }

    private SoundSlot slotFor(int i) {
        return i == 1 ? this.capitalSlot : this.spaceSlot;
    }

    private String slotLabelName(int i) {
        return i == 1 ? "viết hoa" : "dấu cách";
    }

    private void addSoundSlotControls(LinearLayout linearLayout, int i, String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(Color.parseColor("#81C784"));
        textView.setTextSize(2, 15);
        textView.setPadding(0, dp(14), 0, dp(4));
        linearLayout.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setTextColor(-1);
        textView2.setTextSize(2, 16);
        textView2.setPadding(0, 0, 0, dp(8));
        linearLayout.addView(textView2);
        if (i == 1) {
            this.tvCapitalSoundName = textView2;
        } else {
            this.tvSpaceSoundName = textView2;
        }
        updateSlotLabel(i);
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(new StringBuffer().append("Chọn tệp âm thanh cho ").append(slotLabelName(i)).toString());
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.pickSoundForSlot(i == 1 ? MainActivity.REQUEST_PICK_SOUND_CAPITAL : MainActivity.REQUEST_PICK_SOUND_SPACE);
            }
        });
        linearLayout.addView(button);
        Button button2 = new Button(this);
        button2.setAllCaps(false);
        button2.setText(new StringBuffer().append("Nghe thử âm thanh ").append(slotLabelName(i)).toString());
        button2.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.previewSlotSound(i);
            }
        });
        linearLayout.addView(button2);
        Button button3 = new Button(this);
        button3.setAllCaps(false);
        button3.setText(new StringBuffer().append("Dùng lại âm thanh hệ thống cho ").append(slotLabelName(i)).toString());
        button3.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.resetSlotSound(i);
            }
        });
        linearLayout.addView(button3);
    }

    private void updateSlotLabel(int i) {
        TextView textView = i == 1 ? this.tvCapitalSoundName : this.tvSpaceSoundName;
        if (textView != null) {
            SoundSlot slotFor = slotFor(i);
            if (slotFor.uri != null && slotFor.uri.length() > 0) {
                textView.setText(new StringBuffer().append("Đang dùng âm thanh tùy chỉnh: ").append(getSoundDisplayName(Uri.parse(slotFor.uri))).toString());
            } else {
                textView.setText("Đang dùng âm thanh hệ thống mặc định");
            }
        }
    }

    public void pickSoundForSlot(int i) {
        try {
            Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
            intent.addCategory("android.intent.category.OPENABLE");
            intent.setType("audio/*");
            startActivityForResult(intent, i);
        } catch (Throwable th) {
            try {
                Intent intent2 = new Intent("android.intent.action.GET_CONTENT");
                intent2.setType("audio/*");
                startActivityForResult(intent2, i);
            } catch (Throwable th2) {
                Toast.makeText(this, "Không mở được quản lý tệp tin", 1).show();
            }
        }
    }

    private void handleSlotPicked(int i, int i2, Intent intent) {
        if (i2 != -1 || intent == null || intent.getData() == null) {
            speak("Đã hủy chọn âm thanh", true);
            return;
        }
        Uri data = intent.getData();
        try {
            getContentResolver().takePersistableUriPermission(data, 1);
        } catch (Throwable th) {
        }
        SoundSlot slotFor = slotFor(i);
        releaseSlot(slotFor);
        String copySoundToPrivateStorage = copySoundToPrivateStorage(data, i == 1 ? "capital" : "space");
        slotFor.uri = copySoundToPrivateStorage != null ? copySoundToPrivateStorage : data.toString();
        slotFor.failedNotified = false;
        savePhoneOptions();
        updateSlotLabel(i);
        playSlot(slotFor);
        speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Đã chọn âm thanh ").append(slotLabelName(i)).toString()).append(": ").toString()).append(getSoundDisplayName(data)).toString(), false);
    }

    public void previewSlotSound(int i) {
        if (playSlot(slotFor(i)) || this.toneGenerator == null) {
            return;
        }
        try {
            this.toneGenerator.startTone(25, 120);
        } catch (Throwable th) {
        }
    }

    public void resetSlotSound(int i) {
        SoundSlot slotFor = slotFor(i);
        releaseSlot(slotFor);
        slotFor.uri = "";
        savePhoneOptions();
        updateSlotLabel(i);
        speak(new StringBuffer().append("Đã dùng lại âm thanh hệ thống mặc định cho ").append(slotLabelName(i)).toString(), true);
    }

    private boolean playSlot(SoundSlot soundSlot) {
        if (soundSlot == null || soundSlot.uri == null || soundSlot.uri.length() == 0) {
            return false;
        }
        MediaPlayer mediaPlayer = (MediaPlayer) null;
        try {
            if (soundSlot.player == null) {
                MediaPlayer mediaPlayer2 = new MediaPlayer();
                mediaPlayer2.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                mediaPlayer2.setDataSource(this, Uri.parse(soundSlot.uri));
                mediaPlayer2.prepare();
                soundSlot.player = mediaPlayer2;
            }
            if (soundSlot.player.isPlaying()) {
                soundSlot.player.seekTo(0);
            } else {
                soundSlot.player.start();
            }
            return true;
        } catch (Throwable th) {
            if (mediaPlayer != null && mediaPlayer != soundSlot.player) {
                try {
                    mediaPlayer.release();
                } catch (Throwable th2) {
                }
            }
            releaseSlot(soundSlot);
            if (!soundSlot.failedNotified) {
                soundSlot.failedNotified = true;
                Toast.makeText(this, new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Không phát được âm thanh tùy chỉnh: ").append(th.getClass().getSimpleName()).toString()).append(" ").toString()).append(th.getMessage()).toString(), 1).show();
            }
            return false;
        }
    }

    private void releaseSlot(SoundSlot soundSlot) {
        if (soundSlot == null || soundSlot.player == null) {
            return;
        }
        try {
            soundSlot.player.release();
        } catch (Throwable th) {
        }
        soundSlot.player = (MediaPlayer) null;
    }

    private void updateCustomSoundLabel() {
        if (this.tvCustomSoundName != null) {
            if (!this.useCustomSound || this.customSoundUri == null || this.customSoundUri.length() <= 0) {
                this.tvCustomSoundName.setText("Đang dùng âm thanh hệ thống mặc định");
            } else {
                this.tvCustomSoundName.setText(new StringBuffer().append("Đang dùng âm thanh tùy chỉnh: ").append(getSoundDisplayName(Uri.parse(this.customSoundUri))).toString());
            }
        }
    }

    private String getSoundDisplayName(Uri uri) {
        int columnIndex;
        String str = (String) null;
        Cursor cursor = (Cursor) null;
        try {
            cursor = getContentResolver().query(uri, (String[]) null, (String) null, (String[]) null, (String) null);
            if (cursor != null && cursor.moveToFirst() && (columnIndex = cursor.getColumnIndex("_display_name")) >= 0) {
                str = cursor.getString(columnIndex);
            }
        } catch (Throwable th) {
        }
        if (cursor != null) {
            try {
                cursor.close();
            } catch (Throwable th2) {
            }
        }
        if (str == null || str.length() == 0) {
            str = uri.getLastPathSegment();
        }
        return str != null ? str : "tệp âm thanh";
    }

    public void pickCustomSound() {
        try {
            Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
            intent.addCategory("android.intent.category.OPENABLE");
            intent.setType("audio/*");
            startActivityForResult(intent, REQUEST_PICK_SOUND);
        } catch (Throwable th) {
            try {
                Intent intent2 = new Intent("android.intent.action.GET_CONTENT");
                intent2.setType("audio/*");
                startActivityForResult(intent2, REQUEST_PICK_SOUND);
            } catch (Throwable th2) {
                Toast.makeText(this, "Không mở được quản lý tệp tin", 1).show();
            }
        }
    }

    @Override // android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        super.onActivityResult(i, i2, intent);
        if (i == REQUEST_IMPORT_ALPHABET_FILE) {
            if (i2 == -1 && intent != null && intent.getData() != null) {
                handleImportedAlphabetFile(intent.getData());
                return;
            } else {
                speak("Đã hủy chọn tệp", true);
                return;
            }
        }
        if (i == REQUEST_EXPORT_ALPHABET_FILE) {
            if (i2 == -1 && intent != null && intent.getData() != null) {
                writeAlphabetToUri(intent.getData());
                return;
            } else {
                speak("Đã hủy lưu tệp", true);
                return;
            }
        }
        if (i == REQUEST_IMPORT_EMOJI_FILE) {
            if (i2 == -1 && intent != null && intent.getData() != null) {
                handleImportedEmojiFile(intent.getData());
                return;
            } else {
                speak("Đã hủy chọn tệp", true);
                return;
            }
        }
        if (i == REQUEST_EXPORT_EMOJI_FILE) {
            if (i2 == -1 && intent != null && intent.getData() != null) {
                writeEmojiToUri(intent.getData());
                return;
            } else {
                speak("Đã hủy lưu tệp", true);
                return;
            }
        }
        if (i == REQUEST_PICK_SOUND_CAPITAL) {
            handleSlotPicked(1, i2, intent);
            return;
        }
        if (i == REQUEST_PICK_SOUND_SPACE) {
            handleSlotPicked(2, i2, intent);
            return;
        }
        if (i == REQUEST_PICK_SOUND) {
            if (i2 != -1 || intent == null || intent.getData() == null) {
                speak("Đã hủy chọn âm thanh", true);
                return;
            }
            Uri data = intent.getData();
            try {
                getContentResolver().takePersistableUriPermission(data, 1);
            } catch (Throwable th) {
            }
            String copySoundToPrivateStorage = copySoundToPrivateStorage(data, "typing");
            this.customSoundUri = copySoundToPrivateStorage != null ? copySoundToPrivateStorage : data.toString();
            this.customSoundFailedNotified = false;
            this.useCustomSound = true;
            releaseCustomSoundPlayer();
            savePhoneOptions();
            updateCustomSoundLabel();
            playCustomSound();
            speak(new StringBuffer().append("Đã chọn âm thanh ").append(getSoundDisplayName(data)).toString(), false);
        }
    }

    public void useSystemSoundAgain() {
        this.useCustomSound = false;
        this.customSoundUri = "";
        releaseCustomSoundPlayer();
        savePhoneOptions();
        updateCustomSoundLabel();
        speak("Đã dùng lại âm thanh hệ thống mặc định", true);
    }

    public void previewTypingSound() {
        if (this.useCustomSound && this.customSoundUri != null && this.customSoundUri.length() > 0) {
            playCustomSound();
        } else if (this.toneGenerator != null) {
            try {
                this.toneGenerator.startTone(24, 120);
            } catch (Throwable th) {
            }
        }
    }

    private void playCustomSound() {
        if (this.customSoundUri == null || this.customSoundUri.length() == 0) {
            return;
        }
        MediaPlayer mediaPlayer = (MediaPlayer) null;
        try {
            if (this.customSoundPlayer == null) {
                MediaPlayer mediaPlayer2 = new MediaPlayer();
                mediaPlayer2.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                mediaPlayer2.setDataSource(this, Uri.parse(this.customSoundUri));
                mediaPlayer2.prepare();
                this.customSoundPlayer = mediaPlayer2;
            }
            if (this.customSoundPlayer.isPlaying()) {
                this.customSoundPlayer.seekTo(0);
            } else {
                this.customSoundPlayer.start();
            }
        } catch (Throwable th) {
            if (mediaPlayer != null && mediaPlayer != this.customSoundPlayer) {
                try {
                    mediaPlayer.release();
                } catch (Throwable th2) {
                }
            }
            releaseCustomSoundPlayer();
            if (!this.customSoundFailedNotified) {
                this.customSoundFailedNotified = true;
                Toast.makeText(this, new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Không phát được âm thanh tùy chỉnh: ").append(th.getClass().getSimpleName()).toString()).append(" ").toString()).append(th.getMessage()).toString(), 1).show();
            }
            if (this.toneGenerator != null) {
                try {
                    this.toneGenerator.startTone(24, 40);
                } catch (Throwable th3) {
                }
            }
        }
    }

    private void releaseCustomSoundPlayer() {
        if (this.customSoundPlayer != null) {
            try {
                this.customSoundPlayer.release();
            } catch (Throwable th) {
            }
            this.customSoundPlayer = (MediaPlayer) null;
        }
    }

    public void switchSettingsTab(int i) {
        this.currentSettingsTab = i;
        boolean z = i >= 1 && i <= 8;
        if (this.tabContentHolder != null) {
            this.tabContentHolder.setVisibility(z ? 0 : 8);
        }
        if (this.mainScreenContainer != null) {
            for (int i2 = 0; i2 < this.mainScreenContainer.getChildCount(); i2++) {
                View childAt = this.mainScreenContainer.getChildAt(i2);
                if (childAt != this.tabContentHolder) {
                    childAt.setVisibility(z ? 8 : 0);
                }
            }
        }
        this.sectionGestureLayout.setVisibility(i == 1 ? 0 : 8);
        this.sectionAlphabetLayout.setVisibility(i == 2 ? 0 : 8);
        this.sectionPhoneOptionsLayout.setVisibility(i == 3 ? 0 : 8);
        this.sectionSoundMenuLayout.setVisibility(i == 4 ? 0 : 8);
        this.sectionSoundLayout.setVisibility(i == 7 ? 0 : 8);
        this.sectionVibrationLayout.setVisibility(i == 8 ? 0 : 8);
        this.sectionVoiceLayout.setVisibility(i == 5 ? 0 : 8);
        this.sectionEmojiLayout.setVisibility(i == 6 ? 0 : 8);
        this.btnTabGesture.setBackgroundColor(i == 1 ? Color.parseColor("#2E7D32") : Color.parseColor("#333333"));
        this.btnTabAlphabet.setBackgroundColor(i == 2 ? Color.parseColor("#2E7D32") : Color.parseColor("#333333"));
        this.btnTabPhoneOptions.setBackgroundColor(i == 3 ? Color.parseColor("#2E7D32") : Color.parseColor("#333333"));
        this.btnTabSound.setBackgroundColor((i == 4 || i == 7 || i == 8) ? Color.parseColor("#2E7D32") : Color.parseColor("#333333"));
        this.btnTabVoice.setBackgroundColor(i == 5 ? Color.parseColor("#2E7D32") : Color.parseColor("#333333"));
        this.btnTabEmoji.setBackgroundColor(i == 6 ? Color.parseColor("#2E7D32") : Color.parseColor("#333333"));
        if (i == 1) {
            refreshGestureListView();
            return;
        }
        if (i == 2) {
            refreshAlphabetListView();
            return;
        }
        if (i == 5) {
        } else if (i == 6) {
            refreshEmojiListView();
        } else if (i == 8) {
            refreshVibrationSection();
        }
    }

    private void enterFullScreenKeyboardMode() {
        this.grade2Buffer = null;
        this.isKeyboardActive = true;
        clearPendingDots();
        if (this.autoCapitalize && this.textBuffer.length() == 0) {
            this.nextCharCapital = true;
        }
        this.mainScreenContainer.setVisibility(8);
        this.fullScreenKeyboardContainer.setVisibility(0);
        this.brailleCanvasView.invalidate();
        triggerFeedback(this.brailleCanvasView, 60L, 25, 120);
        speak(dotLocatorOpeningMessage(), true);
    }

    private void exitFullScreenKeyboardMode() {
        this.grade2Buffer = null;
        if (this.gesturePractice) {
            cancelPendingDots();
            this.gesturePractice = false;
            this.tapCommandUntil = 0L;
        }
        this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
        commitPendingDotsNow();
        flushInsertionQueue();
        this.isKeyboardActive = false;
        this.fullScreenKeyboardContainer.setVisibility(8);
        this.mainScreenContainer.setVisibility(0);
        updateVirtualInputDisplay();
        triggerFeedback(this.mainScreenContainer, 55L, 28, 100);
        String trim = this.textBuffer.toString().trim();
        if (trim.length() <= 0) {
            speak("Đã đóng bàn phím. Ô nhập liệu đang trống.", true);
        } else {
            speak(new StringBuffer().append("Đã đóng bàn phím. Nội dung đã viết: ").append(trim).toString(), true);
        }
    }

    @Override // android.app.Activity
    public void onBackPressed() {
        if (this.isKeyboardActive) {
            exitFullScreenKeyboardMode();
            return;
        }
        if (this.currentSettingsTab == 7 || this.currentSettingsTab == 8) {
            switchSettingsTab(4);
            speak("Đã quay lại menu Âm thanh và Rung", true);
        } else if (this.currentSettingsTab != 0) {
            switchSettingsTab(0);
            speak("Đã quay lại menu chính", true);
        } else {
            super.onBackPressed();
        }
    }

    private void updateVirtualInputDisplay() {
        if (this.tvVirtualInputDisplay != null) {
            String sb = this.textBuffer.toString();
            if (sb.length() == 0) {
                this.tvVirtualInputDisplay.setText("Chưa có văn bản (Bấm vào đây để mở bàn phím chữ nổi)");
                this.tvVirtualInputDisplay.setContentDescription("Ô nhập liệu ảo đang trống. Bấm vào đây để mở bàn phím chữ nổi.");
            } else {
                int max = Math.max(0, Math.min(this.cursorPos, sb.length()));
                this.tvVirtualInputDisplay.setText(new StringBuffer().append(new StringBuffer().append(sb.substring(0, max)).append("|").toString()).append(sb.substring(max)).toString());
                this.tvVirtualInputDisplay.setContentDescription(new StringBuffer().append(new StringBuffer().append("Ô nhập liệu ảo. Nội dung: ").append(sb).toString()).append(". Bấm vào đây để mở bàn phím chữ nổi.").toString());
            }
        }
    }

    private LinearLayout buildSection2Gestures() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText("Vuốt Sang Phải / Vuốt Sang Trái là thao tác chính. Vuốt Lên / Vuốt Xuống là tính năng phụ. Bấm vào cử chỉ để đổi:");
        textView.setTextColor(-3355444);
        textView.setTextSize(2, 14);
        textView.setPadding(0, 0, 0, dp(4));
        linearLayout.addView(textView);
        Button button = new Button(this);
        button.setText("Khôi phục bộ cử chỉ mặc định");
        button.setAllCaps(false);
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.resetAllGestureAssignments();
                MainActivity.this.saveGestureSettings();
                MainActivity.this.refreshGestureListView();
                MainActivity.this.speak("Đã khôi phục toàn bộ cử chỉ về mặc định", true);
            }
        });
        linearLayout.addView(button);
        this.lvGestures = new ListView(this);
        this.gestureListAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, this.gestureDisplayList) {


            @Override // android.widget.ArrayAdapter, android.widget.Adapter
            public View getView(int i, View view, ViewGroup viewGroup) {
                View view2 = super.getView(i, view, viewGroup);
                TextView textView2 = (TextView) view2.findViewById(android.R.id.text1);
                textView2.setTextColor(-1);
                textView2.setTextSize(2, 15);
                return view2;
            }
        };
        this.lvGestures.setAdapter((ListAdapter) this.gestureListAdapter);
        this.lvGestures.setOnItemClickListener(new AdapterView.OnItemClickListener() {


            @Override // android.widget.AdapterView.OnItemClickListener
            public void onItemClick(AdapterView<?> adapterView, View view, int i, long j) {
                if (i < 0 || i >= MainActivity.this.gestureKeysList.size()) {
                    return;
                }
                MainActivity.this.showChangeGestureDialog((String) MainActivity.this.gestureKeysList.get(i));
            }
        });
        linearLayout.addView(this.lvGestures, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        GesturePracticeButton.addTo(this, linearLayout);
        refreshGestureListView();
        return linearLayout;
    }

    public void refreshGestureListView() {
        String str;
        this.gestureKeysList.clear();
        this.gestureDisplayList.clear();
        for (Map.Entry<String, String> entry : this.gestureNameMap.entrySet()) {
            String key = entry.getKey();
            if (GestureOptions.visible(this, key)) {
                String value = entry.getValue();
                String str2 = this.gestureActionMap.get(key);
                if (this.actionNameMap.containsKey(str2)) {
                    str = this.actionNameMap.get(str2);
                } else {
                    str = str2 == null ? "Chưa gán lệnh" : str2;
                }
                this.gestureKeysList.add(key);
                this.gestureDisplayList.add(new StringBuffer().append(new StringBuffer().append(value).append("  ➔  ").toString()).append(str).toString());
            }
        }
        if (this.gestureListAdapter != null) {
            this.gestureListAdapter.notifyDataSetChanged();
        }
    }

    public void showChangeGestureDialog(String str) {
        String str2 = this.gestureNameMap.get(str);
        ArrayList arrayList = new ArrayList(this.actionNameMap.keySet());
        if (!GestureOptions.commands(this)) {
            arrayList.remove("ARM_TAP_COMMAND");
        }
        String[] strArr = new String[arrayList.size()];
        int i = 0;
        String str3 = this.gestureActionMap.get(str);
        for (int i2 = 0; i2 < arrayList.size(); i2++) {
            String str4 = (String) arrayList.get(i2);
            strArr[i2] = this.actionNameMap.get(str4);
            if (str4.equals(str3)) {
                i = i2;
            }
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(new StringBuffer().append("Chọn chức năng cho: ").append(str2).toString());
        ChoiceSpeech.items(builder, strArr, i, new DialogInterface.OnClickListener() {


            @Override // android.content.DialogInterface.OnClickListener
            public void onClick(DialogInterface dialogInterface, int i3) {
                String str5 = (String) arrayList.get(i3);
                String str6 = strArr[i3];
                MainActivity.this.gestureActionMap.put(str, str5);
                MainActivity.this.saveGestureSettings();
                MainActivity.this.refreshGestureListView();
                MainActivity.this.speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Đã gán ").append(str2).toString()).append(" thành ").toString()).append(str6).toString(), true);
                dialogInterface.dismiss();
            }
        });
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    private LinearLayout buildSection3Alphabet() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText("Bấm vào ký tự để sửa tổ hợp chấm. Tổ hợp chấm đơn: 24; chuỗi: 4-4-126. Kích hoạt bằng cách chấm 4 hoặc 5 hai lần trong 1 giây, rồi nhập các tổ hợp chấm tiếp theo. Nhấn giữ để xóa:");
        textView.setTextColor(-3355444);
        textView.setTextSize(2, 14);
        textView.setPadding(0, 0, 0, dp(4));
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        Button button = new Button(this);
        button.setText("+ Thêm ký tự mới");
        button.setAllCaps(false);
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.showAddCharacterDialog();
            }
        });
        Button button2 = new Button(this);
        button2.setText("Khôi phục mặc định");
        button2.setAllCaps(false);
        button2.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.resetDefaultVietnameseBraille();
                MainActivity.this.saveAlphabetSettings();
                MainActivity.this.refreshAlphabetListView();
                MainActivity.this.speak("Đã khôi phục bảng chữ nổi tiếng Việt mặc định", true);
            }
        });
        linearLayout2.addView(button, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout2.addView(button2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout2);
        Button button3 = new Button(this);
        button3.setText("Xuất ra tệp (lưu vào Download)");
        button3.setAllCaps(false);
        button3.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.exportAlphabetToFile();
            }
        });
        Button button4 = new Button(this);
        button4.setText("Nhập từ tệp");
        button4.setAllCaps(false);
        button4.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.importAlphabetFromFile();
            }
        });
        new LinearLayout.LayoutParams(-1, -2);
        new LinearLayout.LayoutParams(-1, -2);
        this.lvAlphabet = new ListView(this);
        this.alphabetListAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, this.alphabetDisplayList) {


            @Override // android.widget.ArrayAdapter, android.widget.Adapter
            public View getView(int i, View view, ViewGroup viewGroup) {
                View view2 = super.getView(i, view, viewGroup);
                TextView textView2 = (TextView) view2.findViewById(android.R.id.text1);
                textView2.setTextColor(-1);
                textView2.setTextSize(2, 16);
                return view2;
            }
        };
        this.lvAlphabet.setAdapter((ListAdapter) this.alphabetListAdapter);
        this.lvAlphabet.setOnItemClickListener(new AdapterView.OnItemClickListener() {


            @Override // android.widget.AdapterView.OnItemClickListener
            public void onItemClick(AdapterView<?> adapterView, View view, int i, long j) {
                if (i < 0 || i >= MainActivity.this.alphabetKeysList.size()) {
                    return;
                }
                MainActivity.this.showEditCharacterDotsDialog((String) MainActivity.this.alphabetKeysList.get(i));
            }
        });
        this.lvAlphabet.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {


            @Override // android.widget.AdapterView.OnItemLongClickListener
            public boolean onItemLongClick(AdapterView<?> adapterView, View view, int i, long j) {
                if (i >= 0 && i < MainActivity.this.alphabetKeysList.size()) {
                    MainActivity.this.showDeleteCharacterDialog((String) MainActivity.this.alphabetKeysList.get(i));
                }
                return true;
            }
        });
        linearLayout.addView(this.lvAlphabet, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        refreshAlphabetListView();
        return linearLayout;
    }

    public void refreshAlphabetListView() {
        this.alphabetKeysList.clear();
        this.alphabetDisplayList.clear();
        for (Map.Entry<String, String> entry : this.charToDotsMap.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            this.alphabetKeysList.add(key);
            this.alphabetDisplayList.add(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Chữ: ").append(key).toString()).append("\nChấm: ").toString()).append(value).toString());
        }
        if (this.alphabetListAdapter != null) {
            this.alphabetListAdapter.notifyDataSetChanged();
        }
    }

    public void showDeleteCharacterDialog(String str) {
        String str2 = this.charToDotsMap.get(str);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(new StringBuffer().append("Xóa ký tự: ").append(str).toString());
        builder.setMessage(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Bạn có chắc muốn xóa '").append(str).toString()).append("' (chấm ").toString()).append(str2 != null ? str2 : "").toString()).append(") khỏi bảng chữ cái không?").toString());
        builder.setPositiveButton("Xóa", new DialogInterface.OnClickListener() {


            @Override // android.content.DialogInterface.OnClickListener
            public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.charToDotsMap.remove(str);
                MainActivity.this.saveAlphabetSettings();
                MainActivity.this.refreshAlphabetListView();
                MainActivity.this.speak(new StringBuffer().append(new StringBuffer().append("Đã xóa ").append(str).toString()).append(" khỏi bảng chữ cái").toString(), true);
            }
        });
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    private String buildAlphabetExportText() {
        StringBuilder sb = new StringBuilder();
        sb.append(ALPHABET_EXPORT_HEADER).append("\n");
        for (Map.Entry<String, String> entry : this.charToDotsMap.entrySet()) {
            String key = entry.getKey();
            if (key != null && key.length() != 0 && key.indexOf(10) < 0 && key.indexOf(13) < 0) {
                String normalizeDotsString = normalizeDotsString(entry.getValue());
                if (normalizeDotsString.length() != 0) {
                    sb.append(key).append("=").append(normalizeDotsString).append("\n");
                }
            }
        }
        return sb.toString();
    }

    private LinkedHashMap<String, String> parseAlphabetExportText(String str) {
        if (str == null) {
            return (LinkedHashMap) null;
        }
        String[] split = str.split("\\r?\\n");
        LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<>();
        boolean z = false;
        for (String str2 : split) {
            String trim = str2.trim();
            if (trim.length() != 0) {
                if (!z) {
                    if (trim.equals(ALPHABET_EXPORT_HEADER)) {
                        z = true;
                    }
                } else {
                    int lastIndexOf = trim.lastIndexOf(61);
                    if (lastIndexOf > 0) {
                        String substring = trim.substring(0, lastIndexOf);
                        String normalizeDotsString = normalizeDotsString(trim.substring(lastIndexOf + 1));
                        if (substring.length() != 0 && normalizeDotsString.length() != 0) {
                            linkedHashMap.put(substring, normalizeDotsString);
                        }
                    }
                }
            }
        }
        return (!z || linkedHashMap.isEmpty()) ? (LinkedHashMap) null : linkedHashMap;
    }

    public void exportAlphabetToFile() {
        try {
            Intent intent = new Intent("android.intent.action.CREATE_DOCUMENT");
            intent.addCategory("android.intent.category.OPENABLE");
            intent.setType("text/plain");
            intent.putExtra("android.intent.extra.TITLE", "BangChuCaiBraille.txt");
            startActivityForResult(intent, REQUEST_EXPORT_ALPHABET_FILE);
            speak("Hãy chọn thư mục Download hoặc nơi muốn lưu tệp, rồi bấm Lưu", true);
        } catch (Throwable th) {
            speak("Không mở được hộp thoại lưu tệp", true);
            Toast.makeText(this, "Không mở được hộp thoại lưu tệp", 1).show();
        }
    }

    private void writeAlphabetToUri(Uri uri) {
        OutputStream outputStream = (OutputStream) null;
        try {
            try {
                outputStream = getContentResolver().openOutputStream(uri);
            } catch (Throwable th) {
                speak("Không lưu được tệp", true);
                Toast.makeText(this, "Không lưu được tệp", 1).show();
            }
            if (outputStream == null) {
                throw new IOException("Không mở được luồng ghi");
            }
            outputStream.write(buildAlphabetExportText().getBytes("UTF-8"));
            outputStream.flush();
            speak("Đã lưu tệp bảng chữ cái. Bạn có thể mở thư mục chứa tệp để chia sẻ.", true);
            Toast.makeText(this, "Đã lưu tệp bảng chữ cái", 1).show();
            if (outputStream != null) {
                try {
                    outputStream.close();
                } catch (Throwable th2) {
                }
            }
        } catch (Throwable th3) {
            if (outputStream != null) {
                try {
                    outputStream.close();
                } catch (Throwable th4) {
                }
            }
            speak("Không lưu được tệp", true);
            Toast.makeText(this, "Không lưu được tệp", 1).show();
        }
    }

    public void importAlphabetFromFile() {
        try {
            Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
            intent.addCategory("android.intent.category.OPENABLE");
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_IMPORT_ALPHABET_FILE);
            speak("Hãy chọn tệp bảng chữ cái đã lưu", true);
        } catch (Throwable th) {
            speak("Không mở được hộp thoại chọn tệp", true);
            Toast.makeText(this, "Không mở được hộp thoại chọn tệp", 1).show();
        }
    }

    private String readTextFromUri(Uri uri) {
        String str;
        InputStream inputStream = (InputStream) null;
        try {
            try {
                inputStream = getContentResolver().openInputStream(uri);
                if (inputStream == null) {
                    String str2 = (String) null;
                    if (inputStream != null) {
                        try {
                            inputStream.close();
                        } catch (Throwable th) {
                        }
                    }
                    str = str2;
                } else {
                    ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                    byte[] bArr = new byte[4096];
                    int i = 0;
                    while (true) {
                        int read = inputStream.read(bArr);
                        if (read == -1) {
                            String byteArrayOutputStream2 = byteArrayOutputStream.toString("UTF-8");
                            if (inputStream != null) {
                                try {
                                    inputStream.close();
                                } catch (Throwable th2) {
                                }
                            }
                            str = byteArrayOutputStream2;
                        } else {
                            byteArrayOutputStream.write(bArr, 0, read);
                            i += read;
                            if (i > 1048576) {
                                String str3 = (String) null;
                                if (inputStream != null) {
                                    try {
                                        inputStream.close();
                                    } catch (Throwable th3) {
                                    }
                                }
                                str = str3;
                            }
                        }
                    }
                }
                return str;
            } catch (Throwable th4) {
                if (inputStream != null) {
                    try {
                        inputStream.close();
                    } catch (Throwable th5) {
                    }
                }
                throw th4;
            }
        } catch (Throwable th6) {
            String str4 = (String) null;
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (Throwable th7) {
                }
            }
            return str4;
        }
    }

    private void handleImportedAlphabetFile(Uri uri) {
        String readTextFromUri = readTextFromUri(uri);
        if (readTextFromUri == null) {
            speak("Không đọc được tệp", true);
            Toast.makeText(this, "Không đọc được tệp", 1).show();
            return;
        }
        if (readTextFromUri.length() > 0 && readTextFromUri.charAt(0) == 65279) {
            readTextFromUri = readTextFromUri.substring(1);
        }
        LinkedHashMap<String, String> parseAlphabetExportText = parseAlphabetExportText(readTextFromUri);
        if (parseAlphabetExportText != null) {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Nhập bảng chữ cái từ tệp");
            builder.setMessage(new StringBuffer().append(new StringBuffer().append("Tệp có ").append(parseAlphabetExportText.size()).toString()).append(" ký tự. Chọn Gộp để giữ các chữ hiện có, hoặc Thay thế toàn bộ để dùng đúng bảng chữ trong tệp.").toString());
            builder.setPositiveButton("Gộp", new DialogInterface.OnClickListener() {


                @Override // android.content.DialogInterface.OnClickListener
                public void onClick(DialogInterface dialogInterface, int i) {
                    MainActivity.this.applyImportedAlphabet(parseAlphabetExportText, false);
                }
            });
            builder.setNeutralButton("Thay thế toàn bộ", new DialogInterface.OnClickListener() {


                @Override // android.content.DialogInterface.OnClickListener
                public void onClick(DialogInterface dialogInterface, int i) {
                    MainActivity.this.applyImportedAlphabet(parseAlphabetExportText, true);
                }
            });
            builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
            builder.show();
            return;
        }
        speak("Tệp không đúng định dạng bảng chữ cái", true);
        Toast.makeText(this, "Tệp không đúng định dạng bảng chữ cái!", 1).show();
    }

    public void applyImportedAlphabet(LinkedHashMap<String, String> linkedHashMap, boolean z) {
        if (linkedHashMap == null || linkedHashMap.isEmpty()) {
            speak("Dữ liệu bảng chữ cái không hợp lệ", true);
            Toast.makeText(this, "Dữ liệu không đúng định dạng bảng chữ cái!", 1).show();
            return;
        }
        if (z) {
            this.charToDotsMap.clear();
        }
        for (Map.Entry<String, String> entry : linkedHashMap.entrySet()) {
            this.charToDotsMap.put(entry.getKey(), entry.getValue());
        }
        saveAlphabetSettings();
        refreshAlphabetListView();
        speak(new StringBuffer().append(new StringBuffer().append(z ? "Đã thay thế bảng chữ cái bằng " : "Đã gộp thêm ").append(linkedHashMap.size()).toString()).append(" ký tự").toString(), true);
    }

    public void showEditCharacterDotsDialog(String str) {
        String str2 = this.charToDotsMap.get(str);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(new StringBuffer().append("Sửa tổ hợp chấm cho: ").append(str).toString());
        builder.setMessage(new StringBuffer().append(new StringBuffer().append("Bạn muốn nhập số chấm nào cho '").append(str).toString()).append("'? Tổ hợp chấm đơn: 24; chuỗi nhiều tổ hợp chấm: 4-4-126").toString());
        EditText editText = new EditText(this);
        editText.setInputType(1);
        editText.setText(str2 != null ? str2 : "");
        editText.setSelection(editText.getText().length());
        builder.setView(editText);
        builder.setPositiveButton("Lưu", (DialogInterface.OnClickListener) null);
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        AlertDialog create = builder.create();
        create.show();
        create.getButton(-1).setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                String normalizeDotsString = MainActivity.this.normalizeDotsString(editText.getText().toString().trim());
                if (normalizeDotsString.length() != 0) {
                    String findDotsConflict = MainActivity.this.findDotsConflict(normalizeDotsString, str);
                    if (findDotsConflict == null) {
                        MainActivity.this.charToDotsMap.put(str, normalizeDotsString);
                        MainActivity.this.saveAlphabetSettings();
                        MainActivity.this.refreshAlphabetListView();
                        create.dismiss();
                        MainActivity.this.speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Đã lưu ").append(str).toString()).append(" có mã tổ hợp chấm ").toString()).append(normalizeDotsString).toString(), true);
                        return;
                    }
                    String stringBuffer = new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Không thể dùng: tổ hợp chấm ").append(normalizeDotsString).toString()).append(" đã được dùng cho '").toString()).append(findDotsConflict).toString()).append("'. Hãy nhập tổ hợp khác.").toString();
                    MainActivity.this.speak(stringBuffer, true);
                    Toast.makeText(MainActivity.this, stringBuffer, 1).show();
                    return;
                }
                MainActivity.this.speak("Tổ hợp chấm không hợp lệ; dùng chấm 1-6 hoặc chuỗi như 4-4-126", true);
                Toast.makeText(MainActivity.this, "Dùng chấm 1-6 hoặc chuỗi như 4-4-126!", 0).show();
            }
        });
    }

    public void showAddCharacterDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(16), dp(8), dp(16), dp(8));
        EditText editText = new EditText(this);
        editText.setHint("Nhập chữ cái hoặc ký tự (ví dụ: i)");
        linearLayout.addView(editText);
        EditText editText2 = new EditText(this);
        editText2.setHint("Tổ hợp chấm đơn (24) hoặc chuỗi nhiều tổ hợp chấm (4-4-126)");
        editText2.setInputType(1);
        linearLayout.addView(editText2);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Thêm ký tự mới");
        builder.setView(linearLayout);
        builder.setPositiveButton("Lưu", (DialogInterface.OnClickListener) null);
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        AlertDialog create = builder.create();
        create.show();
        create.getButton(-1).setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                String trim = editText.getText().toString().trim();
                String normalizeDotsString = MainActivity.this.normalizeDotsString(editText2.getText().toString().trim());
                if (trim.length() == 0 || normalizeDotsString.length() == 0) {
                    Toast.makeText(MainActivity.this, "Vui lòng nhập ký tự và tổ hợp chấm (24 hoặc 4-4-126)!", 0).show();
                    return;
                }
                String findDotsConflict = MainActivity.this.findDotsConflict(normalizeDotsString, trim);
                if (findDotsConflict != null) {
                    String stringBuffer = new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Không thể thêm '").append(trim).toString()).append("': tổ hợp chấm ").toString()).append(normalizeDotsString).toString()).append(" đã được dùng cho '").toString()).append(findDotsConflict).toString()).append("'. Hãy nhập tổ hợp khác.").toString();
                    MainActivity.this.speak(stringBuffer, true);
                    Toast.makeText(MainActivity.this, stringBuffer, 1).show();
                } else {
                    MainActivity.this.charToDotsMap.put(trim, normalizeDotsString);
                    MainActivity.this.saveAlphabetSettings();
                    MainActivity.this.refreshAlphabetListView();
                    create.dismiss();
                    MainActivity.this.speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Đã thêm ").append(trim).toString()).append(" với mã tổ hợp chấm ").toString()).append(normalizeDotsString).toString(), true);
                }
            }
        });
    }

    public String findDotsConflict(String str, String str2) {
        for (Map.Entry<String, String> entry : this.charToDotsMap.entrySet()) {
            if (!entry.getKey().equals(str2) && str.equals(normalizeDotsString(entry.getValue()))) {
                return entry.getKey();
            }
        }
        return (String) null;
    }

    private void fixHyphenDotsConflict() {
        String str = this.charToDotsMap.get("-");
        String str2 = this.charToDotsMap.get("dấu ngã");
        if (str == null || str2 == null || !normalizeDotsString(str).equals(normalizeDotsString(str2)) || findDotsConflict("356", "-") != null) {
            return;
        }
        this.charToDotsMap.put("-", "356");
    }

    private ScrollView buildSection4PhoneOptions() {
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(6), dp(6), dp(6), dp(16));
        SettingsHeading.add(this, linearLayout, "Thiết lập bàn phím Android");
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText("Bước 1: Bật bàn phím chữ nổi trong Cài đặt");
        button.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.openEnableKeyboardSettingsLocal();
            }
        });
        linearLayout.addView(button);
        Button button2 = new Button(this);
        button2.setAllCaps(false);
        button2.setText("Bước 2: Chọn làm bàn phím mặc định");
        button2.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.showKeyboardPickerLocal();
            }
        });
        linearLayout.addView(button2);
        this.keyboardSetup = new KeyboardSetup(this, linearLayout, button, button2);
        SettingsHeading.add(this, linearLayout, "Bố cục, hiệu chuẩn và định vị");
        EightDotMode.addCheckBox(this, linearLayout);
        LayoutProfileButton.addTo(this, linearLayout);
        linearLayout.addView(createOptionCheckBox("Chế độ Bảng và Dùi (Đảo cụm chấm 1-2-3 và 4-5-6)", this.slateAndStylusMode, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.slateAndStylusMode = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã bật chế độ Bảng và Dùi, đảo cụm 1 2 3 với 4 5 6" : "Đã tắt chế độ Bảng và Dùi", true);
            }
        }));
        linearLayout.addView(createOptionCheckBox("Đảo ngược đầu điện thoại 180 độ", this.invertKeyboard180, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.invertKeyboard180 = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã đảo ngược bàn phím 180 độ" : "Đã trả về chiều bàn phím chuẩn", true);
            }
        }));
        OrderedCalibrationButton.addTo(this, linearLayout);
        SingleDotSettings.addTo(this, linearLayout);
        TouchRadiusSettings.addTo(this, linearLayout);
        SettingsAdditions.addPositionTest(this, linearLayout, new PositionTestButton(this));
        Button btnMeridianSpeed = createTabButton("Tăng tốc khi nhập");
        btnMeridianSpeed.setOnClickListener(view -> showTypingSpeedSettings());
        linearLayout.addView(btnMeridianSpeed, new LinearLayout.LayoutParams(-1, -2));
        Button button3 = new Button(this);
        button3.setText("Dùng lại lưới cố định (Đầu loa 1-2-3 & Cổng sạc 4-5-6)");
        button3.setAllCaps(false);
        button3.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.useCalibratedPoints = false;
                MainActivity.this.calibrationDirty = true;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak("Đã chuyển về lưới cố định theo đầu loa trên 1 2 3 và cổng sạc dưới 4 5 6", true);
            }
        });
        linearLayout.addView(button3);
        ResetEightDotButton.addTo(this, linearLayout);
        SettingsHeading.add(this, linearLayout, "Nhập chữ và gõ tắt");
        linearLayout.addView(createOptionCheckBox("Viết hoa chữ cái đầu câu", this.autoCapitalize, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.autoCapitalize = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã bật viết hoa đầu câu" : "Đã tắt viết hoa đầu câu", true);
            }
        }));
        linearLayout.addView(createOptionCheckBox("Viết hoa chữ cái đầu dòng", this.capitalizeLine, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.capitalizeLine = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã bật viết hoa đầu dòng" : "Đã tắt viết hoa đầu dòng", true);
            }
        }));
        linearLayout.addView(createOptionCheckBox("Gõ dấu cách hai lần để chấm câu", this.doubleSpacePeriod, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.doubleSpacePeriod = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã bật gõ dấu cách hai lần để chấm câu" : "Đã tắt gõ dấu cách hai lần để chấm câu", true);
            }
        }));
        Button button4 = new Button(this);
        button4.setAllCaps(false);
        button4.setText(new StringBuffer().append(new StringBuffer().append("Thời gian chờ thêm chấm: ").append(this.letterDelayMs).toString()).append(" ms (bấm để đổi)").toString());
        button4.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.showDelayDialog(true, button4);
            }
        });
        InsertionDelaySettings.addTo(this, linearLayout);
        SettingsHeading.add(this, linearLayout, "Nhận cử chỉ");
        linearLayout.addView(createOptionCheckBox("Vuốt cử chỉ theo từng chấm (Vuốt Sang Phải/Sang Trái cho thao tác chính, Lên/Xuống cho tính năng phụ)", this.usePerDotGestures, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.usePerDotGestures = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã bật vuốt cử chỉ theo từng chấm" : "Đã chuyển sang vuốt chung toàn màn hình", true);
            }
        }));
        Button button5 = new Button(this);
        button5.setAllCaps(false);
        button5.setText(new StringBuffer().append(new StringBuffer().append("Độ trễ vuốt: ").append(this.gestureDelayMs).toString()).append(" ms (bấm để đổi)").toString());
        button5.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.showDelayDialog(false, button5);
            }
        });
        Button button6 = new Button(this);
        button6.setAllCaps(false);
        updateBranchPrefixButtonText(button6);
        button6.setOnClickListener(new View.OnClickListener() {


            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.cycleBranchPrefixSpeed(button6);
            }
        });
        linearLayout.addView(button6);
        HoldSwipeSettings.addCheckBox(this, linearLayout);
        GestureTiming.add(this, linearLayout, true);
        HoldToleranceSettings.addCheckBox(this, linearLayout);
        GestureOptions.add(this, linearLayout);
        GestureTiming.add(this, linearLayout, false);
        SettingsHeading.add(this, linearLayout, "Riêng tư");
        linearLayout.addView(createOptionCheckBox("Đọc mật khẩu", this.speakPasswordChars, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.speakPasswordChars = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã bật đọc mật khẩu" : "Đã tắt đọc mật khẩu", true);
            }
        }));
        SettingsAdditions.addPrivacyNote(linearLayout);
        linearLayout.addView(createOptionCheckBox("Bật ẩn màn hình khi mở bàn phím", this.privacyScreenActive, new CompoundButton.OnCheckedChangeListener() {


            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.privacyScreenActive = z;
                MainActivity.this.savePhoneOptions();
                MainActivity.this.speak(z ? "Đã bật ẩn màn hình" : "Đã tắt ẩn màn hình", true);
            }
        }));
        SettingsHeading.add(this, linearLayout, "Tập gõ");
        PracticeButton.addTo(this, linearLayout);
        TextPracticeButton.addTo(this, linearLayout);
        scrollView.addView(linearLayout);
        return scrollView;
    }

    public void openEnableKeyboardSettingsLocal() {
        try {
            startActivity(new Intent("android.settings.INPUT_METHOD_SETTINGS"));
        } catch (Throwable th) {
            Toast.makeText(this, "Không thể mở cài đặt bàn phím", 0).show();
        }
    }

    public void showKeyboardPickerLocal() {
        try {
            InputMethodManager inputMethodManager = (InputMethodManager) getSystemService("input_method");
            if (inputMethodManager != null) {
                inputMethodManager.showInputMethodPicker();
            }
        } catch (Throwable th) {
            Toast.makeText(this, "Không thể mở hộp thoại chọn bàn phím", 0).show();
        }
    }

    public void showDelayDialog(boolean z, Button button) {
        long j;
        long j2 = z ? 1L : 200L;
        long j3 = z ? 1000L : 500L;
        long j4 = z ? 500L : 500L;
        String str = z ? "Thời gian chờ thêm chấm" : "Độ trễ vuốt";
        EditText editText = new EditText(this);
        editText.setInputType(2);
        if (z) {
            j = this.letterDelayMs;
        } else {
            j = this.gestureDelayMs;
        }
        editText.setText(String.valueOf(j));
        editText.setSelection(editText.getText().length());
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(str).append(" (mili giây, từ ").toString()).append(j2).toString()).append(" đến ").toString()).append(j3).toString()).append(")").toString());
        builder.setMessage(z ? "Bàn phím chờ thêm chấm trước khi chốt ký tự. Tăng nếu các ngón đặt lệch nhịp và máy hay nhận thiếu chấm. Giảm nếu hai lượt gõ liên tiếp hay bị gộp." : "Tăng nếu bàn phím bỏ sót các cú vuốt chậm. Giảm nếu di chuyển ngón khi đặt chấm dễ bị nhận thành vuốt.");
        builder.setView(editText);
        builder.setPositiveButton("Lưu", new DialogInterface.OnClickListener() {


            @Override // android.content.DialogInterface.OnClickListener
            public void onClick(DialogInterface dialogInterface, int i) {
                long j5 = z ? MainActivity.this.letterDelayMs : MainActivity.this.gestureDelayMs;
                try {
                    j5 = Long.parseLong(editText.getText().toString().trim());
                } catch (Throwable th) {
                }
                MainActivity.this.applyDelayValue(z, Math.max(j2, Math.min(j3, j5)), button);
            }
        });
        builder.setNeutralButton("Mặc định", new DialogInterface.OnClickListener() {


            @Override // android.content.DialogInterface.OnClickListener
            public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.applyDelayValue(z, j4, button);
            }
        });
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    public void applyDelayValue(boolean z, long j, Button button) {
        String str = z ? "Thời gian chờ thêm chấm" : "Độ trễ vuốt";
        if (z) {
            this.letterDelayMs = j;
        } else {
            this.gestureDelayMs = j;
        }
        savePhoneOptions();
        button.setText(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(str).append(": ").toString()).append(j).toString()).append(" ms (bấm để đổi)").toString());
        speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(str).append(" ").toString()).append(j).toString()).append(" mili giây").toString(), true);
    }

    private CheckBox createOptionCheckBox(String str, boolean z, CompoundButton.OnCheckedChangeListener onCheckedChangeListener) {
        CheckBox checkBox = new CheckBox(this);
        checkBox.setText(str);
        checkBox.setTextColor(-1);
        checkBox.setTextSize(2, 15);
        checkBox.setPadding(dp(8), dp(10), dp(8), dp(10));
        checkBox.setChecked(z);
        OptionSpeech.attach(checkBox, onCheckedChangeListener);
        return checkBox;
    }

    public void addDotToPendingChord(int i, View view) {
        if (i >= 1 && i <= 8) {
            this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
            if (!this.pendingChordDots[i]) {
                this.pendingChordDots[i] = true;
                triggerFeedback(view, 22L, 24, 40);
                if (this.brailleCanvasView != null) {
                    this.brailleCanvasView.invalidate();
                }
            }
            this.mainHandler.postDelayed(this.singleFingerCommitRunnable, this.letterDelayMs);
        }
    }

    private void clearPendingDots() {
        this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
        for (int i = 1; i <= 8; i++) {
            this.pendingChordDots[i] = false;
        }
        if (this.brailleCanvasView != null) {
            this.brailleCanvasView.invalidate();
        }
    }

    public void commitPendingDotsNow() {
        this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 8; i++) {
            if (this.pendingChordDots[i]) {
                sb.append(i);
                this.pendingChordDots[i] = false;
            }
        }
        if (this.brailleCanvasView != null) {
            this.brailleCanvasView.invalidate();
        }
        String sb2 = sb.toString();
        if (sb2.length() == 0) {
            return;
        }
        queueInputChord(sb2);
    }

    private void processBrailleChord(String str) {
        if (consumeTapCommand(str)) {
            return;
        }
        if (this.gesturePractice) {
            announceDotLocator("Đã nhận chấm ".concat(str));
            return;
        }
        if (tryScienceSymbol(str) || tryMusicSymbol(str) || captureGrade2(str)) {
            return;
        }
        String extendedCell = EightDotMode.extendedCell(str);
        if (extendedCell != null) {
            insertTextAtCursor(extendedCell);
            speakTyping(str, true);
            return;
        }
        String str2 = this.dotsToCharMap.get(str);
        if (str2 == null && "3456".equals(str)) {
            str2 = "dấu báo số";
        }
        if (str2 == null) {
            triggerFeedback(this.brailleCanvasView, 70L, 21, 110);
            speak(new StringBuffer().append("Chưa có chấm ").append(str).toString(), true);
            return;
        }
        triggerFeedback(this.brailleCanvasView, 40L, 25, 65, "dấu viết hoa".equals(str2) ? 1 : 0);
        if ("dấu viết hoa".equals(str2)) {
            if (this.capsLockSticky) {
                this.capsLockSticky = false;
                this.capsLockWord = false;
                this.nextCharCapital = false;
                this.capitalSignCount = 0;
                speakTyping("Tắt khóa viết hoa", true);
                return;
            }
            this.capitalSignCount++;
            if (this.capitalSignCount >= 3) {
                this.capsLockSticky = true;
                this.capsLockWord = false;
                this.nextCharCapital = false;
                this.capitalSignCount = 0;
                speakTyping("Bật khóa viết hoa. Bấm dấu viết hoa một lần để tắt", true);
                return;
            }
            if (this.capitalSignCount == 2) {
                this.capsLockWord = true;
                speakTyping("Viết hoa cả từ", true);
                return;
            } else {
                this.nextCharCapital = true;
                speakTyping("Viết hoa", true);
                return;
            }
        }
        this.capitalSignCount = 0;
        if ("dấu báo số".equals(str2)) {
            if (this.numberModeActive) {
                this.numberModeActive = false;
                speakTyping("Chế độ chữ cái", true);
                return;
            } else {
                this.numberModeActive = true;
                speakTyping("Chế độ số", true);
                return;
            }
        }
        if (this.numberModeActive) {
            String convertDotsToDigit = convertDotsToDigit(str);
            if (convertDotsToDigit != null) {
                insertTextAtCursor(convertDotsToDigit);
                if (this.echoMode == 0 || this.echoMode == 1) {
                    speak(convertDotsToDigit, true);
                    return;
                }
                return;
            }
            if (!isNumericSeparator(str2)) {
                this.numberModeActive = false;
            }
        }
        if (isVietnameseToneKey(str2)) {
            this.carriedToneName = str2;
            this.carriedToneCursor = this.cursorPos;
            boolean applyCarriedToneToWord = applyCarriedToneToWord();
            this.carriedToneUsed = applyCarriedToneToWord;
            if (applyCarriedToneToWord) {
                speakTyping(new StringBuffer().append(new StringBuffer().append(str2).append(", ").toString()).append(getWordAroundCursor()).toString(), true);
            } else {
                speakTyping(new StringBuffer().append(str2).append("").toString(), true);
            }
            updateVirtualInputDisplay();
            return;
        }
        String str3 = str2;
        if (this.nextCharCapital || this.capsLockWord || this.capsLockSticky) {
            str3 = str3.toUpperCase(new Locale("vi", "VN"));
            this.nextCharCapital = false;
        }
        boolean z = this.carriedToneName != null && this.carriedToneCursor == this.cursorPos && str3.length() == 1 && Character.isLetter(str3.charAt(0));
        insertTextAtCursor(str3);
        String str4 = str3;
        if (z) {
            if (applyCarriedToneToWord()) {
                this.carriedToneUsed = true;
            }
            this.carriedToneCursor = this.cursorPos;
            if (this.cursorPos > 0 && this.cursorPos <= this.textBuffer.length()) {
                str4 = String.valueOf(this.textBuffer.charAt(this.cursorPos - 1));
            }
            updateVirtualInputDisplay();
        } else {
            this.carriedToneName = (String) null;
            this.carriedToneCursor = -1;
        }
        if (this.echoMode == 0 || this.echoMode == 1) {
            speak(describeTextForSpeech(str4), true);
        }
    }

    private String convertDotsToDigit(String str) {
        return "1".equals(str) ? "1" : "12".equals(str) ? "2" : "14".equals(str) ? "3" : "145".equals(str) ? "4" : "15".equals(str) ? "5" : "124".equals(str) ? "6" : "1245".equals(str) ? "7" : "125".equals(str) ? "8" : "24".equals(str) ? "9" : "245".equals(str) ? "0" : (String) null;
    }

    private void insertTextAtCursor(String str) {
        String capitalizeLineTextIfNeeded = capitalizeLineTextIfNeeded(str);
        if (capitalizeLineTextIfNeeded.contains(" ")) {
            this.numberModeActive = false;
        }
        this.cursorPos = Math.max(0, Math.min(this.cursorPos, this.textBuffer.length()));
        this.textBuffer.insert(this.cursorPos, capitalizeLineTextIfNeeded);
        this.cursorPos += capitalizeLineTextIfNeeded.length();
        updateVirtualInputDisplay();
    }

    private int vowelRowOf(char c) {
        char lowerCase = Character.toLowerCase(c);
        for (int i = 0; i < VIET_VOWELS.length; i++) {
            for (int i2 = 0; i2 < 6; i2++) {
                if (VIET_VOWELS[i][i2].charAt(0) == lowerCase) {
                    return i;
                }
            }
        }
        return -1;
    }

    private int toneIndexOf(String str) {
        if ("dấu sắc".equals(str)) {
            return 1;
        }
        if ("dấu huyền".equals(str)) {
            return 2;
        }
        if ("dấu hỏi".equals(str)) {
            return 3;
        }
        if ("dấu ngã".equals(str)) {
            return 4;
        }
        return "dấu nặng".equals(str) ? 5 : -1;
    }

    private boolean applyCarriedToneToWord() {
        char charAt;
        int i = toneIndexOf(this.carriedToneName);
        if (i < 0) {
            return false;
        }
        int max = Math.max(0, Math.min(this.cursorPos, this.textBuffer.length()));
        int i2 = max;
        while (i2 > 0 && (charAt = this.textBuffer.charAt(i2 - 1)) != ' ' && charAt != '\n') {
            i2--;
        }
        if (i2 >= max) {
            return false;
        }
        int i3 = max - i2;
        int[] iArr = new int[i3];
        for (int i4 = 0; i4 < i3; i4++) {
            iArr[i4] = vowelRowOf(this.textBuffer.charAt(i2 + i4));
        }
        int i5 = -1;
        int i6 = 0;
        while (true) {
            if (i6 >= i3) {
                break;
            }
            if (iArr[i6] < 0) {
                i6++;
            } else {
                i5 = i6;
                break;
            }
        }
        if (i5 < 0) {
            return false;
        }
        if (i5 > 0 && i5 + 1 < i3 && iArr[i5 + 1] >= 0) {
            char lowerCase = Character.toLowerCase(this.textBuffer.charAt((i2 + i5) - 1));
            if (lowerCase == 'q' && iArr[i5] == 9) {
                i5++;
            } else if (lowerCase == 'g' && iArr[i5] == 5) {
                i5++;
            }
        }
        int i7 = i5;
        int i8 = i5;
        while (i8 + 1 < i3 && iArr[i8 + 1] >= 0) {
            i8++;
        }
        int i9 = (i8 - i7) + 1;
        boolean z = i8 + 1 < i3;
        int i10 = -1;
        for (int i11 = i8; i11 >= i7; i11--) {
            int i12 = iArr[i11];
            if (i12 == 1 || i12 == 2 || i12 == 4 || i12 == 7 || i12 == 8 || i12 == 10) {
                i10 = i11;
                break;
            }
        }
        if (i10 < 0) {
            if (i9 == 1) {
                i10 = i7;
            } else if (i9 == 2) {
                int i13 = iArr[i7];
                int i14 = iArr[i8];
                i10 = z || ((i13 == 6 && (i14 == 0 || i14 == 3)) || (i13 == 9 && i14 == 11)) ? i8 : i7;
            } else if (i9 == 3) {
                i10 = i7 + 1;
            } else {
                i10 = i8;
            }
        }
        StringBuilder sb = new StringBuilder();
        int i15 = 0;
        while (i15 < i3) {
            char charAt2 = this.textBuffer.charAt(i2 + i15);
            if (iArr[i15] >= 0) {
                String str = VIET_VOWELS[iArr[i15]][i15 == i10 ? i : 0];
                if (Character.isUpperCase(charAt2)) {
                    str = str.toUpperCase(new Locale("vi", "VN"));
                }
                sb.append(str);
            } else {
                sb.append(charAt2);
            }
            i15++;
        }
        this.textBuffer.replace(i2, max, sb.toString());
        return true;
    }

    private boolean isVietnameseToneKey(String str) {
        return "dấu sắc".equals(str) || "dấu huyền".equals(str) || "dấu hỏi".equals(str) || "dấu ngã".equals(str) || "dấu nặng".equals(str);
    }

    private boolean applyVietnameseToneBeforeCursor(String str) {
        char charAt;
        if (this.textBuffer.length() == 0 || this.cursorPos <= 0) {
            return false;
        }
        int toneIdx = -1;
        if ("dấu sắc".equals(str)) {
            toneIdx = 1;
        } else if ("dấu huyền".equals(str)) {
            toneIdx = 2;
        } else if ("dấu hỏi".equals(str)) {
            toneIdx = 3;
        } else if ("dấu ngã".equals(str)) {
            toneIdx = 4;
        } else if ("dấu nặng".equals(str)) {
            toneIdx = 5;
        }
        if (toneIdx == -1) {
            return false;
        }
        String[][] strArr = {new String[]{"a", "á", "à", "ả", "ã", "ạ"}, new String[]{"ă", "ắ", "ằ", "ẳ", "ẵ", "ặ"}, new String[]{"â", "ấ", "ầ", "ẩ", "ẫ", "ậ"}, new String[]{"e", "é", "è", "ẻ", "ẽ", "ẹ"}, new String[]{"ê", "ế", "ề", "ể", "ễ", "ệ"}, new String[]{"i", "í", "ì", "ỉ", "ĩ", "ị"}, new String[]{"o", "ó", "ò", "ỏ", "õ", "ọ"}, new String[]{"ô", "ố", "ồ", "ổ", "ỗ", "ộ"}, new String[]{"ơ", "ớ", "ờ", "ở", "ỡ", "ợ"}, new String[]{"u", "ú", "ù", "ủ", "ũ", "ụ"}, new String[]{"ư", "ứ", "ừ", "ử", "ữ", "ự"}, new String[]{"y", "ý", "ỳ", "ỷ", "ỹ", "ỵ"}};
        int min = Math.min(this.cursorPos, this.textBuffer.length());
        int i = min;
        while (i > 0 && (charAt = this.textBuffer.charAt(i - 1)) != ' ' && charAt != '\n') {
            i--;
        }
        int i2 = -1;
        int i3 = -1;
        boolean z = false;
        for (int i4 = min - 1; i4 >= i; i4--) {
            char charAt2 = this.textBuffer.charAt(i4);
            String valueOf = String.valueOf(charAt2);
            for (int i5 = 0; i5 < strArr.length; i5++) {
                int i6 = 0;
                while (true) {
                    if (i6 >= 6) {
                        break;
                    }
                    if (!strArr[i5][i6].equalsIgnoreCase(valueOf)) {
                        i6++;
                    } else {
                        i2 = i4;
                        i3 = i5;
                        z = Character.isUpperCase(charAt2);
                        if (i5 == 1 || i5 == 2 || i5 == 4 || i5 == 7 || i5 == 8 || i5 == 10) {
                            String str2 = strArr[i3][toneIdx];
                            if (z) {
                                str2 = str2.toUpperCase(new Locale("vi", "VN"));
                            }
                            this.textBuffer.setCharAt(i2, str2.charAt(0));
                            return true;
                        }
                    }
                }
                if (i2 == i4) {
                    break;
                }
            }
            if (i2 != -1) {
                break;
            }
        }
        if (i2 != -1 && i3 != -1) {
            String str3 = strArr[i3][toneIdx];
            if (z) {
                str3 = str3.toUpperCase(new Locale("vi", "VN"));
            }
            this.textBuffer.setCharAt(i2, str3.charAt(0));
            return true;
        }
        return false;
    }

    public void dispatchSwipeGesture(int i, String str, boolean z) {
        String str2;
        clearPendingDots();
        if (z) {
            if ("DOWN".equals(str)) {
                str2 = GES_GLOBAL_DOWN_2;
            } else if ("UP".equals(str)) {
                str2 = GES_GLOBAL_UP_2;
            } else {
                str2 = "LEFT".equals(str) ? GES_GLOBAL_LEFT_2 : GES_GLOBAL_RIGHT_2;
            }
        } else if (this.usePerDotGestures && i >= 1 && i <= 8) {
            str2 = new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("DOT").append(i).toString()).append("_").toString()).append(str).toString();
        } else if ("DOWN".equals(str)) {
            str2 = GES_GLOBAL_DOWN_1;
        } else if ("UP".equals(str)) {
            str2 = GES_GLOBAL_UP_1;
        } else {
            str2 = "LEFT".equals(str) ? GES_GLOBAL_LEFT_1 : GES_GLOBAL_RIGHT_1;
        }
        String str3 = this.gestureActionMap.get(str2);
        if (reportPracticeGesture(str2, str3) || str3 == null || ACT_NONE.equals(str3)) {
            return;
        }
        executeAction(str3);
    }

    private void executeActionInternal(String str) {
        if (handleGrade2Action(str)) {
            return;
        }
        if ("LOCATE_INDEX_DOTS".equals(str)) {
            BraillePhoneCanvasView braillePhoneCanvasView = this.brailleCanvasView;
            announceDotLocator((braillePhoneCanvasView == null || !braillePhoneCanvasView.armDotLocator()) ? "Hãy bật Rung định vị chấm 1 và 4 trong cài đặt." : "Dò chấm 1 và 4. Rê một ngón, rồi nhấc để gõ.");
            return;
        }
        if ("PLACE_DOTS_IN_ORDER".equals(str)) {
            BraillePhoneCanvasView braillePhoneCanvasView2 = this.brailleCanvasView;
            if (braillePhoneCanvasView2 != null) {
                braillePhoneCanvasView2.startOrderedCalibration();
                return;
            }
            return;
        }
        if (executeWritingAction(str)) {
            return;
        }
        this.cursorPos = Math.max(0, Math.min(this.cursorPos, this.textBuffer.length()));
        long currentTimeMillis = System.currentTimeMillis();
        this.capitalSignCount = 0;
        this.carriedToneName = (String) null;
        this.carriedToneCursor = -1;
        this.carriedToneUsed = false;
        if (ACT_SPACE.equals(str)) {
            this.numberModeActive = false;
            this.capsLockWord = false;
            if (this.doubleSpacePeriod && currentTimeMillis - this.lastSpaceTimeMs <= DOUBLE_SPACE_THRESHOLD_MS && this.cursorPos >= 2 && this.textBuffer.charAt(this.cursorPos - 1) == ' ' && this.textBuffer.charAt(this.cursorPos - 2) != ' ' && this.textBuffer.charAt(this.cursorPos - 2) != '.') {
                this.textBuffer.replace(this.cursorPos - 1, this.cursorPos, ". ");
                this.cursorPos++;
                this.lastSpaceTimeMs = 0L;
                if (this.autoCapitalize) {
                    this.nextCharCapital = true;
                }
                triggerFeedback(this.brailleCanvasView, 45L, 25, 70, 2);
                speakTyping("Chấm câu", true);
            } else {
                String wordBeforeCursor = getWordBeforeCursor();
                insertTextAtCursor(" ");
                this.lastSpaceTimeMs = currentTimeMillis;
                triggerFeedback(this.brailleCanvasView, 30L, 25, 50, 2);
                if ((this.echoMode == 0 || this.echoMode == 2) && wordBeforeCursor.length() > 0) {
                    speak(wordBeforeCursor, true);
                } else {
                    speakTyping("Dấu cách", true);
                }
            }
        } else if (ACT_BACKSPACE.equals(str)) {
            if (this.cursorPos <= 0 || this.textBuffer.length() <= 0) {
                speak("không có kí tự để xoá", true);
            } else {
                char charAt = this.textBuffer.charAt(this.cursorPos - 1);
                this.textBuffer.deleteCharAt(this.cursorPos - 1);
                this.cursorPos--;
                triggerFeedback(this.brailleCanvasView, 40L, 26, 60);
                speak(new StringBuffer().append("Đã xóa ").append(describeCharForSpeech(charAt)).toString(), true);
            }
        } else if (ACT_DELETE_WORD.equals(str)) {
            if (this.cursorPos > 0 && this.textBuffer.length() > 0) {
                int i = this.cursorPos;
                while (i > 0 && this.textBuffer.charAt(i - 1) == ' ') {
                    i--;
                }
                while (i > 0 && this.textBuffer.charAt(i - 1) == ' ' && this.textBuffer.charAt(i - 1) != '\n') {
                    i--;
                }
                String trim = this.textBuffer.substring(i, this.cursorPos).trim();
                this.textBuffer.delete(i, this.cursorPos);
                this.cursorPos = i;
                triggerFeedback(this.brailleCanvasView, 55L, 26, 85);
                speak(new StringBuffer().append("Đã xóa từ ").append(trim).toString(), true);
            } else {
                speak("Không có từ để xóa", true);
            }
        } else if (ACT_DELETE_LINE.equals(str)) {
            if (this.textBuffer.length() == 0) {
                speak("không có dòng để xoá", true);
                return;
            }
            if (currentTimeMillis - this.lastDeleteLineRequestMs > DOUBLE_SWIPE_CONFIRM_MS) {
                this.lastDeleteLineRequestMs = currentTimeMillis;
                triggerFeedback(this.brailleCanvasView, 50L, 28, 90);
                speak("Vuốt thêm 1 lần nữa để xác nhận xóa cả dòng", true);
                return;
            }
            this.lastDeleteLineRequestMs = 0L;
            int lineStart = getLineStart(this.cursorPos);
            int lineEnd = getLineEnd(this.cursorPos);
            String substring = this.textBuffer.substring(lineStart, lineEnd);
            this.textBuffer.delete(lineStart, Math.min(this.textBuffer.length(), lineEnd + 1));
            this.cursorPos = Math.min(lineStart, this.textBuffer.length());
            triggerFeedback(this.brailleCanvasView, 80L, 26, 110);
            speak(new StringBuffer().append("Đã xóa dòng: ").append(substring).toString(), true);
        } else if (ACT_CLEAR_ALL.equals(str)) {
            if (this.textBuffer.length() == 0) {
                speak("không có gì để xoá", true);
                return;
            }
            if (currentTimeMillis - this.lastClearAllRequestMs > DOUBLE_SWIPE_CONFIRM_MS) {
                this.lastClearAllRequestMs = currentTimeMillis;
                triggerFeedback(this.brailleCanvasView, 50L, 28, 90);
                speak("Vuốt thêm 1 lần nữa để xóa toàn bộ văn bản", true);
                return;
            } else {
                this.lastClearAllRequestMs = 0L;
                this.textBuffer.setLength(0);
                this.cursorPos = 0;
                this.markPos = -1;
                triggerFeedback(this.brailleCanvasView, 90L, 26, 120);
                speak("Đã xóa toàn bộ văn bản", true);
            }
        } else if (ACT_ENTER.equals(str)) {
            this.numberModeActive = false;
            this.capsLockWord = false;
            if (this.autoCapitalize) {
                this.nextCharCapital = true;
            }
            insertTextAtCursor("\n");
            if (this.capitalizeLine) {
                this.capitalizeLinePending = true;
            }
            triggerFeedback(this.brailleCanvasView, 45L, 25, 70);
            speak("Xuống dòng", true);
        } else if (ACT_MOVE_CHAR_NEXT.equals(str)) {
            if (this.cursorPos < this.textBuffer.length()) {
                char charAt2 = this.textBuffer.charAt(this.cursorPos);
                this.cursorPos++;
                triggerFeedback(this.brailleCanvasView, 20L, 24, 35);
                speak(describeCharForSpeech(charAt2), true);
            } else {
                speak("Cuối văn bản", true);
            }
        } else if (ACT_MOVE_CHAR_PREV.equals(str)) {
            if (this.cursorPos <= 0) {
                speak("Đầu văn bản", true);
            } else {
                this.cursorPos--;
                char charAt3 = this.textBuffer.charAt(this.cursorPos);
                triggerFeedback(this.brailleCanvasView, 20L, 24, 35);
                speak(describeCharForSpeech(charAt3), true);
            }
        } else if (ACT_MOVE_WORD_NEXT.equals(str)) {
            if (this.cursorPos < this.textBuffer.length()) {
                while (this.cursorPos < this.textBuffer.length() && this.textBuffer.charAt(this.cursorPos) != ' ' && this.textBuffer.charAt(this.cursorPos) != '\n') {
                    this.cursorPos++;
                }
                while (this.cursorPos < this.textBuffer.length() && (this.textBuffer.charAt(this.cursorPos) == ' ' || this.textBuffer.charAt(this.cursorPos) == '\n')) {
                    this.cursorPos++;
                }
                triggerFeedback(this.brailleCanvasView, 25L, 24, 40);
                String wordAroundCursor = getWordAroundCursor();
                speak(wordAroundCursor.length() > 0 ? wordAroundCursor : "Cuối văn bản", true);
            } else {
                speak("Cuối văn bản", true);
            }
        } else if (ACT_MOVE_WORD_PREV.equals(str)) {
            if (this.cursorPos > 0) {
                while (this.cursorPos > 0 && (this.textBuffer.charAt(this.cursorPos - 1) == ' ' || this.textBuffer.charAt(this.cursorPos - 1) == '\n')) {
                    this.cursorPos--;
                }
                while (this.cursorPos > 0 && this.textBuffer.charAt(this.cursorPos - 1) != ' ' && this.textBuffer.charAt(this.cursorPos - 1) != '\n') {
                    this.cursorPos--;
                }
                triggerFeedback(this.brailleCanvasView, 25L, 24, 40);
                String wordAroundCursor2 = getWordAroundCursor();
                speak(wordAroundCursor2.length() > 0 ? wordAroundCursor2 : "Đầu văn bản", true);
            } else {
                speak("Đầu văn bản", true);
            }
        } else if (ACT_MOVE_LINE_NEXT.equals(str)) {
            int lineEnd2 = getLineEnd(this.cursorPos);
            if (lineEnd2 >= this.textBuffer.length()) {
                speak("Dòng cuối cùng", true);
            } else {
                this.cursorPos = lineEnd2 + 1;
                speak(getCurrentLineText(), true);
            }
        } else if (ACT_MOVE_LINE_PREV.equals(str)) {
            int lineStart2 = getLineStart(this.cursorPos);
            if (lineStart2 <= 0) {
                speak("Dòng đầu tiên", true);
            } else {
                this.cursorPos = getLineStart(lineStart2 - 1);
                speak(getCurrentLineText(), true);
            }
        } else if (ACT_MOVE_START.equals(str)) {
            this.cursorPos = 0;
            speak("Đầu văn bản", true);
        } else if (ACT_MOVE_END.equals(str)) {
            this.cursorPos = this.textBuffer.length();
            speak("Cuối văn bản", true);
        } else if (ACT_READ_CHAR.equals(str)) {
            if (this.cursorPos < this.textBuffer.length()) {
                speak(describeCharForSpeech(this.textBuffer.charAt(this.cursorPos)), true);
            } else if (this.cursorPos > 0) {
                speak(describeCharForSpeech(this.textBuffer.charAt(this.cursorPos - 1)), true);
            } else {
                speak("Trống", true);
            }
        } else if (ACT_READ_WORD.equals(str)) {
            String wordAroundCursor3 = getWordAroundCursor();
            speak(wordAroundCursor3.length() > 0 ? wordAroundCursor3 : "Chưa có từ nào", true);
        } else if (ACT_READ_LINE.equals(str)) {
            String currentLineText = getCurrentLineText();
            speak(currentLineText.length() > 0 ? currentLineText : "Dòng trống", true);
        } else if (ACT_SPEAK_TEXT.equals(str)) {
            String trim2 = this.textBuffer.toString().trim();
            speak(trim2.length() > 0 ? trim2 : "Ô nhập liệu đang trống", true);
        } else if (ACT_SPEAK_STATS.equals(str)) {
            String sb = this.textBuffer.toString();
            int length = sb.length();
            String trim3 = sb.trim();
            speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Thống kê: ").append(length).toString()).append(" ký tự, ").toString()).append(trim3.length() == 0 ? 0 : trim3.split("\\s+").length).toString()).append(" từ, ").toString()).append(sb.length() == 0 ? 0 : sb.split("\n", -1).length).toString()).append(" dòng.").toString(), true);
        } else if (ACT_SET_MARK.equals(str)) {
            this.markPos = this.cursorPos;
            triggerFeedback(this.brailleCanvasView, 50L, 25, 80);
            speak(new StringBuffer().append(new StringBuffer().append("Đã cắm mốc chọn văn bản tại vị trí ").append(this.markPos).toString()).append(". Di chuyển con trỏ rồi vuốt chấm 6 xuống để chọn Sao chép hoặc Cắt.").toString(), true);
        } else if (ACT_CYCLE_SELECTION_MENU.equals(str)) {
            this.currentSelectionMenuIndex = (this.currentSelectionMenuIndex + 1) % this.selectionMenuOptions.length;
            String str2 = this.selectionMenuOptions[this.currentSelectionMenuIndex];
            triggerFeedback(this.brailleCanvasView, 25L, 24, 45);
            speak(new StringBuffer().append(new StringBuffer().append("Menu: ").append(str2).toString()).append(". Vuốt chấm 6 sang trái để thực hiện.").toString(), true);
        } else if (ACT_EXEC_SELECTION_MENU.equals(str)) {
            executeSelectionMenuItem(this.currentSelectionMenuIndex);
        } else if (ACT_TOGGLE_PRIVACY.equals(str)) {
            this.privacyScreenActive = !this.privacyScreenActive;
            savePhoneOptions();
            if (this.brailleCanvasView != null) {
                this.brailleCanvasView.invalidate();
            }
            speak(this.privacyScreenActive ? "Đã bật ẩn màn hình" : "Đã tắt ẩn màn hình", true);
        } else if (ACT_CYCLE_FEEDBACK.equals(str)) {
            int i2 = this.feedbackMode;
            this.feedbackMode = i2 == 0 ? 3 : i2 == 3 ? 1 : i2 == 1 ? 2 : 0;
            refreshVibrationStatus();
            savePhoneOptions();
            speak(new StringBuffer().append("Phản hồi ").append(new String[]{"Âm thanh và rung", "Chỉ rung", "Chỉ âm thanh", "Tắt phản hồi"}[this.feedbackMode]).toString(), true);
        } else if (handleMeridianTextAction(str)) {
            return;
        } else if (ACT_CYCLE_ECHO.equals(str)) {
            int i3 = this.echoMode;
            this.echoMode = i3 == 0 ? 3 : i3 == 3 ? 1 : i3 == 1 ? 2 : 0;
            savePhoneOptions();
            speak(new StringBuffer().append("Đọc khi gõ: ").append(new String[]{"Từ và ký tự", "Ký tự", "Từ", "Không đọc"}[this.echoMode]).toString(), true);
        } else if (ACT_START_CALIBRATION.equals(str)) {
            if (this.brailleCanvasView != null) {
                this.brailleCanvasView.startTwoTouchCalibration();
            }
        } else if (ACT_TOGGLE_EMOJI.equals(str)) {
            speak("Chế độ biểu tượng cảm xúc chỉ dùng được khi gõ bằng bàn phím chữ nổi trong ứng dụng khác.", true);
        } else if (ACT_EXIT_KEYBOARD.equals(str)) {
            exitFullScreenKeyboardMode();
            return;
        }
        updateVirtualInputDisplay();
    }

    private void executeSelectionMenuItem(int i) {
        int length;
        CharSequence text;
        int min = this.markPos >= 0 ? Math.min(this.markPos, this.cursorPos) : 0;
        if (this.markPos >= 0) {
            length = Math.max(this.markPos, this.cursorPos);
        } else {
            length = this.textBuffer.length();
        }
        int i2 = length;
        int max = Math.max(0, Math.min(min, this.textBuffer.length()));
        int max2 = Math.max(0, Math.min(i2, this.textBuffer.length()));
        ClipboardManager clipboardManager = (ClipboardManager) getSystemService("clipboard");
        switch (i) {
            case 0:
                String substring = this.textBuffer.substring(max, max2);
                speak(substring.length() > 0 ? new StringBuffer().append("Vùng chọn: ").append(substring).toString() : "Chưa có văn bản trong vùng chọn", true);
                break;
            case 1:
                String substring2 = this.textBuffer.substring(max, max2);
                if (substring2.length() > 0 && clipboardManager != null) {
                    clipboardManager.setPrimaryClip(ClipData.newPlainText("BrailleText", substring2));
                    speak(new StringBuffer().append("Đã sao chép: ").append(substring2).toString(), true);
                    break;
                } else {
                    speak("Không có nội dung để sao chép", true);
                }
                break;
            case 2:
                String substring3 = this.textBuffer.substring(max, max2);
                if (substring3.length() > 0 && clipboardManager != null) {
                    clipboardManager.setPrimaryClip(ClipData.newPlainText("BrailleText", substring3));
                    this.textBuffer.delete(max, max2);
                    this.cursorPos = max;
                    this.markPos = -1;
                    speak(new StringBuffer().append("Đã cắt: ").append(substring3).toString(), true);
                    break;
                } else {
                    speak("Không có nội dung để cắt", true);
                }
                break;
            case 3:
                if (clipboardManager != null && clipboardManager.hasPrimaryClip() && clipboardManager.getPrimaryClip().getItemCount() > 0 && (text = clipboardManager.getPrimaryClip().getItemAt(0).getText()) != null && text.length() > 0) {
                    insertTextAtCursor(text.toString());
                    speak(new StringBuffer().append("Đã dán: ").append((Object) text).toString(), true);
                    break;
                } else {
                    speak("Bộ nhớ tạm đang trống", true);
                }
                break;
            case 4:
                if (max2 > max) {
                    String substring4 = this.textBuffer.substring(max, max2);
                    this.textBuffer.delete(max, max2);
                    this.cursorPos = max;
                    this.markPos = -1;
                    speak(new StringBuffer().append("Đã xóa vùng chọn: ").append(substring4).toString(), true);
                    break;
                } else {
                    speak("Chưa chọn vùng văn bản nào", true);
                    break;
                }
            case 5:
                this.markPos = 0;
                this.cursorPos = this.textBuffer.length();
                speak("Đã chọn toàn bộ văn bản", true);
                break;
            case 6:
                exitFullScreenKeyboardMode();
                break;
        }
    }

    private String getWordBeforeCursor() {
        int min = Math.min(this.cursorPos, this.textBuffer.length());
        while (min > 0 && this.textBuffer.charAt(min - 1) == ' ') {
            min--;
        }
        int i = min;
        while (min > 0 && this.textBuffer.charAt(min - 1) != ' ' && this.textBuffer.charAt(min - 1) != '\n') {
            min--;
        }
        return this.textBuffer.substring(min, i);
    }

    private String getWordAroundCursor() {
        if (this.textBuffer.length() == 0) {
            return "";
        }
        int min = Math.min(this.cursorPos, this.textBuffer.length() - 1);
        if (min < 0) {
            return "";
        }
        if (this.textBuffer.charAt(min) == ' ' && min > 0) {
            min--;
        }
        int i = min;
        while (i > 0 && this.textBuffer.charAt(i - 1) != ' ' && this.textBuffer.charAt(i - 1) != '\n') {
            i--;
        }
        int i2 = min;
        while (i2 < this.textBuffer.length() && this.textBuffer.charAt(i2) != ' ' && this.textBuffer.charAt(i2) != '\n') {
            i2++;
        }
        return this.textBuffer.substring(i, i2).trim();
    }

    private int getLineStart(int i) {
        int max = Math.max(0, Math.min(i, this.textBuffer.length()));
        while (max > 0 && this.textBuffer.charAt(max - 1) != '\n') {
            max--;
        }
        return max;
    }

    private int getLineEnd(int i) {
        int max = Math.max(0, Math.min(i, this.textBuffer.length()));
        while (max < this.textBuffer.length() && this.textBuffer.charAt(max) != '\n') {
            max++;
        }
        return max;
    }

    private String getCurrentLineText() {
        return this.textBuffer.substring(getLineStart(this.cursorPos), getLineEnd(this.cursorPos));
    }

    class BraillePhoneCanvasView extends View {
        private static final int CAL_NONE = 0;
        private static final int CAL_STEP_123 = 1;
        private static final int CAL_STEP_456 = 2;
        private final Paint activeDotPaint;
        private final Map<Integer, FingerTrace> activeFingers;
        private final Paint borderPaint;
        private final Paint bottomHalfPaint;
        private boolean calCountErrorSpoken;
        private boolean calHoldLocked;
        private final Runnable calibrationHoldRunnable;
        private int calibrationStep;
        private final RectF cellRect;
        private boolean chordCommittedOnTouch;
        private final Runnable chordTouchCommitRunnable;
        boolean commandTouch;
        private boolean dotCommittedDuringExplore;
        private final Runnable exploreHoldRunnable;
        private long firstCommandUp;
        private final List<FingerTrace> gestureFingers;
        private int hoverCurrentDot;
        private long lastCommandDown;
        private int locatorLastDot;
        private int locatorPhase;
        private int maxPointersInChord;
        private int orderedDot;
        private boolean orderedDown;
        private int orderedLimit;
        private int orderedOnly;
        private boolean orderedPointValid;
        private float orderedPointX;
        private float orderedPointY;
        private float[] orderedX;
        private float[] orderedY;
        private boolean positionTestActive;
        private boolean practiceActive;
        private int practiceDots;
        private int practicePeak;
        private String simultaneousSwipeKey;
        private final Paint subPaint;
        private boolean swipeDetected;
        private final MainActivity this$0;
        private final Paint titlePaint;
        private final Paint topHalfPaint;

        private void announceNextDot(int i) {
            this.this$0.announceDotLocator("Đặt một ngón rồi nhấc ở vị trí chấm " + i);
        }

        private void continueHeldSwipe(FingerTrace fingerTrace) {
            if (fingerTrace == null || this.dotCommittedDuringExplore || this.maxPointersInChord != CAL_STEP_456) {
                return;
            }
            Map<Integer, FingerTrace> map = this.activeFingers;
            if (map.size() == CAL_STEP_123 && HoldSwipeSettings.isEnabled(getContext())) {
                FingerTrace next = map.values().iterator().next();
                if (tryHeldSwipe(next, fingerTrace)) {
                    this.chordCommittedOnTouch = true;
                    List<FingerTrace> list = this.gestureFingers;
                    list.clear();
                    list.add(next);
                }
            }
        }

        private boolean handleLocatorTouch(MotionEvent motionEvent) {
            int resolveDotAt;
            int i = this.locatorPhase;
            if (i != 0) {
                int actionMasked = motionEvent.getActionMasked();
                if (i == CAL_STEP_123) {
                    if (actionMasked == 0) {
                        this.locatorPhase = CAL_STEP_456;
                    }
                }
                if (actionMasked == CAL_STEP_123 || actionMasked == 3) {
                    this.locatorPhase = CAL_NONE;
                    this.locatorLastDot = CAL_NONE;
                    this.this$0.announceDotLocator("Đã kết thúc dò vị trí. Có thể gõ.");
                } else if ((actionMasked == 0 || actionMasked == CAL_STEP_456) && (resolveDotAt = resolveDotAt(motionEvent.getX(), motionEvent.getY())) != this.locatorLastDot) {
                    this.locatorLastDot = resolveDotAt;
                    DotLocatorSettings.vibrateForDot(getContext(), resolveDotAt);
                }
                return true;
            }
            return false;
        }

        private boolean handleOrderedTouch(MotionEvent event) {
            int dot = this.orderedDot;
            if (dot == 0) {
                return false;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_HOVER_ENTER) {
                this.orderedPointValid = false;
                this.orderedDown = true;
                sampleOrderedPoint(event);
                return true;
            }
            if (action == MotionEvent.ACTION_HOVER_MOVE) {
                this.orderedDown = true;
                sampleOrderedPoint(event);
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (this.orderedDown) {
                    sampleOrderedPoint(event);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                this.orderedDown = false;
                this.orderedPointValid = false;
                announceNextDot(dot);
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_HOVER_EXIT) {
                if (!this.orderedDown) {
                    return true;
                }
                this.orderedDown = false;
                boolean valid = this.orderedPointValid;
                this.orderedPointValid = false;
                if (!valid) {
                    announceNextDot(dot);
                    return true;
                }
                float px = this.orderedPointX;
                float py = this.orderedPointY;
                int limit = this.orderedOnly != 0 ? this.orderedLimit : dot - 1;
                for (int other = 1; other <= limit; other++) {
                    if (this.orderedOnly != 0 && other == dot) {
                        continue;
                    }
                    int idx = mapOrderedIndex(other);
                    float dx = this.orderedX[idx] - px;
                    float dy = this.orderedY[idx] - py;
                    if (dx * dx + dy * dy < 0.001f) {
                        MainActivity.this.announceDotLocator(
                                "Vị trí này quá gần chấm " + other + ". Hãy đặt lại chấm " + dot);
                        return true;
                    }
                }
                int targetIdx = mapOrderedIndex(dot);
                this.orderedX[targetIdx] = px;
                this.orderedY[targetIdx] = py;
                if (this.orderedOnly != 0 || dot == this.orderedLimit) {
                    this.orderedDot = 0;
                    if (this.orderedLimit == 8) {
                        EightDotMode.savePoints(getContext(), this.orderedX, this.orderedY);
                        invalidate();
                        MainActivity.this.announceDotLocator("Đã lưu tám chấm. Có thể gõ.");
                    } else {
                        float w = (float) getWidth();
                        float h = (float) getHeight();
                        for (int i = 1; i <= 6; i++) {
                            this.orderedX[i] *= w;
                            this.orderedY[i] *= h;
                        }
                        MainActivity.this.saveOrderedCalibration(this.orderedX, this.orderedY);
                        invalidate();
                        MainActivity.this.announceDotLocator("Đã lưu sáu chấm. Có thể gõ.");
                    }
                    return true;
                }
                this.orderedDot = dot + 1;
                announceNextDot(this.orderedDot);
                return true;
            }
            return true;
        }

        private int mapOrderedIndex(int i) {
            return this.orderedLimit != 8 ? applyStyleMapping(i) : i;
        }

        private void recordPracticeTouch(MotionEvent motionEvent) {
            int actionMasked = motionEvent.getActionMasked();
            if (actionMasked != 3) {
                if (actionMasked != CAL_STEP_123) {
                    if (actionMasked != 5) {
                        if (actionMasked != 0) {
                            return;
                        }
                        this.practiceDots = actionMasked;
                        this.practicePeak = actionMasked;
                    }
                    this.practicePeak = Math.max(motionEvent.getPointerCount(), this.practicePeak);
                    int actionIndex = motionEvent.getActionIndex();
                    int resolveDotAt = resolveDotAt(motionEvent.getX(actionIndex), motionEvent.getY(actionIndex));
                    if (resolveDotAt < CAL_STEP_123 || resolveDotAt > 8) {
                        return;
                    }
                    this.practiceDots |= CAL_STEP_123 << resolveDotAt;
                    return;
                }
                int i = this.practiceDots;
                if (i != 0) {
                    this.this$0.announceDotLocator(PracticeSpeech.describe(i, this.practicePeak));
                }
            }
            this.practiceDots = CAL_NONE;
            this.practicePeak = CAL_NONE;
        }

        private void recordReleasePosition(MotionEvent motionEvent, int i) {
            if (i == CAL_STEP_123 || i == 6) {
                int actionIndex = motionEvent.getActionIndex();
                FingerTrace fingerTrace = this.activeFingers.get(Integer.valueOf(motionEvent.getPointerId(actionIndex)));
                if (fingerTrace != null) {
                    fingerTrace.currentX = motionEvent.getX(actionIndex);
                    fingerTrace.currentY = motionEvent.getY(actionIndex);
                }
            }
        }

        private void sampleOrderedPoint(MotionEvent motionEvent) {
            int width = getWidth();
            int height = getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            float f = width;
            float f2 = height;
            float x = motionEvent.getX();
            float y = motionEvent.getY();
            if (x < 0.0f || y < 0.0f || x > f || y > f2) {
                return;
            }
            this.orderedPointX = x / f;
            this.orderedPointY = y / f2;
            this.orderedPointValid = true;
        }

        private void samplePosition(MotionEvent motionEvent) {
            if (motionEvent.getActionMasked() == 0) {
                SettingsAdditions.announcePosition(this.this$0, resolveDotAt(motionEvent.getX(), motionEvent.getY()));
            }
        }

        private void trackCommandTouch(MotionEvent motionEvent, int i) {
            if (i == 0) {
                this.commandTouch = this.this$0.isTapCommandArmed();
                this.firstCommandUp = -1L;
            } else {
                if (!this.commandTouch) {
                    return;
                }
                if (i != 5) {
                    if ((i == CAL_STEP_123 || i == 6) && this.firstCommandUp == -1) {
                        this.firstCommandUp = motionEvent.getEventTime();
                        return;
                    }
                    return;
                }
            }
            this.lastCommandDown = motionEvent.getEventTime();
        }

        private void trackSimultaneousSwipe(MotionEvent motionEvent, int i) {
            if (i == 0 || i == 5) {
                this.simultaneousSwipeKey = null;
                return;
            }
            if (i == 6 && this.simultaneousSwipeKey == null && this.calibrationStep == 0 && !this.chordCommittedOnTouch && !this.dotCommittedDuringExplore) {
                this.simultaneousSwipeKey = MultiSwipe.recognize(getContext(), this.gestureFingers, motionEvent);
            }
        }

        private boolean tryExtraSwipe() {
            int i;
            if (this.dotCommittedDuringExplore) {
                return false;
            }
            String str = this.simultaneousSwipeKey;
            if (str != null) {
                MainActivity mainActivity = this.this$0;
                if (mainActivity.executeExtraSwipe(str)) {
                    return true;
                }
                mainActivity.cancelPendingDots();
                return true;
            }
            List<FingerTrace> list = this.gestureFingers;
            int size = list.size();
            if (size == CAL_STEP_123) {
                FingerTrace fingerTrace = list.get(CAL_NONE);
                float f = fingerTrace.currentX - fingerTrace.startX;
                float f2 = fingerTrace.currentY - fingerTrace.startY;
                if (ExtraSwipes.distance(f, f2) < getResources().getDisplayMetrics().density * (LongSwipeSettings.isEnabled(getContext()) ? 150.0f : 120.0f) || (i = fingerTrace.startDot) == 0) {
                    return false;
                }
                return this.this$0.executeExtraSwipe(ExtraSwipes.key(CAL_NONE, i, ExtraSwipes.direction(f, f2)));
            }
            if (size != CAL_STEP_456 || !HoldSwipeSettings.isEnabled(getContext())) {
                return false;
            }
            FingerTrace fingerTrace2 = list.get(CAL_NONE);
            FingerTrace fingerTrace3 = list.get(CAL_STEP_123);
            if (tryHeldSwipe(fingerTrace2, fingerTrace3)) {
                return true;
            }
            return tryHeldSwipe(fingerTrace3, fingerTrace2);
        }

        private boolean tryHeldSwipe(FingerTrace fingerTrace, FingerTrace fingerTrace2) {
            if (fingerTrace2.downTime - fingerTrace.downTime < GestureTiming.swipeLead(getContext())) {
                return false;
            }
            float f = getResources().getDisplayMetrics().density;
            if (ExtraSwipes.distance(fingerTrace.currentX - fingerTrace.startX, fingerTrace.currentY - fingerTrace.startY) > (HoldToleranceSettings.isEnabled(getContext()) ? 30.0f : 18.0f) * f) {
                return false;
            }
            float f2 = fingerTrace2.currentX - fingerTrace2.startX;
            float f3 = fingerTrace2.currentY - fingerTrace2.startY;
            if (ExtraSwipes.distance(f2, f3) < 68.0f * f) {
                return false;
            }
            int i = fingerTrace.startDot;
            int i2 = fingerTrace2.startDot;
            if (i == 0 || i2 == 0 || i == i2) {
                return false;
            }
            return this.this$0.executeExtraSwipe(ExtraSwipes.key(i, i2, ExtraSwipes.direction(f2, f3)));
        }

        private boolean tryHoldCommand() {
            List<FingerTrace> list;
            int size;
            if (!this.commandTouch || this.swipeDetected || !GestureTiming.held(this.lastCommandDown, this.firstCommandUp, getContext()) || (size = (list = this.gestureFingers).size()) <= 0 || size > 3) {
                return false;
            }
            float f = getResources().getDisplayMetrics().density;
            int i = CAL_NONE;
            for (int i2 = CAL_NONE; i2 < size; i2 += CAL_STEP_123) {
                FingerTrace fingerTrace = list.get(i2);
                i = HoldCommands.includeDot(i, fingerTrace.startDot, fingerTrace.currentX - fingerTrace.startX, fingerTrace.currentY - fingerTrace.startY, f);
                if (i < 0) {
                    return false;
                }
            }
            return this.this$0.consumeHoldCommand(HoldCommands.key(i));
        }

        public boolean armDotLocator() {
            this.orderedDot = CAL_NONE;
            this.practiceActive = false;
            this.positionTestActive = false;
            boolean isEnabled = DotLocatorSettings.isEnabled(getContext());
            this.locatorLastDot = CAL_NONE;
            this.locatorPhase = isEnabled ? 1 : 0;
            return isEnabled;
        }

        void prepareGesturePractice() {
            this.locatorPhase = CAL_NONE;
            this.orderedDot = CAL_NONE;
        }

        public void startDotPractice() {
            this.practiceDots = CAL_NONE;
            this.practicePeak = CAL_NONE;
            this.practiceActive = true;
            this.this$0.announceDotLocator("Tập gõ. Đặt một hoặc nhiều ngón rồi nhấc để nghe các chấm đã nhận. Bấm Quay lại để thoát.");
        }

        public void startOrderedCalibration() {
            this.orderedLimit = EightDotMode.isEnabled(getContext()) ? 8 : 6;
            this.locatorPhase = CAL_NONE;
            this.orderedDown = false;
            this.orderedPointValid = false;
            this.orderedOnly = CAL_NONE;
            int i = this.orderedLimit + CAL_STEP_123;
            this.orderedX = new float[i];
            this.orderedY = new float[i];
            this.orderedDot = CAL_STEP_123;
            announceNextDot(CAL_STEP_123);
        }

        public void startPositionTest() {
            this.positionTestActive = true;
            this.locatorPhase = CAL_NONE;
            this.orderedDot = CAL_NONE;
            this.this$0.announceDotLocator("Thử vị trí các chấm. Chạm từng vị trí để nghe số chấm. Bấm Quay lại để thoát.");
        }

        public void startSingleDotAdjustment(int i) {
            Context context = getContext();
            boolean isEnabled = EightDotMode.isEnabled(context);
            int i2 = (isEnabled ? 1 : 0) + CAL_STEP_123 + (isEnabled ? 1 : 0) + 5;
            if (i >= 0 && i <= i2 && i != 0) {
                int i3 = i2 + CAL_STEP_123;
                float[] fArr = new float[i3];
                float[] fArr2 = new float[i3];
                if (SingleDotSettings.read(context, this, isEnabled, fArr, fArr2)) {
                    this.orderedLimit = i2;
                    this.orderedX = fArr;
                    this.orderedY = fArr2;
                    this.locatorPhase = CAL_NONE;
                    this.orderedDown = false;
                    this.orderedPointValid = false;
                    this.orderedOnly = i;
                    this.orderedDot = i;
                    announceNextDot(i);
                    return;
                }
            }
            this.this$0.announceDotLocator("Hãy hiệu chuẩn toàn bộ bố cục đang dùng trước.");
        }

        public BraillePhoneCanvasView(MainActivity mainActivity, Context context) {
            super(context);
            this.this$0 = mainActivity;
            this.calibrationStep = CAL_NONE;
            this.calHoldLocked = false;
            this.calCountErrorSpoken = false;
            this.activeFingers = new LinkedHashMap();
            this.gestureFingers = new ArrayList();
            this.maxPointersInChord = CAL_NONE;
            this.swipeDetected = false;
            this.dotCommittedDuringExplore = false;
            this.chordCommittedOnTouch = false;
            this.hoverCurrentDot = -1;
            this.borderPaint = new Paint(CAL_STEP_123);
            this.topHalfPaint = new Paint(CAL_STEP_123);
            this.bottomHalfPaint = new Paint(CAL_STEP_123);
            this.activeDotPaint = new Paint(CAL_STEP_123);
            this.titlePaint = new Paint(CAL_STEP_123);
            this.subPaint = new Paint(CAL_STEP_123);
            this.cellRect = new RectF();
            this.calibrationHoldRunnable = new Runnable() {


                @Override // java.lang.Runnable
                public void run() {
                    if (BraillePhoneCanvasView.this.calibrationStep == BraillePhoneCanvasView.CAL_NONE || BraillePhoneCanvasView.this.activeFingers.isEmpty() || BraillePhoneCanvasView.this.calHoldLocked) {
                        return;
                    }
                    BraillePhoneCanvasView.this.confirmCalibrationStepHold();
                }
            };
            this.exploreHoldRunnable = new Runnable() {


                @Override // java.lang.Runnable
                public void run() {
                    if (!BraillePhoneCanvasView.this.commandTouch && BraillePhoneCanvasView.this.calibrationStep == BraillePhoneCanvasView.CAL_NONE && !BraillePhoneCanvasView.this.swipeDetected && BraillePhoneCanvasView.this.hoverCurrentDot >= BraillePhoneCanvasView.CAL_STEP_123 && BraillePhoneCanvasView.this.hoverCurrentDot <= 6) {
                        BraillePhoneCanvasView.this.dotCommittedDuringExplore = true;
                        BraillePhoneCanvasView.this.this$0.addDotToPendingChord(BraillePhoneCanvasView.this.hoverCurrentDot, BraillePhoneCanvasView.this);
                    }
                }
            };
            this.chordTouchCommitRunnable = new Runnable() {


                @Override // java.lang.Runnable
                public void run() {
                    if (!BraillePhoneCanvasView.this.commandTouch && BraillePhoneCanvasView.this.calibrationStep == BraillePhoneCanvasView.CAL_NONE && !BraillePhoneCanvasView.this.swipeDetected && !BraillePhoneCanvasView.this.chordCommittedOnTouch && BraillePhoneCanvasView.this.activeFingers.size() >= BraillePhoneCanvasView.CAL_STEP_456 && !HoldSwipeSettings.isEnabled(BraillePhoneCanvasView.this.getContext())) {
                        for (FingerTrace fingerTrace : BraillePhoneCanvasView.this.activeFingers.values()) {
                            if (fingerTrace.startDot >= BraillePhoneCanvasView.CAL_STEP_123 && fingerTrace.startDot <= 6) {
                                BraillePhoneCanvasView.this.this$0.pendingChordDots[fingerTrace.startDot] = true;
                            }
                        }
                        BraillePhoneCanvasView.this.chordCommittedOnTouch = true;
                        BraillePhoneCanvasView.this.this$0.mainHandler.removeCallbacks(BraillePhoneCanvasView.this.exploreHoldRunnable);
                        BraillePhoneCanvasView.this.this$0.commitPendingDotsNow();
                    }
                }
            };
            setClickable(true);
            setFocusable(true);
            this.borderPaint.setStyle(Paint.Style.STROKE);
            this.borderPaint.setStrokeWidth(this.this$0.dp(3));
            this.borderPaint.setColor(Color.parseColor("#455A64"));
            this.topHalfPaint.setStyle(Paint.Style.FILL);
            this.topHalfPaint.setColor(Color.parseColor("#0D1B2A"));
            this.bottomHalfPaint.setStyle(Paint.Style.FILL);
            this.bottomHalfPaint.setColor(Color.parseColor("#1B263B"));
            this.activeDotPaint.setStyle(Paint.Style.FILL);
            this.activeDotPaint.setColor(Color.parseColor("#2E7D32"));
            this.titlePaint.setColor(-1);
            this.titlePaint.setTextSize(this.this$0.dp(25));
            this.titlePaint.setTextAlign(Paint.Align.CENTER);
            this.titlePaint.setFakeBoldText(true);
            this.subPaint.setColor(Color.parseColor("#90A4AE"));
            this.subPaint.setTextSize(this.this$0.dp(13));
            this.subPaint.setTextAlign(Paint.Align.CENTER);
        }

        public void startTwoTouchCalibration() {
            this.calibrationStep = CAL_STEP_123;
            this.calHoldLocked = false;
            this.activeFingers.clear();
            this.gestureFingers.clear();
            this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
            this.this$0.triggerFeedback(this, 60L, 28, 120);
            this.this$0.speak("Chế độ hiệu chuẩn 2 lần chạm. Bước 1: Hãy đặt 3 ngón tay chấm 1, 2, 3 lên màn hình và giữ nguyên 1 phẩy 5 giây rồi nhấc lên.", true);
            invalidate();
        }

        public void confirmCalibrationStepHold() {
            ArrayList arrayList = new ArrayList(this.activeFingers.values());
            if (!arrayList.isEmpty()) {
                if (arrayList.size() != 3) {
                    this.calCountErrorSpoken = true;
                    this.this$0.triggerFeedback(this, 200L, 26, 200);
                    this.this$0.speak(new StringBuffer().append(new StringBuffer().append("Đang có ").append(arrayList.size()).toString()).append(" ngón tay trên màn hình, cần đúng 3 ngón. Hãy nhấc tay lên rồi đặt lại đúng 3 ngón tay.").toString(), true);
                    return;
                }
                this.calHoldLocked = true;
                float f = Float.MAX_VALUE;
                float f2 = CAL_NONE;
                float f3 = Float.MAX_VALUE;
                float f4 = CAL_NONE;
                for (int i = CAL_NONE; i < arrayList.size(); i += CAL_STEP_123) {
                    FingerTrace fingerTrace = (FingerTrace) arrayList.get(i);
                    if (fingerTrace.currentX < f) {
                        f = fingerTrace.currentX;
                    }
                    if (fingerTrace.currentX > f2) {
                        f2 = fingerTrace.currentX;
                    }
                    if (fingerTrace.currentY < f3) {
                        f3 = fingerTrace.currentY;
                    }
                    if (fingerTrace.currentY > f4) {
                        f4 = fingerTrace.currentY;
                    }
                }
                if (f2 - f >= f4 - f3) {
                    Collections.sort(arrayList, new Comparator<FingerTrace>() {


                        @Override // java.util.Comparator
                        public /* bridge */ int compare(FingerTrace fingerTrace2, FingerTrace fingerTrace3) {
                            return compare2(fingerTrace2, fingerTrace3);
                        }

                        /* renamed from: compare, reason: avoid collision after fix types in other method */
                        public int compare2(FingerTrace fingerTrace2, FingerTrace fingerTrace3) {
                            return Float.compare(fingerTrace2.currentX, fingerTrace3.currentX);
                        }
                    });
                } else {
                    Collections.sort(arrayList, new Comparator<FingerTrace>() {


                        @Override // java.util.Comparator
                        public /* bridge */ int compare(FingerTrace fingerTrace2, FingerTrace fingerTrace3) {
                            return compare2(fingerTrace2, fingerTrace3);
                        }

                        /* renamed from: compare, reason: avoid collision after fix types in other method */
                        public int compare2(FingerTrace fingerTrace2, FingerTrace fingerTrace3) {
                            return Float.compare(fingerTrace2.currentY, fingerTrace3.currentY);
                        }
                    });
                }
                int i2 = this.calibrationStep == CAL_STEP_123 ? CAL_STEP_123 : 4;
                for (int i3 = CAL_NONE; i3 < 3; i3 += CAL_STEP_123) {
                    FingerTrace fingerTrace2 = (FingerTrace) arrayList.get(Math.min(i3, arrayList.size() - 1));
                    this.this$0.calDotX[i2 + i3] = fingerTrace2.currentX;
                    this.this$0.calDotY[i2 + i3] = fingerTrace2.currentY;
                }
                this.this$0.triggerFeedback(this, 140L, 41, 190);
                if (this.calibrationStep == CAL_STEP_123) {
                    this.this$0.speak("Đã ghi nhận vị trí chấm 1, 2, 3. Hãy nhấc tay lên.", true);
                } else {
                    this.this$0.speak("Đã ghi nhận vị trí chấm 4, 5, 6. Hãy nhấc tay lên để hoàn tất.", true);
                }
                invalidate();
            }
        }

        private int resolveDotAt(float f, float f2) {
            int i;
            if (EightDotMode.isEnabled(getContext())) {
                return EightDotMode.resolveCalibrated(this, f, f2);
            }
            int width = getWidth();
            int height = getHeight();
            if (width <= CAL_NONE || height <= CAL_NONE) {
                return CAL_STEP_123;
            }
            if (this.this$0.useCalibratedPoints) {
                int i2 = CAL_STEP_123;
                float f3 = Float.MAX_VALUE;
                for (int i3 = CAL_STEP_123; i3 <= 6; i3 += CAL_STEP_123) {
                    float f4 = f - this.this$0.calDotX[i3];
                    float f5 = f2 - this.this$0.calDotY[i3];
                    float f6 = (f4 * f4) + (f5 * f5);
                    if (f6 < f3) {
                        f3 = f6;
                        i2 = i3;
                    }
                }
                int limit = TouchRadiusSettings.limit(this, f3, i2);
                return limit == 0 ? limit : applyStyleMapping(limit);
            }
            boolean z = f2 < ((float) height) / 2.0f;
            if (f < width / 3.0f) {
                i = CAL_NONE;
            } else {
                i = f < (((float) width) * 2.0f) / 3.0f ? CAL_STEP_123 : CAL_STEP_456;
            }
            return applyStyleMapping(z ? CAL_STEP_123 + i : 4 + i);
        }

        private int applyStyleMapping(int i) {
            int i2 = i;
            if (this.this$0.invertKeyboard180) {
                i2 = 7 - i2;
            }
            if (this.this$0.slateAndStylusMode) {
                i2 = i2 <= 3 ? i2 + 3 : i2 - 3;
            }
            return i2;
        }

        @Override // android.view.View
        protected void onDraw(Canvas canvas) {
            Paint paint;
            Paint paint2;
            super.onDraw(canvas);
            if (this.this$0.privacyScreenActive) {
                canvas.drawColor(-16777216);
                return;
            }
            if (EightDotMode.isEnabled(getContext())) {
                EightDotMode.drawGrid(this, canvas);
                return;
            }
            int width = getWidth();
            int height = getHeight();
            if (width > CAL_NONE && height > CAL_NONE) {
                if (this.this$0.useCalibratedPoints) {
                    canvas.drawColor(Color.parseColor("#0D1B2A"));
                    for (int i = CAL_STEP_123; i <= 6; i += CAL_STEP_123) {
                        int applyStyleMapping = applyStyleMapping(i);
                        if (this.this$0.pendingChordDots[applyStyleMapping]) {
                            paint2 = this.activeDotPaint;
                        } else {
                            paint2 = this.bottomHalfPaint;
                        }
                        canvas.drawCircle(this.this$0.calDotX[i], this.this$0.calDotY[i], this.this$0.dp(36), paint2);
                        canvas.drawCircle(this.this$0.calDotX[i], this.this$0.calDotY[i], this.this$0.dp(36), this.borderPaint);
                        canvas.drawText(new StringBuffer().append("CHẤM ").append(applyStyleMapping).toString(), this.this$0.calDotX[i], this.this$0.calDotY[i] + this.this$0.dp(8), this.titlePaint);
                    }
                    return;
                }
                float f = height / 2.0f;
                float f2 = width / 3.0f;
                int i2 = CAL_NONE;
                while (i2 < CAL_STEP_456) {
                    boolean z = i2 == CAL_NONE;
                    for (int i3 = CAL_NONE; i3 < 3; i3 += CAL_STEP_123) {
                        int applyStyleMapping2 = applyStyleMapping(z ? CAL_STEP_123 + i3 : 4 + i3);
                        float dp = (i3 * f2) + this.this$0.dp(4);
                        float dp2 = (i2 * f) + this.this$0.dp(4);
                        float dp3 = ((i3 + CAL_STEP_123) * f2) - this.this$0.dp(4);
                        float dp4 = ((i2 + CAL_STEP_123) * f) - this.this$0.dp(4);
                        this.cellRect.set(dp, dp2, dp3, dp4);
                        if (this.this$0.pendingChordDots[applyStyleMapping2]) {
                            paint = this.activeDotPaint;
                        } else {
                            paint = z ? this.topHalfPaint : this.bottomHalfPaint;
                        }
                        canvas.drawRoundRect(this.cellRect, this.this$0.dp(14), this.this$0.dp(14), paint);
                        canvas.drawRoundRect(this.cellRect, this.this$0.dp(14), this.this$0.dp(14), this.borderPaint);
                        float f3 = (dp + dp3) / 2.0f;
                        float f4 = (dp2 + dp4) / 2.0f;
                        canvas.drawText(new StringBuffer().append("CHẤM ").append(applyStyleMapping2).toString(), f3, f4, this.titlePaint);
                        canvas.drawText(z ? "(Phía Đầu Loa)" : "(Phía Cổng Sạc)", f3, f4 + this.this$0.dp(24), this.subPaint);
                    }
                    i2 += CAL_STEP_123;
                }
            }
        }

        @Override // android.view.View
        public boolean onHoverEvent(MotionEvent motionEvent) {
            boolean handleOrderedTouch = handleOrderedTouch(motionEvent);
            if (handleOrderedTouch) {
                return handleOrderedTouch;
            }
            int actionMasked = motionEvent.getActionMasked();
            if (actionMasked == 9) {
                MotionEvent obtain = MotionEvent.obtain(motionEvent.getDownTime(), motionEvent.getEventTime(), CAL_NONE, motionEvent.getX(), motionEvent.getY(), motionEvent.getMetaState());
                onTouchEvent(obtain);
                obtain.recycle();
                return true;
            }
            if (actionMasked == 7) {
                MotionEvent obtain2 = MotionEvent.obtain(motionEvent.getDownTime(), motionEvent.getEventTime(), CAL_STEP_456, motionEvent.getX(), motionEvent.getY(), motionEvent.getMetaState());
                onTouchEvent(obtain2);
                obtain2.recycle();
                return true;
            }
            if (actionMasked == 10) {
                MotionEvent obtain3 = MotionEvent.obtain(motionEvent.getDownTime(), motionEvent.getEventTime(), CAL_STEP_123, motionEvent.getX(), motionEvent.getY(), motionEvent.getMetaState());
                onTouchEvent(obtain3);
                obtain3.recycle();
                return true;
            }
            return super.onHoverEvent(motionEvent);
        }

        @Override // android.view.View
        public boolean onTouchEvent(MotionEvent motionEvent) {
            int resolveDotAt;
            if (this.positionTestActive) {
                samplePosition(motionEvent);
                return true;
            }
            if (this.practiceActive) {
                recordPracticeTouch(motionEvent);
                return true;
            }
            if (handleLocatorTouch(motionEvent) || handleOrderedTouch(motionEvent)) {
                return true;
            }
            int actionMasked = motionEvent.getActionMasked();
            int actionIndex = motionEvent.getActionIndex();
            trackCommandTouch(motionEvent, actionMasked);
            trackSimultaneousSwipe(motionEvent, actionMasked);
            recordReleasePosition(motionEvent, actionMasked);
            switch (actionMasked) {
                case CAL_NONE /* 0 */:
                    this.activeFingers.clear();
                    this.gestureFingers.clear();
                    this.maxPointersInChord = CAL_STEP_123;
                    this.swipeDetected = false;
                    this.dotCommittedDuringExplore = false;
                    this.chordCommittedOnTouch = false;
                    this.this$0.mainHandler.removeCallbacks(this.chordTouchCommitRunnable);
                    FingerTrace createTrace = createTrace(motionEvent, CAL_NONE);
                    this.activeFingers.put(new Integer(createTrace.pointerId), createTrace);
                    this.gestureFingers.add(createTrace);
                    this.hoverCurrentDot = createTrace.startDot;
                    this.this$0.mainHandler.removeCallbacks(this.this$0.singleFingerCommitRunnable);
                    if (this.calibrationStep != CAL_NONE) {
                        this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                        this.this$0.mainHandler.postDelayed(this.calibrationHoldRunnable, MainActivity.CALIBRATION_HOLD_MS);
                    } else {
                        this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                        this.this$0.mainHandler.postDelayed(this.exploreHoldRunnable, MainActivity.EXPLORE_HOLD_DOT_MS);
                    }
                    break;
                case CAL_STEP_123 /* 1 */:
                case 3:
                    this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                    this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                    if (actionMasked == 3) {
                        this.this$0.cancelPendingDots();
                    } else if (this.calibrationStep == CAL_NONE) {
                        this.this$0.mainHandler.removeCallbacks(this.chordTouchCommitRunnable);
                        handleTypingFingerRelease();
                    } else {
                        handleCalibrationFingerRelease();
                    }
                    this.activeFingers.clear();
                    this.gestureFingers.clear();
                    break;
                case CAL_STEP_456 /* 2 */:
                    for (int i = CAL_NONE; i < motionEvent.getPointerCount(); i += CAL_STEP_123) {
                        FingerTrace fingerTrace = this.activeFingers.get(new Integer(motionEvent.getPointerId(i)));
                        if (fingerTrace != null) {
                            fingerTrace.currentX = motionEvent.getX(i);
                            fingerTrace.currentY = motionEvent.getY(i);
                            float f = fingerTrace.currentX - fingerTrace.startX;
                            float f2 = fingerTrace.currentY - fingerTrace.startY;
                            long currentTimeMillis = System.currentTimeMillis() - fingerTrace.downTime;
                            if (this.calibrationStep == CAL_NONE && !this.chordCommittedOnTouch && (Math.abs(f) > this.this$0.dp(24) || Math.abs(f2) > this.this$0.dp(24))) {
                                this.this$0.mainHandler.removeCallbacks(this.chordTouchCommitRunnable);
                            }
                            if (this.calibrationStep == CAL_NONE && !this.dotCommittedDuringExplore && currentTimeMillis < this.this$0.gestureDelayMs && (Math.abs(f) > this.this$0.dp(68) || Math.abs(f2) > this.this$0.dp(68))) {
                                this.swipeDetected = true;
                                this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                            }
                        }
                    }
                    if (this.calibrationStep == CAL_NONE && this.maxPointersInChord == CAL_STEP_123 && !this.swipeDetected && motionEvent.getPointerCount() > CAL_NONE && (resolveDotAt = resolveDotAt(motionEvent.getX(CAL_NONE), motionEvent.getY(CAL_NONE))) != this.hoverCurrentDot) {
                        this.hoverCurrentDot = resolveDotAt;
                        this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                        this.this$0.mainHandler.postDelayed(this.exploreHoldRunnable, MainActivity.EXPLORE_HOLD_DOT_MS);
                    }
                    break;
                case 5:
                    FingerTrace createTrace2 = createTrace(motionEvent, actionIndex);
                    this.activeFingers.put(new Integer(createTrace2.pointerId), createTrace2);
                    this.gestureFingers.add(createTrace2);
                    if (this.activeFingers.size() > this.maxPointersInChord) {
                        this.maxPointersInChord = this.activeFingers.size();
                    }
                    this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                    if (this.calibrationStep != CAL_NONE) {
                        this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                        this.this$0.mainHandler.postDelayed(this.calibrationHoldRunnable, MainActivity.CALIBRATION_HOLD_MS);
                    } else if (this.chordCommittedOnTouch) {
                        break;
                    } else {
                        Iterator<FingerTrace> it = this.activeFingers.values().iterator();
                        while (it.hasNext()) {
                            this.this$0.pendingChordDots[it.next().startDot] = true;
                        }
                        this.this$0.triggerFeedback(this, 20L, 24, 35);
                        invalidate();
                        this.this$0.mainHandler.removeCallbacks(this.chordTouchCommitRunnable);
                        Handler unused = this.this$0.mainHandler;
                    }
                    break;
                case 6:
                    FingerTrace remove = this.activeFingers.remove(new Integer(motionEvent.getPointerId(actionIndex)));
                    if (this.simultaneousSwipeKey == null) {
                        continueHeldSwipe(remove);
                    }
                    break;
            }
            return true;
        }

        private FingerTrace createTrace(MotionEvent motionEvent, int i) {
            FingerTrace fingerTrace = new FingerTrace();
            fingerTrace.pointerId = motionEvent.getPointerId(i);
            fingerTrace.startX = motionEvent.getX(i);
            fingerTrace.startY = motionEvent.getY(i);
            fingerTrace.currentX = fingerTrace.startX;
            fingerTrace.currentY = fingerTrace.startY;
            fingerTrace.downTime = System.currentTimeMillis();
            fingerTrace.startDot = resolveDotAt(fingerTrace.startX, fingerTrace.startY);
            return fingerTrace;
        }

        private void handleCalibrationFingerRelease() {
            if (!this.calHoldLocked) {
                if (!this.calCountErrorSpoken) {
                    this.this$0.speak("Chưa ghi nhận được. Hãy đặt đúng 3 ngón tay và giữ ít nhất 1 phẩy 5 giây rồi mới thả ra.", true);
                }
                this.calCountErrorSpoken = false;
                return;
            }
            this.calHoldLocked = false;
            if (this.calibrationStep == CAL_STEP_123) {
                this.calibrationStep = CAL_STEP_456;
                this.this$0.speak("Bước 2: Hãy đặt tiếp 3 ngón tay chấm 4, 5, 6 lên màn hình và giữ 1 phẩy 5 giây.", false);
            } else if (this.calibrationStep == CAL_STEP_456) {
                this.calibrationStep = CAL_NONE;
                this.this$0.useCalibratedPoints = true;
                this.this$0.calibrationDirty = true;
                this.this$0.savePhoneOptions();
                this.this$0.speak("Đã hoàn tất hiệu chuẩn 6 ngón tay. Bạn có thể bắt đầu gõ ngay.", false);
                invalidate();
            }
        }

        private void handleTypingFingerRelease() {
            String str;
            if (!this.gestureFingers.isEmpty()) {
                if (this.chordCommittedOnTouch) {
                    this.chordCommittedOnTouch = false;
                    return;
                }
                if (!tryExtraSwipe() && !tryHoldCommand()) {
                    FingerTrace fingerTrace = this.gestureFingers.get(CAL_NONE);
                    if (fingerTrace.startDot != 0) {
                        float f = fingerTrace.currentX - fingerTrace.startX;
                        float f2 = fingerTrace.currentY - fingerTrace.startY;
                        long currentTimeMillis = System.currentTimeMillis() - fingerTrace.downTime;
                        if (this.swipeDetected || (!this.dotCommittedDuringExplore && currentTimeMillis < this.this$0.gestureDelayMs && (Math.abs(f) > this.this$0.dp(68) || Math.abs(f2) > this.this$0.dp(68)))) {
                            if (Math.abs(f2) >= Math.abs(f)) {
                                str = f2 > ((float) CAL_NONE) ? "DOWN" : "UP";
                            } else {
                                str = f > ((float) CAL_NONE) ? "RIGHT" : "LEFT";
                            }
                            if (this.maxPointersInChord >= CAL_STEP_456) {
                                this.this$0.cancelPendingDots();
                                return;
                            } else {
                                this.this$0.dispatchSwipeGesture(fingerTrace.startDot, str, false);
                                return;
                            }
                        }
                        if (this.maxPointersInChord >= CAL_STEP_456) {
                            for (int i = CAL_NONE; i < this.gestureFingers.size(); i += CAL_STEP_123) {
                                this.this$0.pendingChordDots[this.gestureFingers.get(i).startDot] = true;
                            }
                            this.this$0.commitPendingDotsNow();
                            return;
                        }
                        int resolveDotAt = resolveDotAt(fingerTrace.currentX, fingerTrace.currentY);
                        if (this.dotCommittedDuringExplore || resolveDotAt != fingerTrace.startDot) {
                            this.this$0.mainHandler.removeCallbacks(this.this$0.singleFingerCommitRunnable);
                            this.this$0.mainHandler.postDelayed(this.this$0.singleFingerCommitRunnable, this.this$0.letterDelayMs);
                        } else {
                            this.this$0.addDotToPendingChord(fingerTrace.startDot, this);
                        }
                    }
                }
            }
        }
    }

    public int dp(int i) {
        return (int) TypedValue.applyDimension(1, i, getResources().getDisplayMetrics());
    }

    @Override // android.app.Activity
    protected void onDestroy() {
        cancelInsertionQueue();
        this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
        if (this.toneGenerator != null) {
            try {
                this.toneGenerator.release();
            } catch (Throwable th2) {
            }
        }
        releaseCustomSoundPlayer();
        releaseSlot(this.capitalSlot);
        releaseSlot(this.spaceSlot);
        super.onDestroy();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        AssistantTools.consume(this, intent);
    }

}
