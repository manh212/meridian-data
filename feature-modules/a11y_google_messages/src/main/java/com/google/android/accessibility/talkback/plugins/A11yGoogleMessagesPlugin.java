/*
 * Copyright 2026 Meridian contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

package com.google.android.accessibility.talkback.plugins;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.google.android.accessibility.utils.AppAccessibilityPlugin;
import com.google.android.accessibility.utils.Role;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dynamic accessibility plugin for Google Messages ({@code com.google.android.apps.messaging}).
 *
 * <ul>
 *   <li>Cleans conversation-list row descriptions (formatted sender name, OTP/SMS Retriever hash
 *       cleanup, shortened URLs, concise timestamp).
 *   <li>Cleans in-conversation message bubbles (removes redundant "&lt;Sender&gt; đã nói  ",
 *       trailing " .", and "Không được mã hoá hai đầu", cleans OTP hashes &amp; long URLs).
 *   <li>Exposes direct Meridian Actions-menu commands via long-press + menu polling:
 *       <ul>
 *         <li>Conversation list: Sao chép mã OTP (if present), Ghim lên đầu danh sách, Tạm hoãn
 *             thông báo, Lưu trữ, Chuyển vào thùng rác.
 *         <li>Inside conversation: Sao chép mã OTP (if present), Chuyển tiếp, Sao chép, Gắn sao,
 *             Xoá, Chọn thêm, Thông tin.
 *       </ul>
 *   <li>Redirects initial focus on the long-press message action popup straight to the first menu
 *       item instead of the fullscreen dismiss backdrop, and assigns proper {@code ROLE_BUTTON}
 *       roles to action items and floating jump buttons.
 * </ul>
 */
public final class A11yGoogleMessagesPlugin implements AppAccessibilityPlugin {

  public static final String PACKAGE_NAME = "com.google.android.apps.messaging";
  private static final String ID_PREFIX = PACKAGE_NAME + ":id/";

  private static final String ID_SWIPEABLE_CONTAINER = ID_PREFIX + "swipeableContainer";
  private static final String ID_CONVERSATION_NAME = ID_PREFIX + "conversation_name";
  private static final String ID_CONVERSATION_SNIPPET = ID_PREFIX + "conversation_snippet";
  private static final String ID_CONVERSATION_TIMESTAMP = ID_PREFIX + "conversation_timestamp";
  private static final String ID_ACTION_MODE_BAR = ID_PREFIX + "action_mode_bar";
  private static final String ID_ACTION_BAR_TITLE = ID_PREFIX + "action_bar_title";
  private static final String ID_ACTION_PIN = ID_PREFIX + "action_pin_to_top";
  private static final String ID_ACTION_SNOOZE = ID_PREFIX + "action_snooze";
  private static final String ID_ACTION_ARCHIVE = ID_PREFIX + "action_archive";
  private static final String ID_ACTION_DELETE = ID_PREFIX + "action_delete";
  private static final String ID_SELECTED_ACCOUNT_DISC = ID_PREFIX + "selected_account_disc";
  private static final String ID_GO_TO_TOP_VIEW = ID_PREFIX + "go_to_top_inflated_view";
  private static final String ID_GO_TO_TOP_BTN = ID_PREFIX + "go_to_top_button";

  // Compose testTag resource IDs inside ConversationScreenUi
  private static final String TAG_MESSAGE_BUBBLE_CONTEXT = "message_bubble_context";
  private static final String TAG_MESSAGE_TEXT = "message_text";
  private static final String TAG_TEXT_SEPARATOR = "text_separator";
  private static final String TAG_SCROLL_TO_BOTTOM = "scroll_to_bottom";
  private static final String TAG_TOP_APP_BAR_TITLE_ROW = "top_app_bar_title_row";

  private static final int ACTION_ID_CONV_BASE = 0x5f410000;
  private static final int ACTION_ID_MSG_BASE = 0x5f420000;
  private static final int ACTION_ID_COPY_OTP = 0x5f430001;

  private static final long INITIAL_POLL_DELAY_MS = 180L;
  private static final long POLL_INTERVAL_MS = 120L;
  private static final int MAX_POLL_ATTEMPTS = 15;
  private static final int MAX_SCAN_NODES = 600;

