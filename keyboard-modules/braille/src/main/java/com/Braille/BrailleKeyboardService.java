package com.Braille;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.inputmethodservice.InputMethodService;
import android.content.ComponentName;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.provider.Settings;
import com.google.android.accessibility.talkback.keyboardecho.BrailleKeyboardEchoSettings;
import com.google.android.accessibility.utils.input.TextEventFilter;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.Toast;
import com.Braille.MultiSwipe;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class BrailleKeyboardService extends InputMethodService {
    public static final String ACTION_KEYBOARD_STATE = "com.Braille.KEYBOARD_STATE";
    private static final long CALIBRATION_HOLD_MS = 1500;
    private static final long DEFAULT_GESTURE_DELAY_MS = 500;
    private static final long DEFAULT_LETTER_DELAY_MS = 500;
    private static final long DOUBLE_SPACE_THRESHOLD_MS = 600;
    private static final long DOUBLE_SWIPE_CONFIRM_MS = 2500;
    private static final int ECHO_CHAR_AND_WORD = 0;
    private static final int ECHO_CHAR_ONLY = 1;
    private static final int ECHO_NONE = 3;
    private static final int ECHO_WORD_ONLY = 2;
    private static final long EXPLORE_HOLD_DOT_MS = 230;
    private static final int FEEDBACK_BOTH = 0;
    private static final int FEEDBACK_NONE = 3;
    private static final int FEEDBACK_SOUND_ONLY = 2;
    private static final int FEEDBACK_VIBRATE_ONLY = 1;
    private static final String PREFS_NAME = "BraillePhoneBreakthroughV2Prefs";
    private static final int SOUND_SLOT_CAPITAL = 1;
    private static final int SOUND_SLOT_SPACE = 2;
    private static final int SOUND_SLOT_TYPING = 0;
    private static final String[][] VIET_VOWELS = {new String[]{"a", "á", "à", "ả", "ã", "ạ"}, new String[]{"ă", "ắ", "ằ", "ẳ", "ẵ", "ặ"}, new String[]{"â", "ấ", "ầ", "ẩ", "ẫ", "ậ"}, new String[]{"e", "é", "è", "ẻ", "ẽ", "ẹ"}, new String[]{"ê", "ế", "ề", "ể", "ễ", "ệ"}, new String[]{"i", "í", "ì", "ỉ", "ĩ", "ị"}, new String[]{"o", "ó", "ò", "ỏ", "õ", "ọ"}, new String[]{"ô", "ố", "ồ", "ổ", "ỗ", "ộ"}, new String[]{"ơ", "ớ", "ờ", "ở", "ỡ", "ợ"}, new String[]{"u", "ú", "ù", "ủ", "ũ", "ụ"}, new String[]{"ư", "ứ", "ừ", "ử", "ữ", "ự"}, new String[]{"y", "ý", "ỳ", "ỷ", "ỹ", "ỵ"}};
    private boolean capitalizeLine;
    private boolean capitalizeLinePending;
    private Grade2Buffer grade2Buffer;
    private BrailleImeCanvasView imeCanvasView;
    private ChordTimingQueue insertionQueue;
    private boolean keyboardCloseAnnounced;
    private boolean keyboardWindowWasShown;
    private String prefixRollbackAfter;
    private String prefixRollbackBefore;
    private String prefixRollbackCarriedToneName;
    private boolean prefixRollbackCarriedToneUsed;
    private InputConnection prefixRollbackConnection;
    private boolean prefixRollbackable;
    private SharedPreferences prefs;
    private static volatile BrailleKeyboardService activeService;
    private static volatile String lastUserShowOutcome = "no user show requested";
    private final BrailleImeInputPolicy imeInputPolicy = new BrailleImeInputPolicy();
    private final BrailleTextOperations.NavigationState navigationState = new BrailleTextOperations.NavigationState();
    private int swipeDistanceDp = BrailleSpeedSettings.DEFAULT_SWIPE_DISTANCE_DP;
    private int longSwipeDistanceDp = BrailleSpeedSettings.DEFAULT_LONG_SWIPE_DISTANCE_DP;
    private boolean distinguishSwipeLength = false;
    private boolean manualShowPending;
    private boolean replayingGrade2;
    private BrailleSequenceController sequenceController;
    private long tapCommandUntil;
    private ToneGenerator toneGenerator;
    private Vibrator vibrator;
    private final SoundSlot typingSlot = new SoundSlot();
    private final SoundSlot capitalSlot = new SoundSlot();
    private final SoundSlot spaceSlot = new SoundSlot();
    private final LinkedHashMap<String, String> charToDotsMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> dotsToCharMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> gestureActionMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> emojiToDotsMap = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> dotsToEmojiMap = new LinkedHashMap<>();
    private boolean emojiModeActive = false;
    private boolean usePerDotGestures = true;
    private boolean slateAndStylusMode = false;
    private boolean invertKeyboard180 = false;
    private boolean autoCapitalize = true;
    private boolean doubleSpacePeriod = true;
    private boolean privacyScreenActive = false;
    private int feedbackMode = 0;
    private int echoMode = 0;
    private long letterDelayMs = 500;
    private long gestureDelayMs = 500;
    private boolean useCalibratedPoints = false;
    private final float[] calDotX = new float[7];
    private final float[] calDotY = new float[7];
    private boolean nextCharCapital = false;
    private boolean capsLockWord = false;
    private boolean numberModeActive = false;
    private int capitalSignCount = 0;
    private boolean capsLockSticky = false;
    private boolean isPasswordInput = false;
    private boolean speakPasswordChars = false;
    private int vibrationLevel = 1;
    private String carriedToneName = (String) null;
    private boolean carriedToneUsed = false;
    private boolean cursorTargetingCurrentItem = false;
    private int markPos = -1;
    private final String[] selectionMenuOptions = {"Đọc vùng chọn", "Sao chép (Copy)", "Cắt (Cut)", "Dán (Paste)", "Xóa vùng chọn", "Chọn tất cả văn bản", "Đóng bàn phím"};
    private int currentSelectionMenuIndex = 0;
    private long lastSpaceTimeMs = 0;
    private long lastDeleteLineRequestMs = 0;
    private long lastClearAllRequestMs = 0;
    private final boolean[] pendingChordDots = new boolean[9];
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable singleFingerCommitRunnable = new Runnable() {


        @Override // java.lang.Runnable
        public void run() {
            BrailleKeyboardService brailleKeyboardService = BrailleKeyboardService.this;
            if (brailleKeyboardService.hasActiveTouchPointers()) {
                return;
            }
            brailleKeyboardService.commitPendingDotsNow();
        }
    };

    private static class DocumentSnapshot {
        int cursor;
        boolean supportsDirectSelection;
        String text;
    }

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
        MediaPlayer player;
        String uri = "";
    }

    private void announceKeyboardClosed() {
        if (this.keyboardCloseAnnounced) {
            return;
        }
        this.keyboardCloseAnnounced = true;
        speak("Đã đóng bàn phím", true);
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
        if (this.replayingGrade2 || !TableMode.contractions(this) || this.isPasswordInput || this.emojiModeActive) {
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

    private boolean deleteTextRange(
            InputConnection ic, DocumentSnapshot snap, BrailleTextOperations.Range range) {
        if (range.isEmpty()) {
            return false;
        }
        if (snap.supportsDirectSelection
                && ic.setSelection(range.start, range.end)) {
            return ic.commitText("", 1);
        }
        if (range.start <= snap.cursor && range.end >= snap.cursor) {
            return ic.deleteSurroundingText(snap.cursor - range.start, range.end - snap.cursor);
        }
        return false;
    }

    private boolean handleMeridianTextAction(InputConnection ic, String actionCode) {
        if (ic == null) {
            return false;
        }
        if (MainActivity.ACT_DELETE_CHAR_AT_CURSOR.equals(actionCode)) {
            DocumentSnapshot snap = readDocumentSnapshot(ic);
            BrailleTextOperations.Range range =
                    this.navigationState.focusedCharacter(snap.text, snap.cursor);
            if (range.isEmpty()) {
                speak("Không có ký tự để xóa", true);
            } else if (deleteTextRange(ic, snap, range)) {
                String deleted = snap.text.substring(range.start, range.end);
                triggerFeedback(this.imeCanvasView, 40L, 26, 60);
                speak("Đã xóa ký tự " + (hidePasswordInSpeech() ? "Mật khẩu" : deleted), true);
            } else {
                speak("Ô nhập liệu không hỗ trợ xóa ký tự tại con trỏ", true);
            }
            this.navigationState.reset();
            return true;
        }
        if (MainActivity.ACT_DELETE_WORD_AT_CURSOR.equals(actionCode)) {
            DocumentSnapshot snap = readDocumentSnapshot(ic);
            BrailleTextOperations.Range range = BrailleTextOperations.wordAt(snap.text, snap.cursor);
            if (range.isEmpty()) {
                speak("Không có từ để xóa", true);
            } else if (deleteTextRange(ic, snap, range)) {
                String deleted = snap.text.substring(range.start, range.end);
                triggerFeedback(this.imeCanvasView, 55L, 26, 85);
                speak("Đã xóa từ " + (hidePasswordInSpeech() ? "Mật khẩu" : deleted), true);
            } else {
                speak("Ô nhập liệu không hỗ trợ xóa từ tại con trỏ", true);
            }
            this.navigationState.reset();
            return true;
        }
        if (MainActivity.ACT_MOVE_LINE_START.equals(actionCode)) {
            DocumentSnapshot snap = readDocumentSnapshot(ic);
            int position = BrailleTextOperations.lineStart(snap.text, snap.cursor);
            this.navigationState.reset();
            moveCursorTo(ic, snap, position);
            speak("Đầu dòng", true);
            return true;
        }
        if (MainActivity.ACT_MOVE_LINE_END.equals(actionCode)) {
            DocumentSnapshot snap = readDocumentSnapshot(ic);
            int position = BrailleTextOperations.lineEnd(snap.text, snap.cursor);
            this.navigationState.reset();
            moveCursorTo(ic, snap, position);
            speak("Cuối dòng", true);
            return true;
        }
        if (MainActivity.ACT_CHECK_SPELLING_FULL.equals(actionCode)) {
            if (!BrailleMeridianBridge.checkSpellingFullField()) {
                speak("Không kiểm tra được chính tả tiếng Việt. Hãy kiểm tra cài đặt chính tả của Meridian.", true);
            }
            return true;
        }
        if (MainActivity.ACT_NEXT_SPELLING_ERROR.equals(actionCode)) {
            if (!BrailleMeridianBridge.navigateToSpellingError(true)) {
                speak("Không tìm thấy lỗi chính tả tiếp theo.", true);
            }
            return true;
        }
                if (MainActivity.ACT_MOVE_LINE_BOUNDARY_NEXT.equals(actionCode)) {
            DocumentSnapshot snap = readDocumentSnapshot(ic);
            int position = this.navigationState.nextLineBoundary(snap.text, snap.cursor);
            moveCursorTo(ic, snap, position);
            int start = BrailleTextOperations.lineStart(snap.text, position);
            int end = BrailleTextOperations.lineEnd(snap.text, position);
            String line = snap.text.substring(start, end);
            speak(line.isEmpty() ? "Dòng trống" : (hidePasswordInSpeech() ? "Mật khẩu" : line), true);
            return true;
        }
        return false;
    }

    private void clearSelectionForWriting() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) {
            announceDotLocator("Không bỏ chọn được trong ô này.");
            return;
        }
        CharSequence selected = ic.getSelectedText(0);
        if (selected != null && selected.length() != 0) {
            DocumentSnapshot snap = readDocumentSnapshot(ic);
            if (snap == null || !snap.supportsDirectSelection || !ic.setSelection(snap.cursor, snap.cursor)) {
                announceDotLocator("Không bỏ chọn được trong ô này.");
                return;
            }
        }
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
        String str = "Ô này không hỗ trợ xóa sau con trỏ.";
        InputConnection currentInputConnection = getCurrentInputConnection();
        if (currentInputConnection != null) {
            CharSequence selectedText = currentInputConnection.getSelectedText(0);
            if (selectedText == null || selectedText.length() == 0) {
                CharSequence textAfterCursor = currentInputConnection.getTextAfterCursor(2, 0);
                if (textAfterCursor != null) {
                    if (textAfterCursor.length() == 0) {
                        str = "Không có ký tự sau con trỏ.";
                    } else if (currentInputConnection.deleteSurroundingText(0, Character.charCount(Character.codePointAt(textAfterCursor, 0)))) {
                        str = "Đã xóa sau con trỏ.";
                    }
                }
            } else {
                str = "Hãy bỏ vùng chọn trước khi xóa sau con trỏ.";
            }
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
        BrailleImeCanvasView brailleImeCanvasView = this.imeCanvasView;
        return (brailleImeCanvasView == null || !brailleImeCanvasView.armDotLocator()) ? "Bàn phím chữ nổi sẵn sàng." : "Dò chấm 1 và 4. Rê một ngón, rồi nhấc để gõ.";
    }

    private boolean executeWritingAction(String str) {
        String apply;
        int command = TextGestureEdits.command(str);
        if (command >= 0) {
            if (this.isPasswordInput) {
                apply = "Lệnh chỉnh sửa văn bản không áp dụng trong ô mật khẩu.";
            } else {
                apply = TextGestureEdits.apply(getCurrentInputConnection(), command);
                this.markPos = -1;
            }
            announceDotLocator(apply);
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

    private boolean handleEditorReadOrEdge(String str) {
        String word;
        boolean equals = MainActivity.ACT_READ_WORD.equals(str);
        if (!equals && !MainActivity.ACT_READ_LINE.equals(str)) {
            boolean equals2 = MainActivity.ACT_MOVE_END.equals(str);
            if (!equals2 && !MainActivity.ACT_MOVE_START.equals(str)) {
                return false;
            }
            InputConnection currentInputConnection = getCurrentInputConnection();
            if (currentInputConnection != null) {
                word = EditorReading.moveDocument(currentInputConnection, equals2);
            }
            word = "Không truy cập được ô nhập hiện tại.";
        } else if (!this.isPasswordInput || this.speakPasswordChars) {
            InputConnection currentInputConnection2 = getCurrentInputConnection();
            if (currentInputConnection2 != null) {
                try {
                    DocumentSnapshot readDocumentSnapshot = readDocumentSnapshot(currentInputConnection2);
                    String str2 = readDocumentSnapshot.text;
                    int i = readDocumentSnapshot.cursor;
                    word = equals ? EditorReading.word(str2, i) : EditorReading.line(str2, i);
                    if (word.isEmpty()) {
                        word = "Không có nội dung để đọc ở con trỏ.";
                    }
                } catch (RuntimeException e) {
                }
            }
            word = "Không truy cập được ô nhập hiện tại.";
        } else {
            word = "Đọc mật khẩu đang tắt.";
        }
        announceDotLocator(word);
        return true;
    }

                        private boolean handleGrade2Action(String action) {
        if (this.isPasswordInput) {
            this.grade2Buffer = null;
            return false;
        }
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
                    commitCustomSequenceForSequence(chosen);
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
        String str;
        DocumentSnapshot readDocumentSnapshot;
        InputConnection currentInputConnection = getCurrentInputConnection();
        if (currentInputConnection != null && (readDocumentSnapshot = readDocumentSnapshot(currentInputConnection)) != null && readDocumentSnapshot.supportsDirectSelection) {
            int position = LineEdge.position(readDocumentSnapshot.text, readDocumentSnapshot.cursor, z);
            if (currentInputConnection.setSelection(position, position)) {
                str = z ? "Cuối dòng hiện tại." : "Đầu dòng hiện tại.";
                announceDotLocator(str);
            }
        }
        str = "Ô này chưa hỗ trợ về đầu hoặc cuối dòng.";
        announceDotLocator(str);
    }

    private String normalizeDotsString(String str) {
        return BrailleSequenceController.normalizeMapping(str);
    }

    private void processBrailleChordOnInputConnection(String str) {
        BrailleSequenceController brailleSequenceController;
        String extendedCell;
        if (consumeTapCommand(str) || tryScienceSymbol(str) || tryMusicSymbol(str) || captureGrade2(str)) {
            return;
        }
        if (!this.emojiModeActive && (extendedCell = EightDotMode.extendedCell(str)) != null) {
            BrailleSequenceController brailleSequenceController2 = this.sequenceController;
            if (brailleSequenceController2 != null) {
                brailleSequenceController2.cancel();
            }
            commitCustomSequenceForSequence(extendedCell);
            return;
        }
        if (this.emojiModeActive || getCurrentInputConnection() == null || (brailleSequenceController = this.sequenceController) == null || !brailleSequenceController.accept(str, this.charToDotsMap)) {
            BrailleSequenceController brailleSequenceController3 = this.sequenceController;
            if (brailleSequenceController3 != null) {
                brailleSequenceController3.cancel();
            }
            processSingleChordForSequence(str);
        }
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
        String str;
        DocumentSnapshot readDocumentSnapshot;
        if (this.isPasswordInput) {
            str = "Ô nhập bảo mật.";
        } else {
            InputConnection currentInputConnection = getCurrentInputConnection();
            str = (currentInputConnection == null || (readDocumentSnapshot = readDocumentSnapshot(currentInputConnection)) == null) ? "Không đọc được trong ô này." : CursorSpeech.describe(readDocumentSnapshot.text, readDocumentSnapshot.cursor);
        }
        announceDotLocator(str);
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
        String concat;
        if (this.isPasswordInput) {
            concat = "Ô nhập bảo mật.";
        } else {
            Grade2Buffer grade2Buffer = this.grade2Buffer;
            concat = (grade2Buffer == null || grade2Buffer.size() == 0) ? "Chưa có ô gõ tắt." : "Ô ".concat(TextUtils.join(", ô ", grade2Buffer.cells()));
        }
        announceDotLocator(concat);
    }

    private void readPreviousTypedWord() {
        String str;
        if (this.isPasswordInput) {
            str = "Ô nhập bảo mật.";
        } else {
            InputConnection currentInputConnection = getCurrentInputConnection();
            if (currentInputConnection != null) {
                str = getWordBeforeCursor(currentInputConnection);
                if (str.length() == 0) {
                    str = "Không có từ trước con trỏ.";
                }
            } else {
                str = "Không đọc được trong ô này.";
            }
        }
        announceDotLocator(str);
    }

    private void readSelectionForWriting() {
        String str;
        int length;
        if (this.isPasswordInput) {
            str = "Ô nhập bảo mật.";
        } else {
            InputConnection currentInputConnection = getCurrentInputConnection();
            if (currentInputConnection != null) {
                CharSequence selectedText = currentInputConnection.getSelectedText(0);
                if (selectedText == null || selectedText.length() == 0) {
                    DocumentSnapshot readDocumentSnapshot = readDocumentSnapshot(currentInputConnection);
                    if (readDocumentSnapshot != null) {
                        int i = readDocumentSnapshot.cursor;
                        if (readDocumentSnapshot.supportsDirectSelection) {
                            String str2 = readDocumentSnapshot.text;
                            int i2 = this.markPos;
                            if (i2 >= 0 && i2 <= (length = str2.length()) && i >= 0 && i <= length && i != i2) {
                                str = str2.substring(Math.min(i, i2), Math.max(i, i2));
                            }
                        }
                        str = "Chưa có vùng chọn.";
                    }
                } else {
                    str = selectedText.toString();
                }
            }
            str = "Không đọc được vùng chọn trong ô này.";
        }
        announceDotLocator(str);
    }

    private void replayGrade2() {
        Grade2Buffer grade2Buffer = this.grade2Buffer;
        if (grade2Buffer != null) {
            this.grade2Buffer = null;
            String[] cells = grade2Buffer.cells();
            this.replayingGrade2 = true;
            for (String str : cells) {
                processBrailleChordOnInputConnection(str);
            }
            this.replayingGrade2 = false;
        }
    }

    private void seedDefaultSymbolsForKeyboard() {
        BrailleSequenceController.removeDefaultSymbols(this.charToDotsMap);
        if (!SettingRead.getBoolean(this.prefs, "sequence_defaults_v1", false)) {
            BrailleSequenceController.seedDefaultSymbols(this.charToDotsMap);
        }
        if (SettingRead.getBoolean(this.prefs, "sequence_defaults_v2", false)) {
            return;
        }
        BrailleSequenceController.seedAdditionalSymbolsV2(this.charToDotsMap);
    }

    private void toggleCapsLock() {
        boolean z = !this.capsLockSticky;
        this.capsLockSticky = z;
        this.capsLockWord = false;
        this.nextCharCapital = false;
        announceDotLocator(z ? "Đã bật Caps Lock." : "Đã tắt Caps Lock.");
    }

    private void toggleGrade2Input() {
        announceDotLocator(this.isPasswordInput ? "Gõ tắt tạm dừng trong ô mật khẩu." : Grade2Settings.toggle(this) ? "Đã bật gõ tắt cấp 2." : "Đã tắt gõ tắt cấp 2.");
    }

    private void toggleMusicSymbols() {
        announceDotLocator(MusicModeSettings.toggle(this) ? "Đã bật bảng ký hiệu thanh nhạc." : "Đã tắt bảng ký hiệu thanh nhạc.");
    }

    private boolean tryMusicSymbol(String str) {
        if (this.isPasswordInput || this.emojiModeActive || this.replayingGrade2) {
            return false;
        }
        if (TableMode.music(this)) {
            String output = MusicBraille.output(this, str);
            InputConnection currentInputConnection = getCurrentInputConnection();
            if (currentInputConnection == null) {
                return false;
            }
            commitTextSafely(currentInputConnection, output);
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
        InputConnection currentInputConnection2 = getCurrentInputConnection();
        if (currentInputConnection2 == null) {
            return false;
        }
        commitTextSafely(currentInputConnection2, lookup);
        announceDotLocator(lookup);
        return true;
    }

    private boolean tryScienceSymbol(String str) {
        String str2;
        if (this.isPasswordInput || this.emojiModeActive || this.replayingGrade2 || ScienceMenu.mode(this) == 0) {
            return false;
        }
        String[] cell = ScienceReference.cell(str);
        if (cell != null) {
            String str3 = cell[0];
            InputConnection currentInputConnection = getCurrentInputConnection();
            if (currentInputConnection == null) {
                return false;
            }
            commitTextSafely(currentInputConnection, str3);
            str2 = cell[1];
        } else {
            str2 = "Chế độ chữ nổi khoa học sử dụng chấm 1 đến 6.";
        }
        announceDotLocator(str2);
        return true;
    }

    private void undoLastEdit() {
        String str;
        int identifier;
        InputConnection currentInputConnection = getCurrentInputConnection();
        if (currentInputConnection == null || (identifier = getResources().getIdentifier("undo", "id", "android")) == 0 || !currentInputConnection.performContextMenuAction(identifier)) {
            str = "Không gửi được lệnh hoàn tác trong ô này.";
        } else {
            this.markPos = -1;
            str = "Đã gửi lệnh hoàn tác.";
        }
        announceDotLocator(str);
    }

    public void announceDotLocator(String str) {
        speak(str, true);
    }

    public void cancelPendingDots() {
        clearPendingDots();
    }

    public void commitCustomSequenceForSequence(String str) {
        String str2 = str;
        InputConnection currentInputConnection = getCurrentInputConnection();
        if (currentInputConnection != null) {
            if (this.capsLockSticky) {
                str2 = str2.toUpperCase(Locale.ROOT);
            }
            commitTextSafely(currentInputConnection, str2);
            int i = this.echoMode;
            if ((i == 0 || i == 1) && !screenReaderEchoesTypedText()) {
                if (hidePasswordInSpeech()) {
                    str2 = "Sao";
                }
                speakTyping(describeTextForSpeech(str2), true);
            }
        }
    }

    public void commitTimedChord(String str) {
        processBrailleChordOnInputConnection(str);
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

    public boolean executeExtraSwipe(String str) {
        SharedPreferences sharedPreferences;
        if (!GestureOptions.visible(this, str) || (sharedPreferences = this.prefs) == null) {
            return false;
        }
        String action = MultiSwipe.action(sharedPreferences, str);
        if (MainActivity.ACT_NONE.equals(action)) {
            return false;
        }
        clearPendingDots();
        executeImeAction(action);
        return true;
    }

    public long getBranchPrefixWindowMs() {
        SharedPreferences sharedPreferences = this.prefs;
        if (sharedPreferences == null) {
            return 1000L;
        }
        int i = SettingRead.getInt(sharedPreferences, "branch_prefix_window_ms", 1000);
        if (i == 500) {
            return 500L;
        }
        if (i == 1500) {
            return CALIBRATION_HOLD_MS;
        }
        return 1000L;
    }

    public boolean hasActiveTouchPointers() {
        BrailleImeCanvasView brailleImeCanvasView = this.imeCanvasView;
        return (brailleImeCanvasView == null || brailleImeCanvasView.activeFingers.isEmpty()) ? false : true;
    }

    boolean isTapCommandArmed() {
        return GestureOptions.commands(this) && this.tapCommandUntil > SystemClock.uptimeMillis();
    }

    public void processSinglePrefixChordForSequence(String str) {
        CharSequence textBeforeCursor;
        CharSequence selectedText;
        InputConnection currentInputConnection = getCurrentInputConnection();
        this.prefixRollbackConnection = currentInputConnection;
        this.prefixRollbackable = false;
        if (currentInputConnection != null && (textBeforeCursor = currentInputConnection.getTextBeforeCursor(2048, 0)) != null && ((selectedText = currentInputConnection.getSelectedText(0)) == null || selectedText.length() <= 0)) {
            this.prefixRollbackBefore = textBeforeCursor.toString();
            this.prefixRollbackCarriedToneName = this.carriedToneName;
            this.prefixRollbackCarriedToneUsed = this.carriedToneUsed;
            this.prefixRollbackable = true;
        }
        processSingleChordForSequence(str);
        if (this.prefixRollbackable) {
            InputConnection currentInputConnection2 = getCurrentInputConnection();
            if (currentInputConnection2 != this.prefixRollbackConnection) {
                this.prefixRollbackable = false;
                return;
            }
            CharSequence textBeforeCursor2 = currentInputConnection2.getTextBeforeCursor(2048, 0);
            if (textBeforeCursor2 != null) {
                this.prefixRollbackAfter = textBeforeCursor2.toString();
            } else {
                this.prefixRollbackable = false;
            }
        }
    }

    public boolean rollbackLastPrefixChordForSequence() {
        InputConnection currentInputConnection;
        CharSequence textBeforeCursor;
        String str;
        if (!this.prefixRollbackable || (currentInputConnection = getCurrentInputConnection()) != this.prefixRollbackConnection || (textBeforeCursor = currentInputConnection.getTextBeforeCursor(2048, 0)) == null) {
            return false;
        }
        String charSequence = textBeforeCursor.toString();
        String str2 = this.prefixRollbackAfter;
        if (str2 == null || !str2.equals(charSequence) || (str = this.prefixRollbackBefore) == null) {
            return false;
        }
        int i = 0;
        int length = charSequence.length();
        int length2 = str.length();
        while (i < length && i < length2 && charSequence.charAt(i) == str.charAt(i)) {
            i++;
        }
        int i2 = length - i;
        int i3 = length2 - i;
        currentInputConnection.beginBatchEdit();
        if (i2 > 0) {
            currentInputConnection.deleteSurroundingText(i2, 0);
        }
        if (i3 > 0) {
            currentInputConnection.commitText(str.substring(i, length2), 1);
        }
        currentInputConnection.endBatchEdit();
        this.carriedToneName = this.prefixRollbackCarriedToneName;
        this.carriedToneUsed = this.prefixRollbackCarriedToneUsed;
        this.prefixRollbackable = false;
        this.prefixRollbackBefore = null;
        this.prefixRollbackAfter = null;
        this.prefixRollbackConnection = null;
        return true;
    }

    public void saveOrderedCalibration(float[] fArr, float[] fArr2) {
        System.arraycopy(fArr, 0, this.calDotX, 0, 7);
        System.arraycopy(fArr2, 0, this.calDotY, 0, 7);
        this.useCalibratedPoints = true;
        savePhoneOptionsFromIme();
    }

    public static void openEnableKeyboardSettings(Context context) {
        try {
            Intent intent = new Intent("android.settings.INPUT_METHOD_SETTINGS");
            intent.addFlags(268435456);
            context.startActivity(intent);
        } catch (Throwable th) {
            Toast.makeText(context, "Không thể mở cài đặt bàn phím", 0).show();
        }
    }

    public static void showKeyboardPicker(Context context) {
        try {
            InputMethodManager inputMethodManager = (InputMethodManager) context.getSystemService("input_method");
            if (inputMethodManager != null) {
                inputMethodManager.showInputMethodPicker();
            }
        } catch (Throwable th) {
            Toast.makeText(context, "Không thể mở hộp thoại chọn bàn phím", 0).show();
        }
    }

    public static boolean isBrailleKeyboardEnabled(Context context) {
        boolean z;
        try {
            String string = Settings.Secure.getString(context.getContentResolver(), "enabled_input_methods");
            if (string != null) {
                if (string.contains(context.getPackageName())) {
                    z = true;
                    return z;
                }
            }
            z = false;
            return z;
        } catch (Throwable th) {
            return false;
        }
    }

    public static boolean isBrailleKeyboardSelected(Context context) {
        boolean z;
        try {
            String string = Settings.Secure.getString(context.getContentResolver(), "default_input_method");
            if (string != null) {
                if (string.contains(context.getPackageName())) {
                    z = true;
                    return z;
                }
            }
            z = false;
            return z;
        } catch (Throwable th) {
            return false;
        }
    }

    @Override // android.inputmethodservice.InputMethodService, android.app.Service
    public void onCreate() {
        super.onCreate();
        this.prefs = getSharedPreferences(PREFS_NAME, 0);
        this.sequenceController = new BrailleSequenceController(this);
        initFeedbackEngines();
        reloadAllSettings();
        seedDefaultSymbolsForKeyboard();
    }

    @Override // android.inputmethodservice.InputMethodService
    public View onCreateInputView() {
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.setBackgroundColor(-16777216);
        int i = getResources().getDisplayMetrics().heightPixels;
        this.imeCanvasView = new BrailleImeCanvasView(this, this);
        frameLayout.addView(this.imeCanvasView, new FrameLayout.LayoutParams(-1, i));
        return frameLayout;
    }

    @Override // android.inputmethodservice.InputMethodService
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    public static void showFromUserActivation(Context context) {
        if (!isBrailleKeyboardSelected(context)) {
            lastUserShowOutcome = "user activation ignored: another keyboard is selected";
            return;
        }
        BrailleImeInputPolicy.allowUserReopen(
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
        BrailleKeyboardService service = activeService;
        if (service != null && BrailleMeridianBridge.isAvailable()) {
            service.manualShowPending = true;
            service.requestShowSelf(0);
            lastUserShowOutcome = "requested show from user activation";
        } else {
            lastUserShowOutcome = "service or screen reader unavailable";
        }
    }

    public static String diagnosticStatus(Context context) {
        String selectedIme =
                Settings.Secure.getString(
                        context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = isBrailleKeyboardSelected(context);
        boolean dismissed =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(BrailleImeInputPolicy.PREF_USER_DISMISSED, false);
        BrailleKeyboardService service = activeService;
        return "Selected as Android keyboard: " + selected + " (" + selectedIme + ")\n"
                + "Keyboard service running: " + (service != null) + "\n"
                + "Manually dismissed: " + dismissed + "\n"
                + "Keyboard view visible: " + (service != null && service.keyboardWindowWasShown) + "\n"
                + "Input connection available: " + (service != null && service.getCurrentInputConnection() != null) + "\n"
                + "Manual show pending: " + (service != null && service.manualShowPending) + "\n"
                + "Last user show: " + lastUserShowOutcome + "\n";
    }

    public static void refreshFromAssistant() {
        BrailleKeyboardService service = activeService;
        if (service != null) {
            service.grade2Buffer = null;
            service.reloadAllSettings();
            if (service.imeCanvasView != null) service.imeCanvasView.invalidate();
        }
    }

    public static boolean cycleTableFromMeridian(Context context) {
        if (context == null) return false;
        TableMode.cycle(context);
        BrailleKeyboardService service = activeService;
        if (service != null) {
            service.reloadAllSettings();
            if (service.imeCanvasView != null) {
                service.imeCanvasView.invalidate();
            }
        }
        BrailleMeridianBridge.speak(TableMode.describe(context), true);
        return true;
    }

    public static boolean toggleEightDotFromMeridian(Context context) {
        if (context == null) return false;
        boolean next = !EightDotMode.isEnabled(context);
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("eight_dot_fixed_layout", next)
                .apply();
        BrailleKeyboardService service = activeService;
        if (service != null) {
            service.reloadAllSettings();
            if (service.imeCanvasView != null) {
                service.imeCanvasView.invalidate();
            }
        }
        BrailleMeridianBridge.speak(next ? "Đã bật bố cục 8 chấm" : "Đã chuyển về bố cục 6 chấm", true);
        return true;
    }

    public static boolean toggleContractionsFromMeridian(Context context) {
        if (context == null) return false;
        boolean next = !TableMode.contractions(context);
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("grade2_vietnamese_enabled", next)
                .putBoolean("grade3_vietnamese_enabled", next)
                .apply();
        if (next) {
            Grade2Buffer.preloadAsync(context);
        }
        BrailleKeyboardService service = activeService;
        if (service != null) {
            service.grade2Buffer = null;
            service.reloadAllSettings();
        }
        BrailleMeridianBridge.speak(next ? "Đã bật gõ tắt tiếng Việt cấp 2 và cấp 3" : "Đã tắt gõ tắt tiếng Việt", true);
        return true;
    }

    public static boolean startOrderedCalibrationFromMeridian(Context context) {
        BrailleKeyboardService service = activeService;
        if (service == null || service.imeCanvasView == null || !service.keyboardWindowWasShown) {
            BrailleMeridianBridge.speak("Hãy mở bàn phím chữ nổi trước khi bắt đầu hiệu chuẩn từng chấm.", true);
            return false;
        }
        service.mainHandler.post(() -> {
            if (service.imeCanvasView != null) {
                service.imeCanvasView.startOrderedCalibration();
            }
        });
        return true;
    }

        public static void showFromPickerActivation(Context context) {
        BrailleImeInputPolicy.allowUserReopen(
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
        BrailleKeyboardService service = activeService;
        if (service != null && BrailleMeridianBridge.isAvailable()) {
            service.manualShowPending = true;
            service.requestShowSelf(0);
            lastUserShowOutcome = "requested show from keyboard picker";
        } else {
            lastUserShowOutcome = "picker activation recorded; service pending";
        }
    }

    @Override
    public boolean onShowInputRequested(int flags, boolean configChange) {
        if (!BrailleMeridianBridge.isAvailable()) {
            return false;
        }
        if (this.prefs != null) {
            this.imeInputPolicy.reloadFromPreferences(this.prefs);
        }
        boolean explicit = BrailleImeInputPolicy.isExplicitShow(flags) || this.manualShowPending;
        boolean allowed = this.imeInputPolicy.shouldShow(getCurrentInputEditorInfo(), flags);
        if (!explicit && !allowed) {
            return false;
        }
        this.manualShowPending = false;
        return super.onShowInputRequested(flags, configChange);
    }

    @Override // android.inputmethodservice.InputMethodService
    public boolean onEvaluateInputViewShown() {
        super.onEvaluateInputViewShown();
        return true;
    }

    @Override // android.inputmethodservice.InputMethodService
    public void onComputeInsets(InputMethodService.Insets insets) {
        super.onComputeInsets(insets);
        int i = 0;
        if (this.imeCanvasView != null) {
            i = this.imeCanvasView.getHeight();
        }
        if (i <= 0) {
            i = getResources().getDisplayMetrics().heightPixels;
        }
        insets.contentTopInsets = i;
        insets.visibleTopInsets = i;
        insets.touchableInsets = 0;
    }

    @Override // android.inputmethodservice.InputMethodService
    public void onStartInput(EditorInfo editorInfo, boolean z) {
        BrailleSequenceController brailleSequenceController = this.sequenceController;
        if (brailleSequenceController != null) {
            brailleSequenceController.cancel();
        }
        cancelInsertionQueue();
        this.grade2Buffer = null;
        super.onStartInput(editorInfo, z);
        reloadAllSettings();
        seedDefaultSymbolsForKeyboard();
        this.capitalizeLinePending = false;
        this.isPasswordInput = isEditorPassword(editorInfo);
        if (z) {
            return;
        }
        this.numberModeActive = false;
        this.capsLockWord = false;
        this.carriedToneName = (String) null;
        this.carriedToneUsed = false;
        this.cursorTargetingCurrentItem = false;
        this.markPos = -1;
        this.capitalSignCount = 0;
        this.capsLockSticky = false;
        if (editorInfo != null) {
            int i = editorInfo.inputType & 15;
            if (i == 2 || i == 3) {
                this.numberModeActive = true;
            }
        }
    }

    @Override // android.inputmethodservice.InputMethodService
    public void onStartInputView(EditorInfo editorInfo, boolean z) {
        InputConnection currentInputConnection;
        this.grade2Buffer = null;
        super.onStartInputView(editorInfo, z);
        if (!BrailleMeridianBridge.isAvailable()) {
            requestHideSelf(0);
            return;
        }
        reloadAllSettings();
        if (TableMode.contractions(this)) {
            Grade2Buffer.preloadAsync(this);
        }
        seedDefaultSymbolsForKeyboard();
        this.isPasswordInput = isEditorPassword(editorInfo);
        if (!z) {
            clearPendingDots();
            this.emojiModeActive = false;
            this.cursorTargetingCurrentItem = false;
            if (this.isPasswordInput) {
                this.nextCharCapital = false;
            } else if (this.autoCapitalize && (currentInputConnection = getCurrentInputConnection()) != null) {
                try {
                    CharSequence textBeforeCursor = currentInputConnection.getTextBeforeCursor(2, 0);
                    if (textBeforeCursor == null || textBeforeCursor.length() == 0) {
                        this.nextCharCapital = true;
                    }
                } catch (Throwable th) {
                }
            }
            if (this.imeCanvasView != null) {
                this.imeCanvasView.invalidate();
            }
            triggerFeedback(this.imeCanvasView, 45L, 25, 90);
            speak(dotLocatorOpeningMessage(), true);
            return;
        }
        if (this.imeCanvasView != null) {
            this.imeCanvasView.invalidate();
        }
    }

    @Override // android.inputmethodservice.InputMethodService
    public void onFinishInputView(boolean z) {
        cancelInsertionQueue();
        this.grade2Buffer = null;
        BrailleImeCanvasView brailleImeCanvasView = this.imeCanvasView;
        if (brailleImeCanvasView != null) {
            brailleImeCanvasView.cancelCalibration();
        }
        this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
        commitPendingDotsNow();
        super.onFinishInputView(z);
    }

    private void notifyKeyboardState(boolean z) {
        try {
            Intent intent = new Intent(ACTION_KEYBOARD_STATE);
            intent.putExtra("visible", z);
            sendBroadcast(intent);
        } catch (Throwable th) {
        }
    }

    @Override // android.inputmethodservice.InputMethodService
    public void onWindowShown() {
        this.keyboardWindowWasShown = true;
        this.keyboardCloseAnnounced = false;
        super.onWindowShown();
        notifyKeyboardState(true);
    }

    @Override // android.inputmethodservice.InputMethodService
    public void onWindowHidden() {
        BrailleImeCanvasView brailleImeCanvasView = this.imeCanvasView;
        if (brailleImeCanvasView != null) {
            brailleImeCanvasView.cancelCalibration();
        }
        super.onWindowHidden();
        if (this.keyboardWindowWasShown) {
            this.keyboardWindowWasShown = false;
            announceKeyboardClosed();
        }
        notifyKeyboardState(false);
    }

    private boolean hidePasswordInSpeech() {
        return this.isPasswordInput && !this.speakPasswordChars;
    }

    private boolean isEditorPassword(EditorInfo editorInfo) {
        if (editorInfo == null) {
            return false;
        }
        int i = editorInfo.inputType;
        int i2 = i & 15;
        int i3 = i & 4080;
        if (i2 == 1) {
            return i3 == 128 || i3 == 144 || i3 == 224;
        }
        if (i2 == 2) {
            return i3 == 16;
        }
        return false;
    }

    private void commitTextSafely(InputConnection inputConnection, String str) {
        if (inputConnection != null && str != null && str.length() != 0) {
            String capitalizeLineTextIfNeeded = capitalizeLineTextIfNeeded(str);
            if (capitalizeLineTextIfNeeded.contains(" ")) {
                this.numberModeActive = false;
            }
            this.cursorTargetingCurrentItem = false;
            try {
                inputConnection.finishComposingText();
            } catch (Throwable th) {
            }
            boolean z = BrailleInputWriter.commit(
                    inputConnection,
                    capitalizeLineTextIfNeeded,
                    BrailleImeInputPolicy.needsKeyEvents(getCurrentInputEditorInfo()));
            if (!z) {
                if (capitalizeLineTextIfNeeded.length() == 1) {
                    try {
                        sendKeyChar(capitalizeLineTextIfNeeded.charAt(0));
                    } catch (Throwable th3) {
                    }
                } else {
                    try {
                        inputConnection.commitText(capitalizeLineTextIfNeeded, 1);
                    } catch (Throwable th4) {
                    }
                }
            }
        }
    }

    private String applyToneToSingleChar(String str, String str2) {
        char charAt;
        int vowelRowOf;
        if (str == null || str.length() != 1 || str2 == null) {
            return str;
        }
        int i = toneIndexOf(str2);
        if (i >= 0 && (vowelRowOf = vowelRowOf((charAt = str.charAt(0)))) >= 0) {
            String str3 = VIET_VOWELS[vowelRowOf][i];
            if (Character.isUpperCase(charAt)) {
                str3 = str3.toUpperCase(new Locale("vi", "VN"));
            }
            return str3;
        }
        return str;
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
        activeService = this;
        if (TableMode.contractions(this)) {
            Grade2Buffer.preloadAsync(this);
        }
    }

    private SoundSlot slotFor(int i) {
        if (i == 1) {
            return this.capitalSlot;
        }
        if (i == 2) {
            return this.spaceSlot;
        }
        return this.typingSlot;
    }

    private void updateSlotUri(SoundSlot soundSlot, String str) {
        String str2 = str != null ? str : "";
        if (str2.equals(soundSlot.uri)) {
            return;
        }
        releaseSlot(soundSlot);
        soundSlot.uri = str2;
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

    private void vibrateForLevel(View view, long j) {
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

        public void triggerFeedback(View view, long j, int i, int i2) {
        triggerFeedback(view, j, i, i2, 0);
    }

    private void triggerFeedback(View view, long j, int i, int i2, int i3) {
        boolean z = this.feedbackMode == 0 || this.feedbackMode == 1;
        boolean z2 = this.feedbackMode == 0 || this.feedbackMode == 2;
        if (z) {
            vibrateForLevel(view, j);
        }
        if (!z2 || playSlot(slotFor(i3)) || i < 0) return;
        String event = i3 == 1 ? "braille_capital" : i3 == 2 ? "braille_space" : "braille_key";
        if (BrailleThemeSounds.play(event) || this.toneGenerator == null) return;
        try {
            this.toneGenerator.startTone(i, i2);
        } catch (Throwable th) {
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

    private void reloadAllSettings() {
        String string;
        resetDefaultGestures();
        resetDefaultVietnameseBraille();
        this.usePerDotGestures = SettingRead.getBoolean(this.prefs, "use_per_dot_gestures", true);
        this.slateAndStylusMode = SettingRead.getBoolean(this.prefs, "slate_and_stylus", false);
        this.invertKeyboard180 = SettingRead.getBoolean(this.prefs, "invert_180", false);
        this.autoCapitalize = SettingRead.getBoolean(this.prefs, "auto_capitalize", true);
        this.capitalizeLine = SettingRead.getBoolean(this.prefs, "capitalize_line", false);
        this.doubleSpacePeriod = SettingRead.getBoolean(this.prefs, "double_space_period", true);
        this.privacyScreenActive = SettingRead.getBoolean(this.prefs, "privacy_screen", false);
        this.feedbackMode = SettingsAdditions.normalizeFeedbackMode(SettingRead.getInt(this.prefs, "feedback_mode", 0));
        this.echoMode = BrailleKeyboardEchoSettings.read(this);
        this.speakPasswordChars = SettingRead.getBoolean(this.prefs, "speak_password_chars", false);
        this.vibrationLevel = SettingRead.getInt(this.prefs, "vibration_level", 1);
        updateSlotUri(this.typingSlot, SettingRead.getBoolean(this.prefs, "use_custom_sound", false) ? SettingRead.getString(this.prefs, "custom_sound_uri", "") : "");
        updateSlotUri(this.capitalSlot, SettingRead.getString(this.prefs, "custom_sound_capital_uri", ""));
        updateSlotUri(this.spaceSlot, SettingRead.getString(this.prefs, "custom_sound_space_uri", ""));
        this.letterDelayMs = Math.min(Math.max(SettingRead.getInt(this.prefs, "letter_delay_ms", 500), 1), 1000);
        this.gestureDelayMs = Math.min(Math.max(SettingRead.getInt(this.prefs, "gesture_delay_ms", 500), 200), 500);
        this.useCalibratedPoints = SettingRead.getBoolean(this.prefs, "use_calibrated_points", false);
        for (int i = 1; i <= 6; i++) {
            this.calDotX[i] = SettingRead.getFloat(this.prefs, new StringBuffer().append("cal_x_").append(i).toString(), 0.0f);
            this.calDotY[i] = SettingRead.getFloat(this.prefs, new StringBuffer().append("cal_y_").append(i).toString(), 0.0f);
        }
        for (String str : new String[]{MainActivity.GES_DOT1_DOWN, MainActivity.GES_DOT1_UP, MainActivity.GES_DOT1_LEFT, MainActivity.GES_DOT1_RIGHT, MainActivity.GES_DOT2_DOWN, MainActivity.GES_DOT2_UP, MainActivity.GES_DOT2_LEFT, MainActivity.GES_DOT2_RIGHT, MainActivity.GES_DOT3_DOWN, MainActivity.GES_DOT3_UP, MainActivity.GES_DOT3_LEFT, MainActivity.GES_DOT3_RIGHT, MainActivity.GES_DOT4_DOWN, MainActivity.GES_DOT4_UP, MainActivity.GES_DOT4_LEFT, MainActivity.GES_DOT4_RIGHT, MainActivity.GES_DOT5_DOWN, MainActivity.GES_DOT5_UP, MainActivity.GES_DOT5_LEFT, MainActivity.GES_DOT5_RIGHT, MainActivity.GES_DOT6_DOWN, MainActivity.GES_DOT6_UP, MainActivity.GES_DOT6_LEFT, MainActivity.GES_DOT6_RIGHT, MainActivity.GES_GLOBAL_DOWN_1, MainActivity.GES_GLOBAL_UP_1, MainActivity.GES_GLOBAL_LEFT_1, MainActivity.GES_GLOBAL_RIGHT_1, MainActivity.GES_GLOBAL_DOWN_2, MainActivity.GES_GLOBAL_UP_2, MainActivity.GES_GLOBAL_LEFT_2, MainActivity.GES_GLOBAL_RIGHT_2, "DOT7_DOWN", "DOT7_UP", "DOT7_LEFT", "DOT7_RIGHT", "DOT8_DOWN", "DOT8_UP", "DOT8_LEFT", "DOT8_RIGHT"}) {
            String string4 = SettingRead.getString(this.prefs, new StringBuffer().append("ges_").append(str).toString(), (String) null);
            if (MainActivity.ACT_START_CALIBRATION.equals(string4)) {
                string4 = MainActivity.ACT_NONE;
            }
            if (string4 != null && string4.length() > 0) {
                this.gestureActionMap.put(str, string4);
            }
        }
        String string5 = SettingRead.getString(this.prefs, "custom_char_keys", (String) null);
        if (string5 != null) {
            this.charToDotsMap.clear();
            if (string5.length() > 0) {
                for (String str2 : string5.split("\u001f")) {
                    if (str2 != null && str2.length() > 0 && (string = SettingRead.getString(this.prefs, new StringBuffer().append("char_dots_").append(str2).toString(), (String) null)) != null && string.length() > 0) {
                        this.charToDotsMap.put(str2, normalizeDotsString(string));
                    }
                }
            }
        }
        fixHyphenDotsConflict();
        ensureEmojiToggleGesture();
        loadEmojiSettings();
        rebuildDotsLookupMap();
    }

    private void resetDefaultEmoji() {
        this.emojiToDotsMap.clear();
        this.emojiToDotsMap.put("😀", "1");
        this.emojiToDotsMap.put("😂", "2");
        this.emojiToDotsMap.put("😢", "3");
        this.emojiToDotsMap.put("😡", "4");
        this.emojiToDotsMap.put("👍", "5");
        this.emojiToDotsMap.put("❤️", "6");
        EmojiPack23.addMissing(this.emojiToDotsMap);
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
        }
        this.dotsToEmojiMap.clear();
        for (Map.Entry<String, String> entry : this.emojiToDotsMap.entrySet()) {
            String normalize2 = EmojiDots.normalize(entry.getValue());
            if (normalize2.length() > 0 && !this.dotsToEmojiMap.containsKey(normalize2)) {
                this.dotsToEmojiMap.put(normalize2, entry.getKey());
            }
        }
    }

    private String describeEmoji(String str) {
        String label = EmojiPack23.label(str);
        return label != null ? label : "😀".equals(str) ? "mặt cười" : "😂".equals(str) ? "cười ra nước mắt" : "😢".equals(str) ? "mặt khóc" : "😡".equals(str) ? "mặt giận dữ" : "👍".equals(str) ? "giơ ngón cái, thích" : ("❤️".equals(str) || "❤".equals(str)) ? "trái tim" : str;
    }

    private void ensureEmojiToggleGesture() {
        if (!this.gestureActionMap.containsValue(MainActivity.ACT_TOGGLE_EMOJI) && MainActivity.ACT_SPEAK_STATS.equals(this.gestureActionMap.get(MainActivity.GES_DOT3_RIGHT))) {
            this.gestureActionMap.put(MainActivity.GES_DOT3_RIGHT, MainActivity.ACT_TOGGLE_EMOJI);
        }
    }

    private void toggleEmojiMode() {
        this.emojiModeActive = !this.emojiModeActive;
        this.numberModeActive = false;
        triggerFeedback(this.imeCanvasView, 50L, 28, 90);
        speak(this.emojiModeActive ? "Chế độ biểu tượng cảm xúc" : "Chế độ chữ cái", true);
    }

    private void processEmojiChord(String str, InputConnection inputConnection) {
        String str2 = this.dotsToEmojiMap.get(str);
        if (str2 == null) {
            triggerFeedback(this.imeCanvasView, 70L, 21, 110);
            speak(new StringBuffer().append("Chưa có biểu tượng cho chấm ").append(str).toString(), true);
            return;
        }
        triggerFeedback(this.imeCanvasView, 40L, 25, 65, 0);
        this.capitalSignCount = 0;
        this.carriedToneName = (String) null;
        this.carriedToneUsed = false;
        commitTextSafely(inputConnection, str2);
        if ((this.echoMode == 0 || this.echoMode == 1) && !screenReaderEchoesTypedText()) {
            speak(hidePasswordInSpeech() ? "Sao" : describeEmoji(str2), true);
        }
    }

    private int lastSymbolLength(CharSequence charSequence) {
        int length = charSequence.length();
        if (length == 0) {
            return 0;
        }
        int i = length;
        while (i > 0) {
            int codePointBefore = Character.codePointBefore(charSequence, i);
            i -= Character.charCount(codePointBefore);
            if (!(codePointBefore == 65039 || codePointBefore == 65038 || codePointBefore == 8205 || (codePointBefore >= 127995 && codePointBefore <= 127999)) || i <= 0) {
                if (i <= 0 || Character.codePointBefore(charSequence, i) != 8205) {
                    break;
                }
            }
        }
        return length - i;
    }

    private int firstSymbolLength(CharSequence charSequence) {
        int length = charSequence.length();
        if (length == 0) {
            return 0;
        }
        int charCount = 0 + Character.charCount(Character.codePointAt(charSequence, 0));
        while (charCount < length) {
            int codePointAt = Character.codePointAt(charSequence, charCount);
            if (codePointAt == 65039 || codePointAt == 65038 || (codePointAt >= 127995 && codePointAt <= 127999)) {
                charCount += Character.charCount(codePointAt);
            } else {
                if (codePointAt != 8205) {
                    break;
                }
                charCount += Character.charCount(codePointAt);
                if (charCount < length) {
                    charCount += Character.charCount(Character.codePointAt(charSequence, charCount));
                }
            }
        }
        return charCount;
    }

    private void fixHyphenDotsConflict() {
        String str = this.charToDotsMap.get("-");
        String str2 = this.charToDotsMap.get("dấu ngã");
        if (str == null || str2 == null || !normalizeDotsString(str).equals(normalizeDotsString(str2))) {
            return;
        }
        boolean z = false;
        Iterator<Map.Entry<String, String>> it = this.charToDotsMap.entrySet().iterator();
        while (true) {
            if (!it.hasNext()) {
                break;
            }
            Map.Entry<String, String> next = it.next();
            if (!"-".equals(next.getKey()) && "356".equals(normalizeDotsString(next.getValue()))) {
                z = true;
                break;
            }
        }
        if (z) {
            return;
        }
        this.charToDotsMap.put("-", "356");
    }

        public void savePhoneOptionsFromIme() {
        SharedPreferences.Editor edit = this.prefs.edit();
        edit.putBoolean("privacy_screen", this.privacyScreenActive);
        edit.putInt("feedback_mode", this.feedbackMode);
        edit.putBoolean("use_calibrated_points", this.useCalibratedPoints);
        edit.putBoolean("auto_capitalize", this.autoCapitalize);
        edit.putBoolean("capitalize_line", this.capitalizeLine);
        edit.putBoolean("speak_password_chars", this.speakPasswordChars);
        for (int i = 1; i <= 6; i++) {
            edit.putFloat(new StringBuffer().append("cal_x_").append(i).toString(), this.calDotX[i]);
            edit.putFloat(new StringBuffer().append("cal_y_").append(i).toString(), this.calDotY[i]);
        }
        edit.apply();
    }

    private void resetDefaultGestures() {
        this.gestureActionMap.clear();
        this.gestureActionMap.put(MainActivity.GES_DOT1_DOWN, MainActivity.ACT_MOVE_CHAR_NEXT);
        this.gestureActionMap.put(MainActivity.GES_DOT1_UP, MainActivity.ACT_MOVE_CHAR_PREV);
        this.gestureActionMap.put(MainActivity.GES_DOT1_LEFT, MainActivity.ACT_READ_CHAR);
        this.gestureActionMap.put(MainActivity.GES_DOT1_RIGHT, MainActivity.ACT_CYCLE_FEEDBACK);
        this.gestureActionMap.put(MainActivity.GES_DOT2_DOWN, MainActivity.ACT_MOVE_WORD_NEXT);
        this.gestureActionMap.put(MainActivity.GES_DOT2_UP, MainActivity.ACT_MOVE_WORD_PREV);
        this.gestureActionMap.put(MainActivity.GES_DOT2_LEFT, MainActivity.ACT_READ_WORD);
        this.gestureActionMap.put(MainActivity.GES_DOT2_RIGHT, MainActivity.ACT_CYCLE_ECHO);
        this.gestureActionMap.put(MainActivity.GES_DOT3_DOWN, MainActivity.ACT_MOVE_LINE_NEXT);
        this.gestureActionMap.put(MainActivity.GES_DOT3_UP, MainActivity.ACT_MOVE_LINE_PREV);
        this.gestureActionMap.put(MainActivity.GES_DOT3_LEFT, MainActivity.ACT_READ_LINE);
        this.gestureActionMap.put(MainActivity.GES_DOT3_RIGHT, MainActivity.ACT_TOGGLE_EMOJI);
        this.gestureActionMap.put(MainActivity.GES_DOT4_DOWN, MainActivity.ACT_SPACE);
        this.gestureActionMap.put(MainActivity.GES_DOT4_UP, MainActivity.ACT_BACKSPACE);
        this.gestureActionMap.put(MainActivity.GES_DOT4_LEFT, MainActivity.ACT_TOGGLE_PRIVACY);
        this.gestureActionMap.put(MainActivity.GES_DOT4_RIGHT, MainActivity.ACT_ENTER);
        this.gestureActionMap.put(MainActivity.GES_DOT5_DOWN, MainActivity.ACT_SPACE);
        this.gestureActionMap.put(MainActivity.GES_DOT5_UP, MainActivity.ACT_DELETE_WORD);
        this.gestureActionMap.put(MainActivity.GES_DOT5_LEFT, MainActivity.ACT_SET_MARK);
        this.gestureActionMap.put(MainActivity.GES_DOT5_RIGHT, MainActivity.ACT_EXIT_KEYBOARD);
        this.gestureActionMap.put(MainActivity.GES_DOT6_DOWN, MainActivity.ACT_CYCLE_SELECTION_MENU);
        this.gestureActionMap.put(MainActivity.GES_DOT6_UP, MainActivity.ACT_DELETE_LINE);
        this.gestureActionMap.put(MainActivity.GES_DOT6_LEFT, MainActivity.ACT_EXEC_SELECTION_MENU);
        this.gestureActionMap.put(MainActivity.GES_DOT6_RIGHT, MainActivity.ACT_SPEAK_TEXT);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_DOWN_1, MainActivity.ACT_SPACE);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_UP_1, MainActivity.ACT_BACKSPACE);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_LEFT_1, MainActivity.ACT_TOGGLE_PRIVACY);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_RIGHT_1, MainActivity.ACT_SPEAK_TEXT);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_DOWN_2, MainActivity.ACT_ENTER);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_UP_2, MainActivity.ACT_DELETE_WORD);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_LEFT_2, MainActivity.ACT_EXIT_KEYBOARD);
        this.gestureActionMap.put(MainActivity.GES_GLOBAL_RIGHT_2, MainActivity.ACT_NONE);
    }

    private void resetDefaultVietnameseBraille() {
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

    private boolean screenReaderEchoesTypedText() {
        return !this.isPasswordInput && BrailleMeridianBridge.isAvailable();
    }

        public void addDotToPendingChord(int i, View view) {
        if (i >= 1 && i <= 8) {
            this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
            if (!this.pendingChordDots[i]) {
                this.pendingChordDots[i] = true;
                triggerFeedback(view, 22L, 24, 40);
                if (this.imeCanvasView != null) {
                    this.imeCanvasView.invalidate();
                }
            }
            if (this.letterDelayMs <= 1 && (i == 1 || i == 6)) {
                commitPendingDotsNow();
            } else {
                this.mainHandler.postDelayed(this.singleFingerCommitRunnable, this.letterDelayMs);
            }
        }
    }

    private void clearPendingDots() {
        this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
        for (int i = 1; i <= 8; i++) {
            this.pendingChordDots[i] = false;
        }
        if (this.imeCanvasView != null) {
            this.imeCanvasView.invalidate();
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
        if (this.imeCanvasView != null) {
            this.imeCanvasView.invalidate();
        }
        String sb2 = sb.toString();
        if (sb2.length() == 0) {
            return;
        }
        queueInputChord(sb2);
    }

    public void processSingleChordForSequence(String str) {
        InputConnection currentInputConnection = getCurrentInputConnection();
        if (currentInputConnection != null) {
            this.cursorTargetingCurrentItem = false;
            if (this.emojiModeActive) {
                processEmojiChord(str, currentInputConnection);
                return;
            }
            String str2 = this.dotsToCharMap.get(str);
            if (str2 == null && "3456".equals(str)) {
                str2 = "dấu báo số";
            }
            if (str2 == null) {
                triggerFeedback(this.imeCanvasView, 70L, 21, 110);
                speak(new StringBuffer().append("Chưa có chấm ").append(str).toString(), true);
                return;
            }
            triggerFeedback(this.imeCanvasView, 40L, 25, 65, "dấu viết hoa".equals(str2) ? 1 : 0);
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
                    commitTextSafely(currentInputConnection, convertDotsToDigit);
                    if ((this.echoMode == 0 || this.echoMode == 1) && !screenReaderEchoesTypedText()) {
                        speak(hidePasswordInSpeech() ? "Sao" : convertDotsToDigit, true);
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
                boolean z = !this.isPasswordInput && applyCarriedToneToCurrentWord(currentInputConnection);
                this.carriedToneUsed = z;
                if (z) {
                    speakTyping(new StringBuffer().append(str2).append(hidePasswordInSpeech() ? "" : new StringBuffer().append(", ").append(getWordBeforeCursor(currentInputConnection)).toString()).toString(), true);
                    return;
                } else {
                    speakTyping(new StringBuffer().append(str2).append("").toString(), true);
                    return;
                }
            }
            String str3 = str2;
            if (this.nextCharCapital || this.capsLockWord || this.capsLockSticky) {
                str3 = str3.toUpperCase(new Locale("vi", "VN"));
                this.nextCharCapital = false;
            }
            boolean z2 = this.carriedToneName != null && str3.length() == 1 && Character.isLetter(str3.charAt(0));
            if (z2 && this.isPasswordInput) {
                String applyToneToSingleChar = applyToneToSingleChar(str3, this.carriedToneName);
                commitTextSafely(currentInputConnection, applyToneToSingleChar);
                this.carriedToneName = (String) null;
                this.carriedToneUsed = true;
                if ((this.echoMode == 0 || this.echoMode == 1) && !screenReaderEchoesTypedText()) {
                    speak(describeTextForSpeech(hidePasswordInSpeech() ? "Sao" : applyToneToSingleChar), true);
                    return;
                }
                return;
            }
            commitTextSafely(currentInputConnection, str3);
            String str4 = str3;
            if (z2) {
                if (applyCarriedToneToCurrentWord(currentInputConnection)) {
                    this.carriedToneUsed = true;
                    CharSequence textBeforeCursor = currentInputConnection.getTextBeforeCursor(1, 0);
                    if (textBeforeCursor != null && textBeforeCursor.length() > 0) {
                        str4 = textBeforeCursor.toString();
                    }
                }
            } else {
                this.carriedToneName = (String) null;
                this.carriedToneUsed = false;
            }
            if ((this.echoMode == 0 || this.echoMode == 1) && !screenReaderEchoesTypedText()) {
                speak(describeTextForSpeech(hidePasswordInSpeech() ? "Sao" : str4), true);
            }
        }
    }

    private String convertDotsToDigit(String str) {
        return "1".equals(str) ? "1" : "12".equals(str) ? "2" : "14".equals(str) ? "3" : "145".equals(str) ? "4" : "15".equals(str) ? "5" : "124".equals(str) ? "6" : "1245".equals(str) ? "7" : "125".equals(str) ? "8" : "24".equals(str) ? "9" : "245".equals(str) ? "0" : (String) null;
    }

    private boolean isVietnameseToneKey(String str) {
        return "dấu sắc".equals(str) || "dấu huyền".equals(str) || "dấu hỏi".equals(str) || "dấu ngã".equals(str) || "dấu nặng".equals(str);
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

    private boolean applyCarriedToneToCurrentWord(InputConnection inputConnection) {
        char charAt;
        int i = toneIndexOf(this.carriedToneName);
        if (i < 0 || inputConnection == null) {
            return false;
        }
        CharSequence textBeforeCursor = inputConnection.getTextBeforeCursor(40, 0);
        if (textBeforeCursor == null || textBeforeCursor.length() == 0) {
            return false;
        }
        String charSequence = textBeforeCursor.toString();
        int length = charSequence.length();
        while (length > 0 && (charAt = charSequence.charAt(length - 1)) != ' ' && charAt != '\n') {
            length--;
        }
        if (length >= charSequence.length()) {
            return false;
        }
        String substring = charSequence.substring(length);
        int length2 = substring.length();
        int[] iArr = new int[length2];
        for (int i2 = 0; i2 < length2; i2++) {
            iArr[i2] = vowelRowOf(substring.charAt(i2));
        }
        int i3 = -1;
        int i4 = 0;
        while (true) {
            if (i4 >= length2) {
                break;
            }
            if (iArr[i4] < 0) {
                i4++;
            } else {
                i3 = i4;
                break;
            }
        }
        if (i3 < 0) {
            return false;
        }
        if (i3 > 0 && i3 + 1 < length2 && iArr[i3 + 1] >= 0) {
            char lowerCase = Character.toLowerCase(substring.charAt(i3 - 1));
            if (lowerCase == 'q' && iArr[i3] == 9) {
                i3++;
            } else if (lowerCase == 'g' && iArr[i3] == 5) {
                i3++;
            }
        }
        int i5 = i3;
        int i6 = i3;
        while (i6 + 1 < length2 && iArr[i6 + 1] >= 0) {
            i6++;
        }
        int i7 = (i6 - i5) + 1;
        boolean z = i6 + 1 < length2;
        int i8 = -1;
        for (int i9 = i6; i9 >= i5; i9--) {
            int i10 = iArr[i9];
            if (i10 == 1 || i10 == 2 || i10 == 4 || i10 == 7 || i10 == 8 || i10 == 10) {
                i8 = i9;
                break;
            }
        }
        if (i8 < 0) {
            if (i7 == 1) {
                i8 = i5;
            } else if (i7 == 2) {
                int i11 = iArr[i5];
                int i12 = iArr[i6];
                i8 = z || ((i11 == 6 && (i12 == 0 || i12 == 3)) || (i11 == 9 && i12 == 11)) ? i6 : i5;
            } else if (i7 == 3) {
                i8 = i5 + 1;
            } else {
                i8 = i6;
            }
        }
        StringBuilder sb = new StringBuilder();
        int i13 = 0;
        while (i13 < length2) {
            char charAt2 = substring.charAt(i13);
            if (iArr[i13] >= 0) {
                String str = VIET_VOWELS[iArr[i13]][i13 == i8 ? i : 0];
                if (Character.isUpperCase(charAt2)) {
                    str = str.toUpperCase(new Locale("vi", "VN"));
                }
                sb.append(str);
            } else {
                sb.append(charAt2);
            }
            i13++;
        }
        String sb2 = sb.toString();
        inputConnection.beginBatchEdit();
        inputConnection.deleteSurroundingText(length2, 0);
        inputConnection.commitText(sb2, 1);
        inputConnection.endBatchEdit();
        return true;
    }

        public void dispatchSwipeGesture(int i, String str, boolean z) {
        String str2;
        clearPendingDots();
        if (z) {
            if ("DOWN".equals(str)) {
                str2 = MainActivity.GES_GLOBAL_DOWN_2;
            } else if ("UP".equals(str)) {
                str2 = MainActivity.GES_GLOBAL_UP_2;
            } else {
                str2 = "LEFT".equals(str) ? MainActivity.GES_GLOBAL_LEFT_2 : MainActivity.GES_GLOBAL_RIGHT_2;
            }
        } else if (this.usePerDotGestures && i >= 1 && i <= 8) {
            str2 = new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("DOT").append(i).toString()).append("_").toString()).append(str).toString();
        } else if ("DOWN".equals(str)) {
            str2 = MainActivity.GES_GLOBAL_DOWN_1;
        } else if ("UP".equals(str)) {
            str2 = MainActivity.GES_GLOBAL_UP_1;
        } else {
            str2 = "LEFT".equals(str) ? MainActivity.GES_GLOBAL_LEFT_1 : MainActivity.GES_GLOBAL_RIGHT_1;
        }
        String str3 = this.gestureActionMap.get(str2);
        if (str3 == null || MainActivity.ACT_NONE.equals(str3)) {
            return;
        }
        executeImeAction(str3);
    }

    private DocumentSnapshot readDocumentSnapshot(InputConnection inputConnection) {
        DocumentSnapshot documentSnapshot = new DocumentSnapshot();
        documentSnapshot.text = "";
        documentSnapshot.cursor = 0;
        documentSnapshot.supportsDirectSelection = false;
        if (inputConnection == null) {
            return documentSnapshot;
        }
        try {
            ExtractedText extractedText = inputConnection.getExtractedText(new ExtractedTextRequest(), 0);
            if (extractedText != null && extractedText.text != null) {
                documentSnapshot.text = extractedText.text.toString();
                documentSnapshot.cursor = Math.max(0, Math.min(extractedText.selectionEnd, documentSnapshot.text.length()));
                documentSnapshot.supportsDirectSelection = true;
                return documentSnapshot;
            }
        } catch (Throwable th) {
        }
        CharSequence textBeforeCursor = inputConnection.getTextBeforeCursor(2000, 0);
        CharSequence textAfterCursor = inputConnection.getTextAfterCursor(2000, 0);
        String charSequence = textBeforeCursor != null ? textBeforeCursor.toString() : "";
        documentSnapshot.text = new StringBuffer().append(charSequence).append(textAfterCursor != null ? textAfterCursor.toString() : "").toString();
        documentSnapshot.cursor = charSequence.length();
        return documentSnapshot;
    }

    private void moveCursorTo(InputConnection inputConnection, DocumentSnapshot documentSnapshot, int i) {
        if (inputConnection == null) {
            return;
        }
        int max = Math.max(0, Math.min(i, documentSnapshot.text.length()));
        if (documentSnapshot.supportsDirectSelection) {
            inputConnection.setSelection(max, max);
            return;
        }
        int i2 = max - documentSnapshot.cursor;
        int i3 = i2 > 0 ? 22 : 21;
        int abs = Math.abs(i2);
        for (int i4 = 0; i4 < abs; i4++) {
            sendDownUpKeyEvents(i3);
        }
    }

    private int getFirstWordStartInLine(String str, int i) {
        int lineStart = getLineStart(str, i);
        int lineEnd = getLineEnd(str, i);
        int i2 = lineStart;
        while (i2 < lineEnd && str.charAt(i2) == ' ') {
            i2++;
        }
        return i2;
    }

    private void executeImeAction(String str) {
        InputConnection currentInputConnection;
        CharSequence selectedText;
        String describeEmoji;
        String describeEmoji2;
        String describeEmoji3;
        flushInsertionQueue();
        if (handleGrade2Action(str)) {
            return;
        }
        if ("LOCATE_INDEX_DOTS".equals(str)) {
            BrailleImeCanvasView brailleImeCanvasView = this.imeCanvasView;
            announceDotLocator((brailleImeCanvasView == null || !brailleImeCanvasView.armDotLocator()) ? "Hãy bật Rung định vị chấm 1 và 4 trong cài đặt." : "Dò chấm 1 và 4. Rê một ngón, rồi nhấc để gõ.");
            return;
        }
        if ("PLACE_DOTS_IN_ORDER".equals(str)) {
            BrailleImeCanvasView brailleImeCanvasView2 = this.imeCanvasView;
            if (brailleImeCanvasView2 != null) {
                brailleImeCanvasView2.startOrderedCalibration();
                return;
            }
            return;
        }
        if (!executeWritingAction(str) && !handleEditorReadOrEdge(str) && (currentInputConnection = getCurrentInputConnection()) != null) {
            long currentTimeMillis = System.currentTimeMillis();
            this.capitalSignCount = 0;
            this.carriedToneName = (String) null;
            this.carriedToneUsed = false;
            if ((MainActivity.ACT_BACKSPACE.equals(str) || MainActivity.ACT_DELETE_WORD.equals(str)) && (selectedText = currentInputConnection.getSelectedText(0)) != null && selectedText.length() > 0) {
                if (!currentInputConnection.commitText("", 1)) {
                    sendDownUpKeyEvents(67);
                }
                speak("Đã xóa phần đã chọn", true);
                return;
            }
            if (MainActivity.ACT_SPACE.equals(str)) {
                this.cursorTargetingCurrentItem = false;
                this.numberModeActive = false;
                this.capsLockWord = false;
                CharSequence textBeforeCursor = this.isPasswordInput ? (CharSequence) null : currentInputConnection.getTextBeforeCursor(2, 0);
                if (!this.isPasswordInput && this.doubleSpacePeriod && currentTimeMillis - this.lastSpaceTimeMs <= DOUBLE_SPACE_THRESHOLD_MS && textBeforeCursor != null && textBeforeCursor.length() == 2 && textBeforeCursor.charAt(1) == ' ' && textBeforeCursor.charAt(0) != ' ' && textBeforeCursor.charAt(0) != '.') {
                    currentInputConnection.beginBatchEdit();
                    currentInputConnection.deleteSurroundingText(1, 0);
                    currentInputConnection.commitText(". ", 1);
                    currentInputConnection.endBatchEdit();
                    this.lastSpaceTimeMs = 0L;
                    if (this.autoCapitalize) {
                        this.nextCharCapital = true;
                    }
                    triggerFeedback(this.imeCanvasView, 45L, 25, 70, 2);
                    speakTyping("Chấm câu", true);
                    return;
                }
                String wordBeforeCursor = this.isPasswordInput ? "" : getWordBeforeCursor(currentInputConnection);
                commitTextSafely(currentInputConnection, " ");
                this.lastSpaceTimeMs = currentTimeMillis;
                triggerFeedback(this.imeCanvasView, 30L, 25, 50, 2);
                if (!screenReaderEchoesTypedText()) {
                    if (!hidePasswordInSpeech() && ((this.echoMode == 0 || this.echoMode == 2) && wordBeforeCursor.length() > 0)) {
                        speak(wordBeforeCursor, true);
                        return;
                    } else {
                        speakTyping("Dấu cách", true);
                        return;
                    }
                }
                return;
            }
            if (MainActivity.ACT_BACKSPACE.equals(str)) {
                CharSequence selectedText2 = currentInputConnection.getSelectedText(0);
                if (selectedText2 != null && selectedText2.length() > 0) {
                    currentInputConnection.commitText("", 1);
                    this.cursorTargetingCurrentItem = false;
                    triggerFeedback(this.imeCanvasView, 40L, 26, 60);
                    speak("Đã xóa vùng đang chọn", true);
                    return;
                }
                CharSequence textBeforeCursor2 = currentInputConnection.getTextBeforeCursor(16, 0);
                if (textBeforeCursor2 != null && textBeforeCursor2.length() > 0) {
                    int lastSymbolLength = lastSymbolLength(textBeforeCursor2);
                    String charSequence = textBeforeCursor2.subSequence(textBeforeCursor2.length() - lastSymbolLength, textBeforeCursor2.length()).toString();
                    if (!currentInputConnection.deleteSurroundingText(lastSymbolLength, 0)) {
                        sendDownUpKeyEvents(67);
                    }
                    triggerFeedback(this.imeCanvasView, 40L, 26, 60);
                    if (lastSymbolLength == 1) {
                        describeEmoji3 = describeCharForSpeech(charSequence.charAt(0));
                    } else {
                        describeEmoji3 = describeEmoji(charSequence);
                    }
                    speak(new StringBuffer().append("Đã xóa ").append(hidePasswordInSpeech() ? "ký tự" : describeEmoji3).toString(), true);
                    return;
                }
                speak("không có kí tự để xoá", true);
                return;
            }
            if (MainActivity.ACT_DELETE_WORD.equals(str)) {
                CharSequence textBeforeCursor3 = currentInputConnection.getTextBeforeCursor(64, 0);
                if (textBeforeCursor3 == null || textBeforeCursor3.length() <= 0) {
                    speak("Không có từ để xóa", true);
                    return;
                }
                String charSequence2 = textBeforeCursor3.toString();
                int length = charSequence2.length();
                int i = length;
                while (i > 0 && charSequence2.charAt(i - 1) == ' ') {
                    i--;
                }
                while (i > 0 && charSequence2.charAt(i - 1) != ' ' && charSequence2.charAt(i - 1) != '\n') {
                    i--;
                }
                int i2 = length - i;
                String trim = charSequence2.substring(i, length).trim();
                currentInputConnection.deleteSurroundingText(i2, 0);
                triggerFeedback(this.imeCanvasView, 55L, 26, 85);
                speak(new StringBuffer().append("Đã xóa từ ").append(hidePasswordInSpeech() ? "" : trim).toString(), true);
                return;
            }
            if (MainActivity.ACT_DELETE_LINE.equals(str)) {
                DocumentSnapshot readDocumentSnapshot = readDocumentSnapshot(currentInputConnection);
                if (readDocumentSnapshot.text.length() == 0) {
                    speak("không có dòng để xoá", true);
                    return;
                }
                if (currentTimeMillis - this.lastDeleteLineRequestMs > DOUBLE_SWIPE_CONFIRM_MS) {
                    this.lastDeleteLineRequestMs = currentTimeMillis;
                    triggerFeedback(this.imeCanvasView, 50L, 28, 90);
                    speak("Vuốt thêm 1 lần nữa để xác nhận xóa cả dòng", true);
                    return;
                }
                this.lastDeleteLineRequestMs = 0L;
                this.cursorTargetingCurrentItem = false;
                int lineStart = getLineStart(readDocumentSnapshot.text, readDocumentSnapshot.cursor);
                int lineEnd = getLineEnd(readDocumentSnapshot.text, readDocumentSnapshot.cursor);
                String substring = readDocumentSnapshot.text.substring(lineStart, lineEnd);
                int i3 = readDocumentSnapshot.cursor - lineStart;
                int i4 = lineEnd - readDocumentSnapshot.cursor;
                if (lineEnd < readDocumentSnapshot.text.length() && readDocumentSnapshot.text.charAt(lineEnd) == '\n') {
                    i4++;
                }
                currentInputConnection.deleteSurroundingText(Math.max(0, i3), Math.max(0, i4));
                triggerFeedback(this.imeCanvasView, 80L, 26, 110);
                speak(new StringBuffer().append("Đã xóa dòng: ").append(substring).toString(), true);
                return;
            }
            if (MainActivity.ACT_CLEAR_ALL.equals(str)) {
                DocumentSnapshot readDocumentSnapshot2 = readDocumentSnapshot(currentInputConnection);
                if (readDocumentSnapshot2.text.length() == 0) {
                    speak("không có gì để xoá", true);
                    return;
                }
                if (currentTimeMillis - this.lastClearAllRequestMs > DOUBLE_SWIPE_CONFIRM_MS) {
                    this.lastClearAllRequestMs = currentTimeMillis;
                    triggerFeedback(this.imeCanvasView, 50L, 28, 90);
                    speak("Vuốt thêm 1 lần nữa để xóa toàn bộ văn bản", true);
                    return;
                }
                this.lastClearAllRequestMs = 0L;
                this.cursorTargetingCurrentItem = false;
                currentInputConnection.beginBatchEdit();
                currentInputConnection.setSelection(0, readDocumentSnapshot2.text.length());
                currentInputConnection.commitText("", 1);
                currentInputConnection.endBatchEdit();
                this.markPos = -1;
                triggerFeedback(this.imeCanvasView, 90L, 26, 120);
                speak("Đã xóa toàn bộ văn bản", true);
                return;
            }
            if (MainActivity.ACT_ENTER.equals(str)) {
                this.cursorTargetingCurrentItem = false;
                this.numberModeActive = false;
                this.capsLockWord = false;
                if (this.autoCapitalize && !this.isPasswordInput) {
                    this.nextCharCapital = true;
                }
                EditorInfo currentInputEditorInfo = getCurrentInputEditorInfo();
                int i5 = currentInputEditorInfo != null ? currentInputEditorInfo.imeOptions : 0;
                int i6 = i5 & 255;
                boolean z = (i5 & 1073741824) != 0;
                boolean z2 = (currentInputEditorInfo == null || (currentInputEditorInfo.inputType & 131072) == 0) ? false : true;
                triggerFeedback(this.imeCanvasView, 45L, 25, 70);
                if (!z2 && !z && i6 != 1 && i6 != 0) {
                    currentInputConnection.performEditorAction(i6);
                    speak("Thực hiện lệnh", true);
                    return;
                } else {
                    commitTextSafely(currentInputConnection, "\n");
                    if (this.capitalizeLine) {
                        this.capitalizeLinePending = true;
                    }
                    speak("Xuống dòng", true);
                    return;
                }
            }
            if (MainActivity.ACT_MOVE_CHAR_NEXT.equals(str)) {
                DocumentSnapshot readDocumentSnapshot3 = readDocumentSnapshot(currentInputConnection);
                if (readDocumentSnapshot3.cursor < readDocumentSnapshot3.text.length()) {
                    int firstSymbolLength = firstSymbolLength(readDocumentSnapshot3.text.subSequence(readDocumentSnapshot3.cursor, readDocumentSnapshot3.text.length()));
                    if (firstSymbolLength <= 0) {
                        firstSymbolLength = 1;
                    }
                    int min = Math.min(readDocumentSnapshot3.text.length(), readDocumentSnapshot3.cursor + firstSymbolLength);
                    moveCursorTo(currentInputConnection, readDocumentSnapshot3, min);
                    triggerFeedback(this.imeCanvasView, 20L, 24, 35);
                    if (min < readDocumentSnapshot3.text.length()) {
                        this.cursorTargetingCurrentItem = true;
                        String substring2 = readDocumentSnapshot3.text.substring(min, min + Math.max(1, firstSymbolLength(readDocumentSnapshot3.text.subSequence(min, readDocumentSnapshot3.text.length()))));
                        if (substring2.length() == 1) {
                            describeEmoji2 = describeCharForSpeech(substring2.charAt(0));
                        } else {
                            describeEmoji2 = describeEmoji(substring2);
                        }
                        speak(describeEmoji2, true);
                        return;
                    }
                    this.cursorTargetingCurrentItem = false;
                    speak("Cuối văn bản", true);
                    return;
                }
                this.cursorTargetingCurrentItem = false;
                speak("Cuối văn bản", true);
                return;
            }
            if (MainActivity.ACT_MOVE_CHAR_PREV.equals(str)) {
                DocumentSnapshot readDocumentSnapshot4 = readDocumentSnapshot(currentInputConnection);
                if (readDocumentSnapshot4.cursor > 0) {
                    int lastSymbolLength2 = lastSymbolLength(readDocumentSnapshot4.text.subSequence(0, readDocumentSnapshot4.cursor));
                    if (lastSymbolLength2 <= 0) {
                        lastSymbolLength2 = 1;
                    }
                    int max = Math.max(0, readDocumentSnapshot4.cursor - lastSymbolLength2);
                    String substring3 = readDocumentSnapshot4.text.substring(max, readDocumentSnapshot4.cursor);
                    moveCursorTo(currentInputConnection, readDocumentSnapshot4, max);
                    this.cursorTargetingCurrentItem = true;
                    triggerFeedback(this.imeCanvasView, 20L, 24, 35);
                    if (substring3.length() == 1) {
                        describeEmoji = describeCharForSpeech(substring3.charAt(0));
                    } else {
                        describeEmoji = describeEmoji(substring3);
                    }
                    speak(describeEmoji, true);
                    return;
                }
                if (readDocumentSnapshot4.text.length() > 0) {
                    this.cursorTargetingCurrentItem = true;
                    speak(new StringBuffer().append("Đầu văn bản, ").append(describeCharForSpeech(readDocumentSnapshot4.text.charAt(0))).toString(), true);
                    return;
                } else {
                    this.cursorTargetingCurrentItem = false;
                    speak("Đầu văn bản", true);
                    return;
                }
            }
            if (MainActivity.ACT_MOVE_WORD_NEXT.equals(str)) {
                DocumentSnapshot readDocumentSnapshot5 = readDocumentSnapshot(currentInputConnection);
                int i7 = readDocumentSnapshot5.cursor;
                if (i7 < readDocumentSnapshot5.text.length()) {
                    while (i7 < readDocumentSnapshot5.text.length() && readDocumentSnapshot5.text.charAt(i7) != ' ' && readDocumentSnapshot5.text.charAt(i7) != '\n') {
                        i7++;
                    }
                    while (i7 < readDocumentSnapshot5.text.length() && (readDocumentSnapshot5.text.charAt(i7) == ' ' || readDocumentSnapshot5.text.charAt(i7) == '\n')) {
                        i7++;
                    }
                    moveCursorTo(currentInputConnection, readDocumentSnapshot5, i7);
                    triggerFeedback(this.imeCanvasView, 25L, 24, 40);
                    if (i7 < readDocumentSnapshot5.text.length()) {
                        this.cursorTargetingCurrentItem = true;
                        String wordAroundPos = getWordAroundPos(readDocumentSnapshot5.text, i7);
                        speak(wordAroundPos.length() > 0 ? wordAroundPos : "Cuối văn bản", true);
                        return;
                    } else {
                        this.cursorTargetingCurrentItem = false;
                        speak("Cuối văn bản", true);
                        return;
                    }
                }
                this.cursorTargetingCurrentItem = false;
                speak("Cuối văn bản", true);
                return;
            }
            if (MainActivity.ACT_MOVE_WORD_PREV.equals(str)) {
                DocumentSnapshot readDocumentSnapshot6 = readDocumentSnapshot(currentInputConnection);
                int i8 = readDocumentSnapshot6.cursor;
                if (i8 > 0) {
                    while (i8 > 0 && (readDocumentSnapshot6.text.charAt(i8 - 1) == ' ' || readDocumentSnapshot6.text.charAt(i8 - 1) == '\n')) {
                        i8--;
                    }
                    while (i8 > 0 && readDocumentSnapshot6.text.charAt(i8 - 1) != ' ' && readDocumentSnapshot6.text.charAt(i8 - 1) != '\n') {
                        i8--;
                    }
                    moveCursorTo(currentInputConnection, readDocumentSnapshot6, i8);
                    this.cursorTargetingCurrentItem = true;
                    triggerFeedback(this.imeCanvasView, 25L, 24, 40);
                    String wordAroundPos2 = getWordAroundPos(readDocumentSnapshot6.text, i8);
                    speak(wordAroundPos2.length() > 0 ? wordAroundPos2 : "Đầu văn bản", true);
                    return;
                }
                String wordAroundPos3 = getWordAroundPos(readDocumentSnapshot6.text, 0);
                if (wordAroundPos3.length() > 0) {
                    this.cursorTargetingCurrentItem = true;
                    speak(new StringBuffer().append("Đầu văn bản, ").append(wordAroundPos3).toString(), true);
                    return;
                } else {
                    this.cursorTargetingCurrentItem = false;
                    speak("Đầu văn bản", true);
                    return;
                }
            }
            if (MainActivity.ACT_MOVE_LINE_NEXT.equals(str)) {
                DocumentSnapshot readDocumentSnapshot7 = readDocumentSnapshot(currentInputConnection);
                int lineEnd2 = getLineEnd(readDocumentSnapshot7.text, readDocumentSnapshot7.cursor);
                if (lineEnd2 < readDocumentSnapshot7.text.length()) {
                    int firstWordStartInLine = getFirstWordStartInLine(readDocumentSnapshot7.text, lineEnd2 + 1);
                    moveCursorTo(currentInputConnection, readDocumentSnapshot7, firstWordStartInLine);
                    this.cursorTargetingCurrentItem = true;
                    String wordAroundPos4 = getWordAroundPos(readDocumentSnapshot7.text, firstWordStartInLine);
                    String trim2 = getLineAtPos(readDocumentSnapshot7.text, firstWordStartInLine).trim();
                    speak(trim2.length() > 0 ? new StringBuffer().append(new StringBuffer().append(wordAroundPos4).append(", dòng: ").toString()).append(trim2).toString() : "Dòng trống", true);
                    return;
                }
                moveCursorTo(currentInputConnection, readDocumentSnapshot7, readDocumentSnapshot7.text.length());
                this.cursorTargetingCurrentItem = true;
                speak("Dòng cuối cùng", true);
                return;
            }
            if (MainActivity.ACT_MOVE_LINE_PREV.equals(str)) {
                DocumentSnapshot readDocumentSnapshot8 = readDocumentSnapshot(currentInputConnection);
                int lineStart2 = getLineStart(readDocumentSnapshot8.text, readDocumentSnapshot8.cursor);
                int firstWordStartInLine2 = getFirstWordStartInLine(readDocumentSnapshot8.text, readDocumentSnapshot8.cursor);
                int i9 = readDocumentSnapshot8.cursor;
                if (lineStart2 == 0 && i9 > firstWordStartInLine2) {
                    moveCursorTo(currentInputConnection, readDocumentSnapshot8, firstWordStartInLine2);
                    this.cursorTargetingCurrentItem = true;
                    String wordAroundPos5 = getWordAroundPos(readDocumentSnapshot8.text, firstWordStartInLine2);
                    speak(new StringBuffer().append("Đầu dòng, ").append(wordAroundPos5.length() > 0 ? wordAroundPos5 : "dòng trống").toString(), true);
                    return;
                }
                if (lineStart2 > 0) {
                    int lineStart3 = getLineStart(readDocumentSnapshot8.text, lineStart2 - 1);
                    moveCursorTo(currentInputConnection, readDocumentSnapshot8, lineStart3);
                    this.cursorTargetingCurrentItem = true;
                    String wordAroundPos6 = getWordAroundPos(readDocumentSnapshot8.text, lineStart3);
                    String trim3 = getLineAtPos(readDocumentSnapshot8.text, lineStart3).trim();
                    speak(trim3.length() > 0 ? new StringBuffer().append(new StringBuffer().append(wordAroundPos6).append(", dòng: ").toString()).append(trim3).toString() : "Dòng trống", true);
                    return;
                }
                this.cursorTargetingCurrentItem = readDocumentSnapshot8.text.length() > 0;
                String wordAroundPos7 = getWordAroundPos(readDocumentSnapshot8.text, firstWordStartInLine2);
                speak(new StringBuffer().append("Dòng đầu tiên").append(wordAroundPos7.length() > 0 ? new StringBuffer().append(", ").append(wordAroundPos7).toString() : "").toString(), true);
                return;
            }
            if (MainActivity.ACT_MOVE_START.equals(str)) {
                DocumentSnapshot readDocumentSnapshot9 = readDocumentSnapshot(currentInputConnection);
                int firstWordStartInLine3 = getFirstWordStartInLine(readDocumentSnapshot9.text, 0);
                moveCursorTo(currentInputConnection, readDocumentSnapshot9, firstWordStartInLine3);
                this.cursorTargetingCurrentItem = readDocumentSnapshot9.text.length() > 0;
                String wordAroundPos8 = getWordAroundPos(readDocumentSnapshot9.text, firstWordStartInLine3);
                speak(new StringBuffer().append("Đầu văn bản").append(wordAroundPos8.length() > 0 ? new StringBuffer().append(", ").append(wordAroundPos8).toString() : "").toString(), true);
                return;
            }
            if (MainActivity.ACT_MOVE_END.equals(str)) {
                DocumentSnapshot readDocumentSnapshot10 = readDocumentSnapshot(currentInputConnection);
                moveCursorTo(currentInputConnection, readDocumentSnapshot10, readDocumentSnapshot10.text.length());
                this.cursorTargetingCurrentItem = false;
                speak("Cuối văn bản", true);
                return;
            }
            if (MainActivity.ACT_READ_CHAR.equals(str)) {
                DocumentSnapshot readDocumentSnapshot11 = readDocumentSnapshot(currentInputConnection);
                if (readDocumentSnapshot11.cursor < readDocumentSnapshot11.text.length()) {
                    this.cursorTargetingCurrentItem = true;
                    speak(describeCharForSpeech(readDocumentSnapshot11.text.charAt(readDocumentSnapshot11.cursor)), true);
                    return;
                } else if (readDocumentSnapshot11.cursor > 0) {
                    speak(describeCharForSpeech(readDocumentSnapshot11.text.charAt(readDocumentSnapshot11.cursor - 1)), true);
                    return;
                } else {
                    speak("Trống", true);
                    return;
                }
            }
            if (MainActivity.ACT_READ_WORD.equals(str)) {
                DocumentSnapshot readDocumentSnapshot12 = readDocumentSnapshot(currentInputConnection);
                String wordAroundPos9 = getWordAroundPos(readDocumentSnapshot12.text, readDocumentSnapshot12.cursor);
                if (wordAroundPos9.length() > 0 && readDocumentSnapshot12.cursor < readDocumentSnapshot12.text.length()) {
                    this.cursorTargetingCurrentItem = true;
                }
                speak(wordAroundPos9.length() > 0 ? wordAroundPos9 : "Chưa có từ nào", true);
                return;
            }
            if (MainActivity.ACT_READ_LINE.equals(str)) {
                DocumentSnapshot readDocumentSnapshot13 = readDocumentSnapshot(currentInputConnection);
                String lineAtPos = getLineAtPos(readDocumentSnapshot13.text, readDocumentSnapshot13.cursor);
                speak(lineAtPos.length() > 0 ? lineAtPos : "Dòng trống", true);
                return;
            }
            if (MainActivity.ACT_SPEAK_TEXT.equals(str)) {
                String trim4 = readDocumentSnapshot(currentInputConnection).text.trim();
                speak(trim4.length() > 0 ? trim4 : "Ô nhập liệu đang trống", true);
                return;
            }
            if (MainActivity.ACT_SPEAK_STATS.equals(str)) {
                String str2 = readDocumentSnapshot(currentInputConnection).text;
                int length2 = str2.length();
                String trim5 = str2.trim();
                speak(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append("Thống kê: ").append(length2).toString()).append(" ký tự, ").toString()).append(trim5.length() == 0 ? 0 : trim5.split("\\s+").length).toString()).append(" từ, ").toString()).append(str2.length() == 0 ? 0 : str2.split("\n", -1).length).toString()).append(" dòng.").toString(), true);
                return;
            }
            if (MainActivity.ACT_SET_MARK.equals(str)) {
                this.markPos = readDocumentSnapshot(currentInputConnection).cursor;
                triggerFeedback(this.imeCanvasView, 50L, 25, 80);
                speak(new StringBuffer().append("Đã cắm mốc chọn văn bản tại vị trí ").append(this.markPos).toString(), true);
                return;
            }
            if (MainActivity.ACT_CYCLE_SELECTION_MENU.equals(str)) {
                this.currentSelectionMenuIndex = (this.currentSelectionMenuIndex + 1) % this.selectionMenuOptions.length;
                String str3 = this.selectionMenuOptions[this.currentSelectionMenuIndex];
                triggerFeedback(this.imeCanvasView, 25L, 24, 45);
                speak(new StringBuffer().append("Menu: ").append(str3).toString(), true);
                return;
            }
            if (MainActivity.ACT_EXEC_SELECTION_MENU.equals(str)) {
                executeSelectionMenuItemOnIc(currentInputConnection, this.currentSelectionMenuIndex);
                return;
            }
            if (MainActivity.ACT_TOGGLE_PRIVACY.equals(str)) {
                this.privacyScreenActive = !this.privacyScreenActive;
                savePhoneOptionsFromIme();
                if (this.imeCanvasView != null) {
                    this.imeCanvasView.invalidate();
                }
                speak(this.privacyScreenActive ? "Đã bật ẩn màn hình" : "Đã tắt ẩn màn hình", true);
                return;
            }
            if (MainActivity.ACT_CYCLE_FEEDBACK.equals(str)) {
                int i10 = this.feedbackMode;
                this.feedbackMode = ((((i10 >> 1) & 1) ^ 1) << 1) | (((i10 & 1) ^ ((i10 >> 1) & 1)) ^ 1);
                savePhoneOptionsFromIme();
                speak(new StringBuffer().append("Phản hồi ").append(new String[]{"Âm thanh và rung", "Chỉ rung", "Chỉ âm thanh", "Tắt phản hồi"}[this.feedbackMode]).toString(), true);
                return;
            }
            if (handleMeridianTextAction(currentInputConnection, str)) {
                return;
            }
            if (MainActivity.ACT_CYCLE_ECHO.equals(str)) {
                this.echoMode = BrailleKeyboardEchoSettings.cycle(this);
                String label;
                if (this.echoMode == TextEventFilter.PREF_ECHO_CHARACTERS) {
                    label = "Ký tự";
                } else if (this.echoMode == TextEventFilter.PREF_ECHO_WORDS) {
                    label = "Từ";
                } else if (this.echoMode == TextEventFilter.PREF_ECHO_NONE) {
                    label = "Không đọc";
                } else if (BrailleKeyboardEchoSettings.isTypingSilent(this.echoMode)) {
                    label = "Gõ im lặng";
                } else {
                    label = "Từ và ký tự";
                }
                speak("Đọc khi gõ: " + label, true);
                return;
            }
            if (MainActivity.ACT_START_CALIBRATION.equals(str)) {
                if (this.imeCanvasView != null) {
                    this.imeCanvasView.startTwoTouchCalibration();
                    return;
                }
                return;
            }
            if (MainActivity.ACT_TOGGLE_SPEAK_PASSWORD.equals(str)) {
                this.speakPasswordChars = !this.speakPasswordChars;
                savePhoneOptionsFromIme();
                speak(this.speakPasswordChars ? "Đã bật đọc mật khẩu" : "Đã tắt đọc mật khẩu", true);
                return;
            }
            if (MainActivity.ACT_TOGGLE_AUTO_CAPITALIZE.equals(str)) {
                this.autoCapitalize = !this.autoCapitalize;
                savePhoneOptionsFromIme();
                speak(this.autoCapitalize ? "Đã bật viết hoa đầu câu" : "Đã tắt viết hoa đầu câu", true);
            } else if (MainActivity.ACT_TOGGLE_CAPITALIZE_LINE.equals(str)) {
                this.capitalizeLine = !this.capitalizeLine;
                savePhoneOptionsFromIme();
                speak(this.capitalizeLine ? "Đã bật viết hoa đầu dòng" : "Đã tắt viết hoa đầu dòng", true);
            } else if (MainActivity.ACT_TOGGLE_EMOJI.equals(str)) {
                toggleEmojiMode();
            } else if (MainActivity.ACT_EXIT_KEYBOARD.equals(str)) {
                triggerFeedback(this.imeCanvasView, 50L, 28, 90);
                requestHideSelf(0);
            }
        }
    }

    private void executeSelectionMenuItemOnIc(InputConnection inputConnection, int i) {
        int i2;
        int length;
        CharSequence coerceToText;
        DocumentSnapshot readDocumentSnapshot = readDocumentSnapshot(inputConnection);
        if (this.markPos >= 0) {
            i2 = Math.min(this.markPos, readDocumentSnapshot.cursor);
        } else {
            i2 = 0;
        }
        int i3 = i2;
        if (this.markPos >= 0) {
            length = Math.max(this.markPos, readDocumentSnapshot.cursor);
        } else {
            length = readDocumentSnapshot.text.length();
        }
        int i4 = length;
        int max = Math.max(0, Math.min(i3, readDocumentSnapshot.text.length()));
        int max2 = Math.max(0, Math.min(i4, readDocumentSnapshot.text.length()));
        ClipboardManager clipboardManager = (ClipboardManager) getSystemService("clipboard");
        switch (i) {
            case 0:
                String substring = readDocumentSnapshot.text.substring(max, max2);
                speak(substring.length() > 0 ? new StringBuffer().append("Vùng chọn: ").append(substring).toString() : "Chưa có văn bản trong vùng chọn", true);
                break;
            case 1:
                String substring2 = readDocumentSnapshot.text.substring(max, max2);
                if (substring2.length() > 0 && clipboardManager != null) {
                    clipboardManager.setPrimaryClip(ClipData.newPlainText("BrailleText", substring2));
                    speak(new StringBuffer().append("Đã sao chép: ").append(substring2).toString(), true);
                    break;
                } else {
                    speak("Không có nội dung để sao chép", true);
                }
                break;
            case 2:
                String substring3 = readDocumentSnapshot.text.substring(max, max2);
                if (substring3.length() > 0 && clipboardManager != null) {
                    clipboardManager.setPrimaryClip(ClipData.newPlainText("BrailleText", substring3));
                    inputConnection.beginBatchEdit();
                    inputConnection.setSelection(max, max2);
                    inputConnection.commitText("", 1);
                    inputConnection.endBatchEdit();
                    this.markPos = -1;
                    this.cursorTargetingCurrentItem = false;
                    speak(new StringBuffer().append("Đã cắt: ").append(substring3).toString(), true);
                    break;
                } else {
                    speak("Không có nội dung để cắt", true);
                }
                break;
            case 3:
                if (clipboardManager != null && clipboardManager.hasPrimaryClip() && clipboardManager.getPrimaryClip().getItemCount() > 0 && (coerceToText = clipboardManager.getPrimaryClip().getItemAt(0).coerceToText(this)) != null && coerceToText.length() > 0) {
                    commitTextSafely(inputConnection, coerceToText.toString());
                    speak(new StringBuffer().append("Đã dán: ").append((Object) coerceToText).toString(), true);
                    break;
                } else {
                    speak("Bộ nhớ tạm đang trống", true);
                }
                break;
            case 4:
                if (max2 > max) {
                    String substring4 = readDocumentSnapshot.text.substring(max, max2);
                    inputConnection.beginBatchEdit();
                    inputConnection.setSelection(max, max2);
                    inputConnection.commitText("", 1);
                    inputConnection.endBatchEdit();
                    this.markPos = -1;
                    this.cursorTargetingCurrentItem = false;
                    speak(new StringBuffer().append("Đã xóa vùng chọn: ").append(substring4).toString(), true);
                    break;
                } else {
                    speak("Chưa chọn vùng văn bản nào", true);
                    break;
                }
            case 5:
                this.markPos = 0;
                inputConnection.setSelection(0, readDocumentSnapshot.text.length());
                speak("Đã chọn toàn bộ văn bản", true);
                break;
            case 6:
                requestHideSelf(0);
                break;
        }
    }

    private String getWordBeforeCursor(InputConnection inputConnection) {
        if (inputConnection == null) {
            return "";
        }
        CharSequence textBeforeCursor = inputConnection.getTextBeforeCursor(48, 0);
        if (textBeforeCursor == null || textBeforeCursor.length() == 0) {
            return "";
        }
        String charSequence = textBeforeCursor.toString();
        int length = charSequence.length();
        while (length > 0 && charSequence.charAt(length - 1) == ' ') {
            length--;
        }
        int i = length;
        while (i > 0 && charSequence.charAt(i - 1) != ' ' && charSequence.charAt(i - 1) != '\n') {
            i--;
        }
        return charSequence.substring(i, length);
    }

    private String getWordAroundPos(String str, int i) {
        if (str == null || str.length() == 0) {
            return "";
        }
        int max = Math.max(0, Math.min(i, str.length() - 1));
        while (max < str.length() && str.charAt(max) == ' ') {
            max++;
        }
        if (max >= str.length() || str.charAt(max) == '\n') {
            max = Math.max(0, Math.min(i, str.length() - 1));
            if (str.charAt(max) == ' ' && max > 0) {
                max--;
            }
        }
        int i2 = max;
        while (i2 > 0 && str.charAt(i2 - 1) != ' ' && str.charAt(i2 - 1) != '\n') {
            i2--;
        }
        int i3 = max;
        while (i3 < str.length() && str.charAt(i3) != ' ' && str.charAt(i3) != '\n') {
            i3++;
        }
        return str.substring(i2, i3).trim();
    }

    private int getLineStart(String str, int i) {
        int max = Math.max(0, Math.min(i, str.length()));
        while (max > 0 && str.charAt(max - 1) != '\n') {
            max--;
        }
        return max;
    }

    private int getLineEnd(String str, int i) {
        int max = Math.max(0, Math.min(i, str.length()));
        while (max < str.length() && str.charAt(max) != '\n') {
            max++;
        }
        return max;
    }

    private String getLineAtPos(String str, int i) {
        return str.substring(getLineStart(str, i), getLineEnd(str, i));
    }

    private class BrailleImeCanvasView extends View {
        private static final int CAL_NONE = 0;
        private static final int CAL_STEP_123 = 1;
        private static final int CAL_STEP_456 = 2;
        private final Paint activeDotPaint;
        private final Map<Integer, FingerTrace> activeFingers;
        private final Paint borderPaint;
        private final Paint bottomHalfPaint;
        private boolean calCountErrorSpoken;
        private boolean calHoldLocked;
        private boolean calibrationAutoStart;
        private int calibrationFirstGroup;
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
        private String simultaneousSwipeKey;
        private final Paint subPaint;
        private boolean swipeDetected;
        private final BrailleKeyboardService this$0;
        private final Paint titlePaint;
        private final Paint topHalfPaint;

        private void abortCalibrationHoldForTyping() {
            this.calibrationStep = CAL_NONE;
            this.calHoldLocked = false;
            this.calCountErrorSpoken = false;
            this.calibrationAutoStart = false;
            this.calibrationFirstGroup = CAL_NONE;
            this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
            clearActiveDotIndicators();
            invalidate();
        }

        private void announceNextDot(int i) {
            this.this$0.announceDotLocator("Đặt một ngón rồi nhấc ở vị trí chấm " + i);
        }

        private void cancelCalibrationAndAnnounce() {
            cancelCalibration();
            this.this$0.speak("Đã hủy hiệu chuẩn do chạm sai nhóm chấm hoặc nhả tay quá sớm.", true);
        }

        private void clearActiveDotIndicators() {
            boolean[] zArr = this.this$0.pendingChordDots;
            for (int i = CAL_NONE; i < zArr.length; i += CAL_STEP_123) {
                zArr[i] = false;
            }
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

        private void handleCalibrationFingerRelease() {
            if (!this.calHoldLocked) {
                if (this.calibrationStep != CAL_STEP_123 || !this.calibrationAutoStart) {
                    cancelCalibrationAndAnnounce();
                    return;
                } else {
                    abortCalibrationHoldForTyping();
                    handleTypingFingerRelease();
                    return;
                }
            }
            this.calHoldLocked = false;
            this.calibrationAutoStart = false;
            int i = this.calibrationStep;
            if (i == CAL_STEP_123) {
                this.calibrationStep = CAL_STEP_456;
                this.this$0.speak(this.calibrationFirstGroup == CAL_STEP_123 ? "Bước 2: đặt 3 ngón tay chấm 4, 5, 6 và giữ 1,5 giây." : "Bước 2: đặt 3 ngón tay chấm 1, 2, 3 và giữ 1,5 giây.", false);
                invalidate();
            } else {
                if (i != CAL_STEP_456) {
                    cancelCalibrationAndAnnounce();
                    return;
                }
                this.calibrationStep = CAL_NONE;
                this.calibrationFirstGroup = CAL_NONE;
                this.this$0.useCalibratedPoints = true;
                this.this$0.savePhoneOptionsFromIme();
                this.this$0.speak("Đã hoàn tất hiệu chuẩn 6 ngón tay.", false);
                invalidate();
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
                        BrailleKeyboardService.this.announceDotLocator(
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
                        BrailleKeyboardService.this.announceDotLocator("Đã lưu tám chấm. Có thể gõ.");
                    } else {
                        float w = (float) getWidth();
                        float h = (float) getHeight();
                        for (int i = 1; i <= 6; i++) {
                            this.orderedX[i] *= w;
                            this.orderedY[i] *= h;
                        }
                        BrailleKeyboardService.this.saveOrderedCalibration(this.orderedX, this.orderedY);
                        invalidate();
                        BrailleKeyboardService.this.announceDotLocator("Đã lưu sáu chấm. Có thể gõ.");
                    }
                    return true;
                }
                this.orderedDot = dot + 1;
                announceNextDot(this.orderedDot);
                return true;
            }
            return true;
        }

        private boolean isCalibrationStartCandidate() {
            if (!this.commandTouch && this.calibrationStep == 0 && this.activeFingers.size() == 3) {
                return matchesCalibrationDots(CAL_STEP_123, true) || matchesCalibrationDots(4, true);
            }
            return false;
        }

        private boolean isCalibrationTouchValid() {
            int i;
            int i2 = this.calibrationStep;
            if (i2 != CAL_STEP_123) {
                if (i2 != CAL_STEP_456) {
                    return false;
                }
                int i3 = this.calibrationFirstGroup;
                if (i3 == CAL_STEP_123) {
                    i = 4;
                } else {
                    if (i3 != 4) {
                        return false;
                    }
                    i = CAL_STEP_123;
                }
                return matchesCalibrationDots(i, false);
            }
            int i4 = this.calibrationFirstGroup;
            if (i4 == 0) {
                Iterator<FingerTrace> it = this.activeFingers.values().iterator();
                if (!it.hasNext()) {
                    return false;
                }
                int i5 = it.next().startDot;
                if (i5 >= CAL_STEP_123 && i5 <= 3) {
                    i4 = CAL_STEP_123;
                } else {
                    if (i5 < 4 || i5 > 6) {
                        return false;
                    }
                    i4 = 4;
                }
                this.calibrationFirstGroup = i4;
            }
            return matchesCalibrationDots(i4, false);
        }

        private int mapOrderedIndex(int i) {
            return this.orderedLimit != 8 ? applyStyleMapping(i) : i;
        }

        private boolean matchesCalibrationDots(int i, boolean z) {
            int size = this.activeFingers.size();
            if (size <= 0 || size > 3) {
                return false;
            }
            if (z && size != 3) {
                return false;
            }
            Iterator<FingerTrace> it = this.activeFingers.values().iterator();
            int i2 = CAL_NONE;
            while (it.hasNext()) {
                int i3 = it.next().startDot;
                if (i3 < i || i3 > i + CAL_STEP_456) {
                    return false;
                }
                int i4 = CAL_STEP_123 << (i3 - i);
                if ((i2 & i4) != 0) {
                    return false;
                }
                i2 |= i4;
            }
            return !z || i2 == 7;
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
                BrailleKeyboardService brailleKeyboardService = this.this$0;
                if (brailleKeyboardService.executeExtraSwipe(str)) {
                    return true;
                }
                brailleKeyboardService.cancelPendingDots();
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
            boolean isEnabled = DotLocatorSettings.isEnabled(getContext());
            this.locatorLastDot = CAL_NONE;
            this.locatorPhase = isEnabled ? 1 : 0;
            return isEnabled;
        }

        public void cancelCalibration() {
            if (this.calibrationStep != 0) {
                this.calibrationStep = CAL_NONE;
                this.calHoldLocked = false;
                this.calCountErrorSpoken = false;
                this.calibrationAutoStart = false;
                this.calibrationFirstGroup = CAL_NONE;
                this.maxPointersInChord = CAL_NONE;
                this.hoverCurrentDot = -1;
                Handler handler = this.this$0.mainHandler;
                handler.removeCallbacks(this.calibrationHoldRunnable);
                handler.removeCallbacks(this.chordTouchCommitRunnable);
                handler.removeCallbacks(this.exploreHoldRunnable);
                this.activeFingers.clear();
                this.gestureFingers.clear();
                this.swipeDetected = false;
                this.chordCommittedOnTouch = false;
                this.dotCommittedDuringExplore = false;
                clearActiveDotIndicators();
                invalidate();
            }
        }

        public boolean shouldDelayChordForCalibration() {
            if (this.calibrationStep != 0) {
                return false;
            }
            if (isCalibrationStartCandidate()) {
                return true;
            }
            if (this.activeFingers.size() != CAL_STEP_456) {
                return false;
            }
            if (matchesCalibrationDots(CAL_STEP_123, false)) {
                return true;
            }
            return matchesCalibrationDots(4, false);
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

        public BrailleImeCanvasView(BrailleKeyboardService brailleKeyboardService, Context context) {
            super(context);
            this.this$0 = brailleKeyboardService;
            this.calibrationStep = CAL_NONE;
            this.calHoldLocked = false;
            this.calibrationAutoStart = false;
            this.calibrationFirstGroup = CAL_NONE;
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
                    if ((BrailleImeCanvasView.this.calibrationStep == BrailleImeCanvasView.CAL_NONE && !BrailleImeCanvasView.this.shouldDelayChordForCalibration()) || BrailleImeCanvasView.this.activeFingers.isEmpty() || BrailleImeCanvasView.this.calHoldLocked) {
                        return;
                    }
                    BrailleImeCanvasView.this.confirmCalibrationStepHold();
                }
            };
            this.exploreHoldRunnable = new Runnable() {


                @Override // java.lang.Runnable
                public void run() {
                    if (!BrailleImeCanvasView.this.commandTouch && BrailleImeCanvasView.this.calibrationStep == BrailleImeCanvasView.CAL_NONE && !BrailleImeCanvasView.this.swipeDetected && BrailleImeCanvasView.this.hoverCurrentDot >= BrailleImeCanvasView.CAL_STEP_123 && BrailleImeCanvasView.this.hoverCurrentDot <= 6) {
                        BrailleImeCanvasView.this.dotCommittedDuringExplore = true;
                        BrailleImeCanvasView.this.this$0.addDotToPendingChord(BrailleImeCanvasView.this.hoverCurrentDot, BrailleImeCanvasView.this);
                    }
                }
            };
            this.chordTouchCommitRunnable = new Runnable() {


                @Override // java.lang.Runnable
                public void run() {
                    if (!BrailleImeCanvasView.this.commandTouch && BrailleImeCanvasView.this.calibrationStep == BrailleImeCanvasView.CAL_NONE && !BrailleImeCanvasView.this.swipeDetected && !BrailleImeCanvasView.this.chordCommittedOnTouch && BrailleImeCanvasView.this.activeFingers.size() >= BrailleImeCanvasView.CAL_STEP_456 && !HoldSwipeSettings.isEnabled(BrailleImeCanvasView.this.getContext()) && !BrailleImeCanvasView.this.shouldDelayChordForCalibration()) {
                        for (FingerTrace fingerTrace : BrailleImeCanvasView.this.activeFingers.values()) {
                            if (fingerTrace.startDot >= BrailleImeCanvasView.CAL_STEP_123 && fingerTrace.startDot <= 6) {
                                BrailleImeCanvasView.this.this$0.pendingChordDots[fingerTrace.startDot] = true;
                            }
                        }
                        BrailleImeCanvasView.this.chordCommittedOnTouch = true;
                        BrailleImeCanvasView.this.this$0.mainHandler.removeCallbacks(BrailleImeCanvasView.this.exploreHoldRunnable);
                        BrailleImeCanvasView.this.this$0.commitPendingDotsNow();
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
            this.calibrationFirstGroup = CAL_NONE;
            this.calHoldLocked = false;
            this.calCountErrorSpoken = false;
            this.calibrationAutoStart = false;
            clearActiveDotIndicators();
            this.activeFingers.clear();
            this.gestureFingers.clear();
            this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
            this.this$0.triggerFeedback(this, 60L, 28, 120);
            this.this$0.speak("Hiệu chuẩn 6 ngón: giữ nhóm 3 chấm 1, 2, 3 hoặc 4, 5, 6 trong khoảng 3 giây; nhấc tay khi được báo, rồi giữ nhóm còn lại trong 1,5 giây.", true);
            invalidate();
        }

                public void confirmCalibrationStepHold() {
            if (this.calibrationStep == 0) {
                if (!isCalibrationStartCandidate()) {
                    return;
                }
                if (matchesCalibrationDots(CAL_STEP_123, true)) {
                    this.calibrationFirstGroup = CAL_STEP_123;
                } else if (!matchesCalibrationDots(4, true)) {
                    return;
                } else {
                    this.calibrationFirstGroup = 4;
                }
                this.calibrationStep = CAL_STEP_123;
            }
            ArrayList arrayList = new ArrayList(this.activeFingers.values());
            if (arrayList.isEmpty()) {
                return;
            }
            if (arrayList.size() != 3) {
                cancelCalibrationAndAnnounce();
                return;
            }
            if (!isCalibrationTouchValid()) {
                cancelCalibrationAndAnnounce();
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
            int i2 = this.calibrationFirstGroup;
            if (this.calibrationStep != CAL_STEP_123) {
                i2 = i2 == CAL_STEP_123 ? 4 : CAL_STEP_123;
            }
            int i3 = i2;
            for (int i4 = CAL_NONE; i4 < 3; i4 += CAL_STEP_123) {
                FingerTrace fingerTrace2 = (FingerTrace) arrayList.get(Math.min(i4, arrayList.size() - 1));
                this.this$0.calDotX[i3 + i4] = fingerTrace2.currentX;
                this.this$0.calDotY[i3 + i4] = fingerTrace2.currentY;
            }
            this.this$0.triggerFeedback(this, 140L, 41, 190);
            if (i3 == CAL_STEP_123) {
                this.this$0.speak("Đã ghi nhận chấm 1, 2, 3. Hãy nhấc tay lên.", true);
            } else {
                this.this$0.speak("Đã ghi nhận chấm 4, 5, 6, hãy nhấc tay lên", true);
            }
            invalidate();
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
                    if (this.calibrationStep != 0 && !isCalibrationTouchValid()) {
                        cancelCalibrationAndAnnounce();
                        break;
                    } else {
                        this.hoverCurrentDot = createTrace.startDot;
                        this.this$0.mainHandler.removeCallbacks(this.this$0.singleFingerCommitRunnable);
                        if (this.calibrationStep != CAL_NONE) {
                            this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                            this.this$0.mainHandler.postDelayed(this.calibrationHoldRunnable, this.calibrationStep == CAL_STEP_123 ? 2000L : BrailleKeyboardService.CALIBRATION_HOLD_MS);
                        } else {
                            this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                            this.this$0.mainHandler.postDelayed(this.exploreHoldRunnable, BrailleKeyboardService.EXPLORE_HOLD_DOT_MS);
                        }
                    }
                    break;
                case CAL_STEP_123 /* 1 */:
                case 3:
                    this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                    this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                    if (actionMasked == 3) {
                        this.this$0.cancelPendingDots();
                        cancelCalibration();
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
                        this.this$0.mainHandler.postDelayed(this.exploreHoldRunnable, BrailleKeyboardService.EXPLORE_HOLD_DOT_MS);
                    }
                    break;
                case 5:
                    if (this.calibrationStep == 0) {
                        this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                    }
                    FingerTrace createTrace2 = createTrace(motionEvent, actionIndex);
                    this.activeFingers.put(new Integer(createTrace2.pointerId), createTrace2);
                    this.gestureFingers.add(createTrace2);
                    if (this.activeFingers.size() > this.maxPointersInChord) {
                        this.maxPointersInChord = this.activeFingers.size();
                    }
                    if (this.calibrationStep != 0 && !isCalibrationTouchValid()) {
                        if (!this.calibrationAutoStart || this.calHoldLocked) {
                            cancelCalibrationAndAnnounce();
                            break;
                        } else {
                            abortCalibrationHoldForTyping();
                        }
                    }
                    this.this$0.mainHandler.removeCallbacks(this.exploreHoldRunnable);
                    if (this.calibrationStep != CAL_NONE) {
                        this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                        this.this$0.mainHandler.postDelayed(this.calibrationHoldRunnable, this.calibrationStep == CAL_STEP_123 ? 2000L : BrailleKeyboardService.CALIBRATION_HOLD_MS);
                    } else {
                        if (isCalibrationStartCandidate()) {
                            this.this$0.mainHandler.removeCallbacks(this.calibrationHoldRunnable);
                            this.this$0.mainHandler.postDelayed(this.calibrationHoldRunnable, 2000L);
                        }
                        if (this.chordCommittedOnTouch) {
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
                    }
                    break;
                case 6:
                    int i2 = this.calibrationStep;
                    if (i2 != 0 && !this.calHoldLocked) {
                        if (i2 != CAL_STEP_123 || !this.calibrationAutoStart) {
                            cancelCalibrationAndAnnounce();
                            break;
                        } else {
                            abortCalibrationHoldForTyping();
                        }
                    }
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

    @Override // android.inputmethodservice.InputMethodService, android.inputmethodservice.AbstractInputMethodService, android.app.Service
    public void onDestroy() {
        cancelInsertionQueue();
        BrailleImeCanvasView brailleImeCanvasView = this.imeCanvasView;
        if (brailleImeCanvasView != null) {
            brailleImeCanvasView.cancelCalibration();
        }
        notifyKeyboardState(false);
        this.mainHandler.removeCallbacks(this.singleFingerCommitRunnable);
        if (activeService == this) {
            activeService = null;
        }
        if (this.toneGenerator != null) {
            try {
                this.toneGenerator.release();
            } catch (Throwable th2) {
            }
        }
        releaseSlot(this.typingSlot);
        releaseSlot(this.capitalSlot);
        releaseSlot(this.spaceSlot);
        super.onDestroy();
    }
}