  private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]{2,}");
  private static final Pattern URL_PATTERN =
      Pattern.compile("https?://(?:www\\.)?([^/\\s?#]+)(?:[^\\s]*)", Pattern.CASE_INSENSITIVE);
  private static final Pattern SMS_HASH_FOOTER =
      Pattern.compile("(?:\\s|\\n)+([A-Za-z0-9+/=_-]{11})\\s*$");
  private static final Pattern WEB_OTP_FOOTER =
      Pattern.compile("(?:\\s|\\n)+@[A-Za-z0-9.-]+\\s+#(\\d{4,8})\\s*$");
  private static final Pattern OTP_KEYWORD =
      Pattern.compile(
          "(?i)(?:<#>|\\botp\\b|smart\\s*otp|mã\\s*xác|ma\\s*xac|xác\\s*thực|xac\\s*thuc"
              + "|xác\\s*nhận|xac\\s*nhan|mã\\s*kích\\s*hoạt|mã\\s*bảo\\s*mật|ma\\s*bao\\s*mat"
              + "|mã\\s*đăng\\s*nhập|ma\\s*dang\\s*nhap|mã\\s*giao\\s*dịch|ma\\s*giao\\s*dich"
              + "|verification|verify|passcode|security\\s*code|confirmation\\s*code)");
  private static final Pattern OTP_LABELED_CODE =
      Pattern.compile(
          "(?i)(?:otp|code|mã(?:\\s+(?:xác\\s*(?:thực|nhận)|bảo\\s*mật|đăng\\s*nhập|giao\\s*dịch|kích\\s*hoạt))?|ma(?:\\s+(?:xac\\s*(?:thuc|nhan)|bao\\s*mat|dang\\s*nhap|giao\\s*dich))?)"
              + "(?:\\s*(?:là|la|is|:|-|#))?\\s*[:\\-#]?\\s*(\\d{4,8})\\b");
  private static final Pattern OTP_STANDALONE_CODE = Pattern.compile("(?<![\\d./:-])(\\d{4,8})(?![\\d./:-])");
  private static final Pattern ENCRYPTION_TAIL =
      Pattern.compile(
          "(?i)(?:\\s*\\.?\\s*,?\\s*(?:không được mã ho[áa] hai đầu|not end-to-end encrypted))+\\s*$");
  private static final Pattern TRAILING_SPACED_DOT = Pattern.compile("\\s+\\.\\s*$");
  private static final Pattern SAID_PREFIX_VI = Pattern.compile("^(.+?)\\s+đã nói\\s+");
  private static final Pattern SAID_PREFIX_EN = Pattern.compile("^(.+?)\\s+said\\s+", Pattern.CASE_INSENSITIVE);
  private static final Pattern DIGITS_ONLY = Pattern.compile("^\\d+$");

  private static final class MenuActionSpec {
    final String displayLabel;
    final String targetViewId;
    final String[] matchLabels;

    MenuActionSpec(String displayLabel, String targetViewId, String[] matchLabels) {
      this.displayLabel = displayLabel;
      this.targetViewId = targetViewId;
      this.matchLabels = matchLabels;
    }
  }

  private static final MenuActionSpec[] CONVERSATION_ACTIONS = {
    new MenuActionSpec(
        "Ghim lên đầu danh sách",
        ID_ACTION_PIN,
        new String[] {"Ghim lên đầu danh sách", "Bỏ ghim", "Ghim", "Pin to top", "Pin", "Unpin"}),
    new MenuActionSpec(
        "Tạm hoãn thông báo",
        ID_ACTION_SNOOZE,
        new String[] {"Tạm hoãn thông báo", "Bỏ tạm hoãn", "Snooze", "Unsnooze"}),
    new MenuActionSpec(
        "Lưu trữ",
        ID_ACTION_ARCHIVE,
        new String[] {"Lưu trữ", "Bỏ lưu trữ", "Archive", "Unarchive"}),
    new MenuActionSpec(
        "Chuyển vào thùng rác",
        ID_ACTION_DELETE,
        new String[] {"Chuyển vào thùng rác", "Xoá", "Xóa", "Move to trash", "Delete"}),
  };

  private static final MenuActionSpec[] MESSAGE_ACTIONS = {
    new MenuActionSpec("Chuyển tiếp", null, new String[] {"Chuyển tiếp", "Forward"}),
    new MenuActionSpec("Sao chép", null, new String[] {"Sao chép", "Copy"}),
    new MenuActionSpec("Gắn sao", null, new String[] {"Gắn sao", "Bỏ gắn sao", "Star", "Unstar"}),
    new MenuActionSpec("Xoá", null, new String[] {"Xoá", "Xóa", "Delete"}),
    new MenuActionSpec("Chọn thêm", null, new String[] {"Chọn thêm", "Select more"}),
    new MenuActionSpec("Thông tin", null, new String[] {"Thông tin", "View details", "Details"}),
  };

  private final Handler handler = new Handler(Looper.getMainLooper());
  private Runnable pendingPoll;

  @Override
  public String pluginId() {
    return "a11y_google_messages";
  }

  @Override
  public Set<String> targetPackages() {
    return Collections.singleton(PACKAGE_NAME);
  }

  @Override
  public CharSequence filterContentDescription(
      AccessibilityNodeInfoCompat node, CharSequence contentDescription) {
    if (node == null) {
      return contentDescription;
    }
    String id = safeViewId(node);

    // 1. Conversation list row (swipeableContainer)
    if (ID_SWIPEABLE_CONTAINER.equals(id)) {
      String formatted = buildCleanConversationRowDescription(node);
      if (!TextUtils.isEmpty(formatted)) {
        return formatted;
      }
      if (!TextUtils.isEmpty(contentDescription)) {
        return cleanGenericMessageDescription(contentDescription.toString(), null);
      }
      return contentDescription;
    }

    // 2. Account switcher avatar button (selected_account_disc)
    if (ID_SELECTED_ACCOUNT_DISC.equals(id) && !TextUtils.isEmpty(contentDescription)) {
      return shortenAccountDescription(contentDescription.toString());
    }

    // 3. In-conversation message bubble text (message_text inside message_bubble_context)
    if (!TextUtils.isEmpty(contentDescription)
        && (isMessageTextInBubble(node) || isClickableMessageBubble(node))) {
      String convTitle = findCurrentConversationTitle(node);
      return cleanGenericMessageDescription(contentDescription.toString(), convTitle);
    }

    return contentDescription;
  }

  @Override
  public CharSequence filterText(AccessibilityNodeInfoCompat node, CharSequence text) {
    if (node == null || TextUtils.isEmpty(text)) {
      return text;
    }
    String id = safeViewId(node);
    String raw = text.toString();

    // Selection count title in action_mode_bar: "1" -> "Đã chọn 1"
    if (ID_ACTION_BAR_TITLE.equals(id) && DIGITS_ONLY.matcher(raw.trim()).matches()) {
      return "Đã chọn " + raw.trim();
    }

    // Time separator in conversation ("Chủ Nhật, 16 thg 8 • 20:07" -> "Chủ Nhật, 16 thg 8, 20:07")
    if (matchesIdSuffix(id, TAG_MESSAGE_TEXT) && hasAncestorWithTag(node, TAG_TEXT_SEPARATOR)) {
      if (raw.contains("•")) {
        return raw.replace(" • ", ", ").replace("•", ", ");
      }
    }

    return text;
  }

  @Override
  public Integer getRoleOverride(AccessibilityNodeInfoCompat node) {
    if (node == null) {
      return null;
    }
    String id = safeViewId(node);
    if (ID_SELECTED_ACCOUNT_DISC.equals(id)
        || ID_GO_TO_TOP_VIEW.equals(id)
        || ID_GO_TO_TOP_BTN.equals(id)) {
      return Role.ROLE_BUTTON;
    }
    if (node.isClickable()) {
      if (hasAncestorWithTag(node, TAG_SCROLL_TO_BOTTOM)) {
        return Role.ROLE_BUTTON;
      }
      if (isLongPressMessageMenuItem(node)) {
        return Role.ROLE_BUTTON;
      }
    }
    return null;
  }

  @Override
  public AccessibilityNodeInfoCompat preferInitialFocus(
      AccessibilityNodeInfoCompat candidate, AccessibilityNodeInfoCompat root) {
    if (root == null) {
      return candidate;
    }
    // When the long-press message action popup opens, jump straight into the first menu item
    // inside its ScrollView instead of focusing the fullscreen dismiss backdrop.
    if (candidate == null || isLongPressMenuBackdrop(candidate)) {
      AccessibilityNodeInfoCompat firstItem = findFirstLongPressMenuItem(root);
      if (firstItem != null) {
        return firstItem;
      }
    }
    return candidate;
  }

  @Override
  public List<ActionItem> getActionsForNode(Context context, AccessibilityNodeInfoCompat node) {
    if (node == null) {
      return Collections.emptyList();
    }
    List<ActionItem> items = new ArrayList<>();

    // Case A: Conversation list row (swipeableContainer)
    AccessibilityNodeInfoCompat convRow = findConversationRow(node);
    if (convRow != null) {
      String snippet = findChildTextById(convRow, ID_CONVERSATION_SNIPPET);
      String otp = extractOtpCode(snippet);
      if (!TextUtils.isEmpty(otp)) {
        final String otpCode = otp;
        items.add(
            new ActionItem(
                ACTION_ID_COPY_OTP,
                "Sao chép mã OTP " + otpCode,
                (ctx, n, speech) -> copyToClipboard(ctx, "OTP", otpCode, "Đã sao chép mã OTP " + otpCode, speech)));
      }
      for (int i = 0; i < CONVERSATION_ACTIONS.length; i++) {
        final MenuActionSpec spec = CONVERSATION_ACTIONS[i];
        items.add(
            new ActionItem(
                ACTION_ID_CONV_BASE + i,
                spec.displayLabel,
                (ctx, n, speech) -> triggerConversationAction(ctx, convRow, spec, speech)));
      }
      return items;
    }

    // Case B: In-conversation message bubble
    AccessibilityNodeInfoCompat bubble = findClickableMessageBubble(node);
    if (bubble != null) {
      String rawBody = extractMessageTextFromBubble(bubble);
      String otp = extractOtpCode(rawBody);
      if (!TextUtils.isEmpty(otp)) {
        final String otpCode = otp;
        items.add(
            new ActionItem(
                ACTION_ID_COPY_OTP,
                "Sao chép mã OTP " + otpCode,
                (ctx, n, speech) -> copyToClipboard(ctx, "OTP", otpCode, "Đã sao chép mã OTP " + otpCode, speech)));
      }
      for (int i = 0; i < MESSAGE_ACTIONS.length; i++) {
        final MenuActionSpec spec = MESSAGE_ACTIONS[i];
        items.add(
            new ActionItem(
                ACTION_ID_MSG_BASE + i,
                spec.displayLabel,
                (ctx, n, speech) -> triggerMessageLongPressAction(ctx, bubble, spec, speech)));
      }
      return items;
    }

    return items;
  }

  // ---------------------------------------------------------------------------
  // Action execution: Long-press + poll menu / action_mode_bar
  // ---------------------------------------------------------------------------

  private boolean triggerConversationAction(
      Context context,
      AccessibilityNodeInfoCompat convRow,
      MenuActionSpec spec,
      SpeechSink speech) {
    cancelPendingPoll();
    AccessibilityService service = findAccessibilityService(context);

    // If selection bar is already open and this row is already selected, click directly.
    if (convRow.isSelected() && clickConversationActionBarOption(service, convRow, spec)) {
      return true;
    }

    boolean longClicked = convRow.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
    if (!longClicked) {
      if (speech != null) {
        speech.speak("Không thể mở thao tác cho cuộc trò chuyện này");
      }
      return false;
    }
    schedulePoll(
        service,
        convRow,
        spec,
        /* isConversationBar= */ true,
        speech,
        /* attempt= */ 0,
        INITIAL_POLL_DELAY_MS);
    return true;
  }

  private boolean triggerMessageLongPressAction(
      Context context,
      AccessibilityNodeInfoCompat bubble,
      MenuActionSpec spec,
      SpeechSink speech) {
    cancelPendingPoll();
    AccessibilityService service = findAccessibilityService(context);

    boolean longClicked = bubble.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
    if (!longClicked) {
      if (speech != null) {
        speech.speak("Không thể mở trình đơn thao tác tin nhắn");
      }
      return false;
    }
    schedulePoll(
        service,
        bubble,
        spec,
        /* isConversationBar= */ false,
        speech,
        /* attempt= */ 0,
        INITIAL_POLL_DELAY_MS);
    return true;
  }

  private void schedulePoll(
      AccessibilityService service,
      AccessibilityNodeInfoCompat anchorNode,
      MenuActionSpec spec,
      boolean isConversationBar,
      SpeechSink speech,
      int attempt,
      long delayMs) {
    Runnable task =
        () -> {
          pendingPoll = null;
          boolean clicked =
              isConversationBar
                  ? clickConversationActionBarOption(service, anchorNode, spec)
                  : clickMessagePopupOption(service, anchorNode, spec);
          if (clicked) {
            return;
          }
          if (attempt + 1 < MAX_POLL_ATTEMPTS) {
            schedulePoll(
                service, anchorNode, spec, isConversationBar, speech, attempt + 1, POLL_INTERVAL_MS);
          } else if (speech != null) {
            speech.speak("Không tìm thấy " + spec.displayLabel);
          }
        };
    pendingPoll = task;
    handler.postDelayed(task, delayMs);
  }

  private void cancelPendingPoll() {
    if (pendingPoll != null) {
      handler.removeCallbacks(pendingPoll);
      pendingPoll = null;
    }
  }

  private boolean clickConversationActionBarOption(
      AccessibilityService service, AccessibilityNodeInfoCompat anchorNode, MenuActionSpec spec) {
    List<AccessibilityNodeInfo> roots = collectMessagingRoots(service, anchorNode);
    for (int i = 0; i < roots.size(); i++) {
      AccessibilityNodeInfo bar = findNodeByViewId(roots.get(i), ID_ACTION_MODE_BAR);
      if (bar == null) {
        continue;
      }
      if (!TextUtils.isEmpty(spec.targetViewId)) {
        AccessibilityNodeInfo byId = findNodeByViewId(bar, spec.targetViewId);
        if (byId != null && performClickOnNodeOrParent(byId)) {
          return true;
        }
      }
      AccessibilityNodeInfo byLabel = findClickableByLabels(bar, spec.matchLabels);
      if (byLabel != null && performClickOnNodeOrParent(byLabel)) {
        return true;
      }
    }
    return false;
  }

  private boolean clickMessagePopupOption(
      AccessibilityService service, AccessibilityNodeInfoCompat anchorNode, MenuActionSpec spec) {
    List<AccessibilityNodeInfo> roots = collectMessagingRoots(service, anchorNode);
    for (int i = 0; i < roots.size(); i++) {
      AccessibilityNodeInfo popup = findLongPressPopupRootRaw(roots.get(i));
      if (popup == null) {
        continue;
      }
      AccessibilityNodeInfo match = findClickableByLabels(popup, spec.matchLabels);
      if (match != null && performClickOnNodeOrParent(match)) {
        return true;
      }
    }
    return false;
  }

  private static boolean performClickOnNodeOrParent(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo cur = node;
    for (int depth = 0; cur != null && depth < 4; depth++) {
      if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
        return true;
      }
      cur = cur.getParent();
    }
    return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
  }

  private static List<AccessibilityNodeInfo> collectMessagingRoots(
      AccessibilityService service, AccessibilityNodeInfoCompat anchorNode) {
    List<AccessibilityNodeInfo> roots = new ArrayList<>();
    if (service != null) {
      List<AccessibilityWindowInfo> windows = service.getWindows();
      if (windows != null) {
        for (int i = 0; i < windows.size(); i++) {
          AccessibilityWindowInfo win = windows.get(i);
          if (win == null) continue;
          AccessibilityNodeInfo root = win.getRoot();
          if (root != null && PACKAGE_NAME.contentEquals(root.getPackageName())) {
            roots.add(root);
          }
        }
      }
      AccessibilityNodeInfo active = service.getRootInActiveWindow();
      if (active != null
          && PACKAGE_NAME.contentEquals(active.getPackageName())
          && !roots.contains(active)) {
        roots.add(active);
      }
    }
    if (roots.isEmpty() && anchorNode != null) {
      AccessibilityNodeInfo cur = anchorNode.unwrap();
      if (cur != null) {
        while (cur.getParent() != null) {
          cur = cur.getParent();
        }
        cur.refresh();
        roots.add(cur);
      }
    }
    return roots;
  }

  private static AccessibilityService findAccessibilityService(Context context) {
    Context cur = context;
    for (int i = 0; cur != null && i < 8; i++) {
      if (cur instanceof AccessibilityService) {
        return (AccessibilityService) cur;
      }
      if (cur instanceof ContextWrapper) {
        cur = ((ContextWrapper) cur).getBaseContext();
      } else {
        break;
      }
    }
    return null;
  }

  private static AccessibilityNodeInfo findNodeByViewId(
      AccessibilityNodeInfo root, String fullViewId) {
    if (root == null || TextUtils.isEmpty(fullViewId)) {
      return null;
    }
    List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByViewId(fullViewId);
    if (found != null) {
      for (int i = 0; i < found.size(); i++) {
        AccessibilityNodeInfo n = found.get(i);
        if (n != null && n.isVisibleToUser()) {
          return n;
        }
      }
    }
    return null;
  }

  private static AccessibilityNodeInfo findLongPressPopupRootRaw(AccessibilityNodeInfo root) {
    if (root == null) return null;
    ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
    queue.add(root);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < MAX_SCAN_NODES) {
      AccessibilityNodeInfo cur = queue.poll();
      scanned++;
      if (cur == null) continue;
      if (isLongPressMenuBackdropRaw(cur)) {
        return cur;
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count && scanned + queue.size() < MAX_SCAN_NODES; i++) {
        AccessibilityNodeInfo child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static AccessibilityNodeInfo findClickableByLabels(
      AccessibilityNodeInfo root, String[] matchLabels) {
    if (root == null || matchLabels == null || matchLabels.length == 0) {
      return null;
    }
    ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
    queue.add(root);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < MAX_SCAN_NODES) {
      AccessibilityNodeInfo cur = queue.poll();
      scanned++;
      if (cur == null || !cur.isVisibleToUser()) continue;
      if (matchesAnyLabel(cur.getText(), matchLabels)
          || matchesAnyLabel(cur.getContentDescription(), matchLabels)) {
        return cur;
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count && scanned + queue.size() < MAX_SCAN_NODES; i++) {
        AccessibilityNodeInfo child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static boolean matchesAnyLabel(CharSequence candidate, String[] labels) {
    if (TextUtils.isEmpty(candidate)) return false;
    String norm = candidate.toString().trim().toLowerCase(Locale.ROOT);
    for (int i = 0; i < labels.length; i++) {
      if (norm.equals(labels[i].toLowerCase(Locale.ROOT))) {
        return true;
      }
    }
    return false;
  }

  // ---------------------------------------------------------------------------
  // Text & description formatting
  // ---------------------------------------------------------------------------

  private static String buildCleanConversationRowDescription(AccessibilityNodeInfoCompat row) {
    String name = findChildTextById(row, ID_CONVERSATION_NAME);
    String snippet = findChildTextById(row, ID_CONVERSATION_SNIPPET);
    String timestamp = findChildTextById(row, ID_CONVERSATION_TIMESTAMP);
    if (TextUtils.isEmpty(name) && TextUtils.isEmpty(snippet)) {
      return null;
    }
    StringBuilder sb = new StringBuilder();
    if (!TextUtils.isEmpty(name)) {
      sb.append(name.trim());
    }
    if (!TextUtils.isEmpty(snippet)) {
      String cleanSnippet = cleanMessageBody(snippet);
      if (!TextUtils.isEmpty(cleanSnippet)) {
        if (sb.length() > 0) sb.append(", ");
        sb.append(cleanSnippet);
      }
    }
    if (!TextUtils.isEmpty(timestamp)) {
      if (sb.length() > 0) sb.append(", ");
      sb.append(timestamp.trim());
    }
    return sb.toString();
  }

  private static String cleanGenericMessageDescription(String raw, String currentConversationTitle) {
    if (TextUtils.isEmpty(raw)) return raw;
    String s = raw.trim();

    // Remove trailing "Không được mã hoá hai đầu" and trailing " ."
    s = ENCRYPTION_TAIL.matcher(s).replaceAll("");
    s = TRAILING_SPACED_DOT.matcher(s).replaceAll("").trim();

    // Clean "<Sender> đã nói  " or "<Sender> said  "
    String senderPrefix = null;
    Matcher mVi = SAID_PREFIX_VI.matcher(s);
    if (mVi.find()) {
      senderPrefix = mVi.group(1).trim();
      s = s.substring(mVi.end()).trim();
    } else {
      Matcher mEn = SAID_PREFIX_EN.matcher(s);
      if (mEn.find()) {
        senderPrefix = mEn.group(1).trim();
        s = s.substring(mEn.end()).trim();
      }
    }

    s = cleanMessageBody(s);

    if (!TextUtils.isEmpty(senderPrefix)) {
      String lowerSender = senderPrefix.toLowerCase(Locale.ROOT);
      if ("bạn".equals(lowerSender) || "you".equals(lowerSender)) {
        return "Bạn: " + s;
      }
      if (!TextUtils.isEmpty(currentConversationTitle)
          && senderPrefix.equalsIgnoreCase(currentConversationTitle.trim())) {
        // Inside 1-on-1 conversation with the same sender: skip redundant sender name.
        return s;
      }
      return senderPrefix + ": " + s;
    }
    return s;
  }

  static String cleanMessageBody(String raw) {
    if (TextUtils.isEmpty(raw)) return "";
    String s = raw.trim();

    // Strip leading "<#>" SMS Retriever tag
    if (s.startsWith("<#>")) {
      s = s.substring(3).trim();
    }

    // Handle WebOTP footer "@domain #123456"
    Matcher webOtp = WEB_OTP_FOOTER.matcher(s);
    if (webOtp.find()) {
      String code = webOtp.group(1);
      String withoutFooter = s.substring(0, webOtp.start()).trim();
      if (code != null && withoutFooter.contains(code)) {
        s = withoutFooter;
      } else {
        s = withoutFooter + " " + code;
      }
    }

    // Strip trailing 11-char SMS Retriever hash (e.g. "Oye0OKTj+Xw")
    Matcher hash = SMS_HASH_FOOTER.matcher(s);
    if (hash.find()) {
      String token = hash.group(1);
      if (looksLikeSmsRetrieverHash(token)) {
        s = s.substring(0, hash.start()).trim();
      }
    }

    // Shorten long URLs to domain name for TTS clarity
    Matcher urlMatcher = URL_PATTERN.matcher(s);
    if (urlMatcher.find()) {
      StringBuffer sb = new StringBuffer();
      urlMatcher.reset();
      while (urlMatcher.find()) {
        String host = urlMatcher.group(1);
        urlMatcher.appendReplacement(sb, Matcher.quoteReplacement(host != null ? host : ""));
      }
      urlMatcher.appendTail(sb);
      s = sb.toString();
    }

    s = MULTI_SPACE.matcher(s).replaceAll(" ").trim();
    return s;
  }

  private static boolean looksLikeSmsRetrieverHash(String token) {
    if (token == null || token.length() != 11) return false;
    boolean hasUpper = false;
    boolean hasLower = false;
    boolean hasDigitOrSym = false;
    for (int i = 0; i < token.length(); i++) {
      char c = token.charAt(i);
      if (c >= 'A' && c <= 'Z') hasUpper = true;
      else if (c >= 'a' && c <= 'z') hasLower = true;
      else if ((c >= '0' && c <= '9') || c == '+' || c == '/' || c == '=' || c == '_' || c == '-') {
        hasDigitOrSym = true;
      } else {
        return false;
      }
    }
    return hasUpper && hasLower && hasDigitOrSym;
  }

  private static String shortenAccountDescription(String desc) {
    String[] lines = desc.split("\\r?\\n");
    if (lines.length >= 2) {
      String second = lines[1].trim();
      if (!TextUtils.isEmpty(second)) {
        return "Tài khoản Google, " + second;
      }
    }
    return desc;
  }

  static String extractOtpCode(String text) {
    if (TextUtils.isEmpty(text)) return null;
    Matcher webOtp = WEB_OTP_FOOTER.matcher(text);
    if (webOtp.find()) {
      return webOtp.group(1);
    }
    if (!OTP_KEYWORD.matcher(text).find()) {
      return null;
    }
    Matcher labeled = OTP_LABELED_CODE.matcher(text);
    if (labeled.find()) {
      return labeled.group(1);
    }
    Matcher standalone = OTP_STANDALONE_CODE.matcher(text);
    while (standalone.find()) {
      String candidate = standalone.group(1);
      if (candidate != null && !isLikelyNonOtpNumber(candidate)) {
        return candidate;
      }
    }
    return null;
  }

  private static boolean isLikelyNonOtpNumber(String digits) {
    if (digits.length() == 4 && (digits.startsWith("19") || digits.startsWith("20"))) {
      return true; // Likely a year or hotline (1900/198/2025/2026)
    }
    return false;
  }

  private static boolean copyToClipboard(
      Context context, String label, String text, String announcement, SpeechSink speech) {
    if (context == null || TextUtils.isEmpty(text)) return false;
    ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
    if (cm == null) return false;
    cm.setPrimaryClip(ClipData.newPlainText(label, text));
    if (speech != null && !TextUtils.isEmpty(announcement)) {
      speech.speak(announcement);
    }
    return true;
  }

  // ---------------------------------------------------------------------------
  // Tree inspection helpers
  // ---------------------------------------------------------------------------

  private static AccessibilityNodeInfoCompat findConversationRow(AccessibilityNodeInfoCompat node) {
    AccessibilityNodeInfoCompat cur = node;
    for (int depth = 0; cur != null && depth < 5; depth++) {
      if (ID_SWIPEABLE_CONTAINER.equals(safeViewId(cur))) {
        return cur;
      }
      cur = cur.getParent();
    }
    return null;
  }

  private static AccessibilityNodeInfoCompat findClickableMessageBubble(
      AccessibilityNodeInfoCompat node) {
    AccessibilityNodeInfoCompat cur = node;
    for (int depth = 0; cur != null && depth < 6; depth++) {
      if (cur.isLongClickable() && hasAncestorWithTag(cur, TAG_MESSAGE_BUBBLE_CONTEXT)) {
        return cur;
      }
      cur = cur.getParent();
    }
    return null;
  }

  private static boolean isClickableMessageBubble(AccessibilityNodeInfoCompat node) {
    return node.isLongClickable() && hasAncestorWithTag(node, TAG_MESSAGE_BUBBLE_CONTEXT);
  }

  private static boolean isMessageTextInBubble(AccessibilityNodeInfoCompat node) {
    return matchesIdSuffix(safeViewId(node), TAG_MESSAGE_TEXT)
        && hasAncestorWithTag(node, TAG_MESSAGE_BUBBLE_CONTEXT);
  }

  private static String extractMessageTextFromBubble(AccessibilityNodeInfoCompat bubble) {
    ArrayDeque<AccessibilityNodeInfoCompat> queue = new ArrayDeque<>();
    queue.add(bubble);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < 40) {
      AccessibilityNodeInfoCompat cur = queue.poll();
      scanned++;
      if (cur == null) continue;
      if (matchesIdSuffix(safeViewId(cur), TAG_MESSAGE_TEXT)) {
        if (!TextUtils.isEmpty(cur.getText())) {
          return cur.getText().toString();
        }
        if (!TextUtils.isEmpty(cur.getContentDescription())) {
          return cur.getContentDescription().toString();
        }
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count; i++) {
        AccessibilityNodeInfoCompat child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static String findCurrentConversationTitle(AccessibilityNodeInfoCompat node) {
    AccessibilityNodeInfoCompat root = node;
    int up = 0;
    while (root.getParent() != null && up < 25) {
      root = root.getParent();
      up++;
    }
    ArrayDeque<AccessibilityNodeInfoCompat> queue = new ArrayDeque<>();
    queue.add(root);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < 120) {
      AccessibilityNodeInfoCompat cur = queue.poll();
      scanned++;
      if (cur == null) continue;
      if (matchesIdSuffix(safeViewId(cur), TAG_TOP_APP_BAR_TITLE_ROW)) {
        return findFirstText(cur);
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count; i++) {
        AccessibilityNodeInfoCompat child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static String findFirstText(AccessibilityNodeInfoCompat root) {
    ArrayDeque<AccessibilityNodeInfoCompat> queue = new ArrayDeque<>();
    queue.add(root);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < 25) {
      AccessibilityNodeInfoCompat cur = queue.poll();
      scanned++;
      if (cur == null) continue;
      if (!TextUtils.isEmpty(cur.getText())) {
        return cur.getText().toString();
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count; i++) {
        AccessibilityNodeInfoCompat child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static String findChildTextById(AccessibilityNodeInfoCompat parent, String fullId) {
    ArrayDeque<AccessibilityNodeInfoCompat> queue = new ArrayDeque<>();
    queue.add(parent);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < 30) {
      AccessibilityNodeInfoCompat cur = queue.poll();
      scanned++;
      if (cur == null) continue;
      if (fullId.equals(safeViewId(cur))) {
        if (!TextUtils.isEmpty(cur.getText())) {
          return cur.getText().toString();
        }
        if (!TextUtils.isEmpty(cur.getContentDescription())) {
          return cur.getContentDescription().toString();
        }
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count; i++) {
        AccessibilityNodeInfoCompat child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static boolean isLongPressMenuBackdrop(AccessibilityNodeInfoCompat node) {
    if (node == null || !node.isClickable()) return false;
    int count = node.getChildCount();
    for (int i = 0; i < Math.min(count, 4); i++) {
      AccessibilityNodeInfoCompat child = node.getChild(i);
      if (child != null && isLongPressMenuLabel(child.getContentDescription())) {
        return true;
      }
    }
    return false;
  }

  private static boolean isLongPressMenuBackdropRaw(AccessibilityNodeInfo node) {
    if (node == null || !node.isClickable()) return false;
    int count = node.getChildCount();
    for (int i = 0; i < Math.min(count, 4); i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child != null && isLongPressMenuLabel(child.getContentDescription())) {
        return true;
      }
    }
    return false;
  }

  private static boolean isLongPressMenuLabel(CharSequence desc) {
    if (TextUtils.isEmpty(desc)) return false;
    String lower = desc.toString().trim().toLowerCase(Locale.ROOT);
    return lower.contains("trình đơn thao tác đối với tin nhắn")
        || lower.contains("message actions menu")
        || lower.contains("message action menu");
  }

  private static boolean isLongPressMessageMenuItem(AccessibilityNodeInfoCompat node) {
    AccessibilityNodeInfoCompat parent = node.getParent();
    if (parent == null) return false;
    CharSequence pClass = parent.getClassName();
    if (pClass == null || !pClass.toString().endsWith("ScrollView")) {
      return false;
    }
    AccessibilityNodeInfoCompat cur = parent.getParent();
    for (int depth = 0; cur != null && depth < 4; depth++) {
      if (isLongPressMenuBackdrop(cur)) {
        return true;
      }
      cur = cur.getParent();
    }
    return false;
  }

  private static AccessibilityNodeInfoCompat findFirstLongPressMenuItem(
      AccessibilityNodeInfoCompat root) {
    ArrayDeque<AccessibilityNodeInfoCompat> queue = new ArrayDeque<>();
    queue.add(root);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < 120) {
      AccessibilityNodeInfoCompat cur = queue.poll();
      scanned++;
      if (cur == null) continue;
      if (isLongPressMenuBackdrop(cur)) {
        return findFirstScrollViewClickableChild(cur);
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count; i++) {
        AccessibilityNodeInfoCompat child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static AccessibilityNodeInfoCompat findFirstScrollViewClickableChild(
      AccessibilityNodeInfoCompat backdrop) {
    ArrayDeque<AccessibilityNodeInfoCompat> queue = new ArrayDeque<>();
    queue.add(backdrop);
    int scanned = 0;
    while (!queue.isEmpty() && scanned < 40) {
      AccessibilityNodeInfoCompat cur = queue.poll();
      scanned++;
      if (cur == null) continue;
      CharSequence cls = cur.getClassName();
      if (cls != null && cls.toString().endsWith("ScrollView")) {
        int count = cur.getChildCount();
        for (int i = 0; i < count; i++) {
          AccessibilityNodeInfoCompat item = cur.getChild(i);
          if (item != null && item.isClickable() && item.isVisibleToUser()) {
            return item;
          }
        }
        return null;
      }
      int count = cur.getChildCount();
      for (int i = 0; i < count; i++) {
        AccessibilityNodeInfoCompat child = cur.getChild(i);
        if (child != null) queue.add(child);
      }
    }
    return null;
  }

  private static boolean hasAncestorWithTag(AccessibilityNodeInfoCompat node, String tag) {
    AccessibilityNodeInfoCompat cur = node.getParent();
    for (int depth = 0; cur != null && depth < 8; depth++) {
      if (matchesIdSuffix(safeViewId(cur), tag)) {
        return true;
      }
      cur = cur.getParent();
    }
    return false;
  }

  private static boolean matchesIdSuffix(String viewId, String suffix) {
    if (TextUtils.isEmpty(viewId) || TextUtils.isEmpty(suffix)) return false;
    return viewId.equals(suffix)
        || viewId.endsWith("/" + suffix)
        || viewId.endsWith(":" + suffix);
  }

  private static String safeViewId(AccessibilityNodeInfoCompat node) {
    try {
      return node.getViewIdResourceName();
    } catch (Throwable ignored) {
      return null;
    }
  }
}
