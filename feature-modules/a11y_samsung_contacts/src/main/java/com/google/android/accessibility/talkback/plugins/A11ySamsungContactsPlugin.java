package com.google.android.accessibility.talkback.plugins;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.google.android.accessibility.utils.AppAccessibilityPlugin;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Dynamically loaded App Store plugin for Samsung Dialer / Contacts accessibility. */
public final class A11ySamsungContactsPlugin implements AppAccessibilityPlugin {

  private static final Set<String> PACKAGES =
      new HashSet<>(Arrays.asList("com.samsung.android.dialer", "com.samsung.android.app.contacts"));

  private static final String SUFFIX_CONTACT_ROW = ":id/container_contact_list_item_content";
  private static final String SUFFIX_CONTACT_HEADER = ":id/contact_list_item_header";
  private static final String SUFFIX_PHONE_CONTAINER = ":id/expand_item_phone_container";
  private static final String SUFFIX_EXPAND_CALL = ":id/expand_item_call";
  private static final String SUFFIX_EXPAND_MSG = ":id/expand_item_msg";
  private static final String SUFFIX_EXPAND_VCALL = ":id/expand_item_vcall";
  private static final String SUFFIX_EXPAND_DETAIL = ":id/expand_item_detail";
  private static final String SUFFIX_BOTTOM_TAB_TITLE = ":id/title";

  private static final int ACTION_CALL = 0x5f610001;
  private static final int ACTION_MSG = 0x5f610002;
  private static final int ACTION_VCALL = 0x5f610003;
  private static final int ACTION_DETAIL = 0x5f610004;
  private static final int ACTION_COPY_PHONE = 0x5f610005;

  @Override
  public String pluginId() {
    return "a11y_samsung_contacts";
  }

  @Override
  public Set<String> targetPackages() {
    return PACKAGES;
  }

  @Override
  public boolean shouldHideNode(AccessibilityNodeInfoCompat node) {
    if (node == null) return false;
    String id = node.getViewIdResourceName();
    if (id != null && id.endsWith(SUFFIX_CONTACT_HEADER)) {
      if (node.getChildCount() == 0
          && TextUtils.isEmpty(node.getText())
          && TextUtils.isEmpty(node.getContentDescription())) {
        return true;
      }
    }
    CharSequence cls = node.getClassName();
    if (cls != null
        && cls.toString().endsWith("ScrollView")
        && node.getChildCount() == 0
        && !node.isVisibleToUser()) {
      return true;
    }
    if (cls != null
        && cls.toString().endsWith("TextView")
        && TextUtils.isEmpty(id)
        && !node.isVisibleToUser()
        && !TextUtils.isEmpty(node.getText())) {
      AccessibilityNodeInfoCompat parent = node.getParent();
      if (parent != null && parent.getChildCount() >= 2) {
        AccessibilityNodeInfoCompat first = parent.getChild(0);
        if (first != null
            && first.getViewIdResourceName() != null
            && first.getViewIdResourceName().endsWith(":id/collapsing_appbar_extended_title")
            && TextUtils.equals(first.getText(), node.getText())) {
          return true;
        }
      }
    }
    if (id != null
        && (id.endsWith(SUFFIX_PHONE_CONTAINER)
            || id.endsWith(SUFFIX_EXPAND_CALL)
            || id.endsWith(SUFFIX_EXPAND_MSG)
            || id.endsWith(SUFFIX_EXPAND_VCALL)
            || id.endsWith(SUFFIX_EXPAND_DETAIL))) {
      return true;
    }
    return cls != null
        && cls.toString().endsWith("HorizontalScrollView")
        && hasExpandActionChild(node);
  }

  @Override
  public CharSequence filterContentDescription(
      AccessibilityNodeInfoCompat node, CharSequence contentDescription) {
    if (node == null) return contentDescription;
    if (isExpandedContactRow(node)) {
      String base = extractRowLabel(node, contentDescription);
      String phone = getExpandedPhoneSummary(node);
      if (!TextUtils.isEmpty(phone) && !TextUtils.isEmpty(base)) {
        return base + ", " + phone;
      }
      return contentDescription;
    }
    int[] tabPos = bottomTabPosition(node);
    if (tabPos != null && !TextUtils.isEmpty(contentDescription)) {
      String label = contentDescription.toString().trim();
      if (!label.contains("Tab ")) {
        return label + ", Tab " + tabPos[0] + "/" + tabPos[1];
      }
    }
    if (!TextUtils.isEmpty(contentDescription)) {
      String id = node.getViewIdResourceName();
      if (id != null
          && (id.endsWith(SUFFIX_PHONE_CONTAINER)
              || id.endsWith(SUFFIX_EXPAND_CALL)
              || id.endsWith(SUFFIX_EXPAND_MSG)
              || id.endsWith(SUFFIX_EXPAND_VCALL)
              || id.endsWith(SUFFIX_EXPAND_DETAIL))) {
        return cleanSamsungSuffix(contentDescription.toString());
      }
    }
    return contentDescription;
  }

  @Override
  public CharSequence filterText(AccessibilityNodeInfoCompat node, CharSequence text) {
    if (node != null && isExpandedContactRow(node)) {
      String base = extractRowLabel(node, text);
      String phone = getExpandedPhoneSummary(node);
      if (!TextUtils.isEmpty(phone) && !TextUtils.isEmpty(base)) {
        return base + ", " + phone;
      }
    }
    return text;
  }

  @Override
  public List<ActionItem> getActionsForNode(Context context, AccessibilityNodeInfoCompat node) {
    List<ActionItem> items = new ArrayList<>();
    if (!isExpandedContactRow(node)) return items;
    addBtn(items, node, SUFFIX_EXPAND_CALL, ACTION_CALL, "Gọi");
    addBtn(items, node, SUFFIX_EXPAND_MSG, ACTION_MSG, "Nhắn tin");
    addBtn(items, node, SUFFIX_EXPAND_VCALL, ACTION_VCALL, "Gọi video");
    addBtn(items, node, SUFFIX_EXPAND_DETAIL, ACTION_DETAIL, "Chi tiết");
    final String phone = extractRawPhoneNumber(node);
    if (!TextUtils.isEmpty(phone)) {
      items.add(
          new ActionItem(
              ACTION_COPY_PHONE,
              "Sao chép số điện thoại",
              (ctx, n, speech) -> {
                ClipboardManager cm =
                    (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                  cm.setPrimaryClip(ClipData.newPlainText("phone", phone));
                  speech.speak("Đã sao chép " + phone);
                  return true;
                }
                return false;
              }));
    }
    return items;
  }

  private static void addBtn(
      List<ActionItem> items,
      AccessibilityNodeInfoCompat row,
      String suffix,
      int id,
      String label) {
    AccessibilityNodeInfoCompat btn = findActionButton(row, suffix);
    if (btn == null) return;
    items.add(
        new ActionItem(
            id, label, (ctx, n, speech) -> btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)));
  }

  private static boolean isExpandedContactRow(AccessibilityNodeInfoCompat node) {
    if (node == null) return false;
    String id = node.getViewIdResourceName();
    return id != null
        && id.endsWith(SUFFIX_CONTACT_ROW)
        && (findFollowingPhoneContainer(node) != null || findFollowingActionBar(node) != null);
  }

  private static AccessibilityNodeInfoCompat findFollowingPhoneContainer(
      AccessibilityNodeInfoCompat row) {
    AccessibilityNodeInfoCompat parent = row.getParent();
    if (parent == null) return null;
    int idx = indexOfChild(parent, row);
    if (idx < 0) return null;
    for (int i = idx + 1; i < Math.min(parent.getChildCount(), idx + 3); i++) {
      AccessibilityNodeInfoCompat sib = parent.getChild(i);
      if (sib == null) continue;
      String sid = sib.getViewIdResourceName();
      if (sid != null && sid.endsWith(SUFFIX_CONTACT_ROW)) break;
      if (sid != null && sid.endsWith(SUFFIX_PHONE_CONTAINER)) return sib;
    }
    return null;
  }

  private static AccessibilityNodeInfoCompat findFollowingActionBar(
      AccessibilityNodeInfoCompat row) {
    AccessibilityNodeInfoCompat parent = row.getParent();
    if (parent == null) return null;
    int idx = indexOfChild(parent, row);
    if (idx < 0) return null;
    for (int i = idx + 1; i < Math.min(parent.getChildCount(), idx + 4); i++) {
      AccessibilityNodeInfoCompat sib = parent.getChild(i);
      if (sib == null) continue;
      String sid = sib.getViewIdResourceName();
      if (sid != null && sid.endsWith(SUFFIX_CONTACT_ROW)) break;
      CharSequence cls = sib.getClassName();
      if (cls != null && cls.toString().endsWith("HorizontalScrollView") && hasExpandActionChild(sib)) {
        return sib;
      }
    }
    return null;
  }

  private static AccessibilityNodeInfoCompat findActionButton(
      AccessibilityNodeInfoCompat row, String suffix) {
    AccessibilityNodeInfoCompat bar = findFollowingActionBar(row);
    if (bar == null) return null;
    for (int i = 0; i < bar.getChildCount(); i++) {
      AccessibilityNodeInfoCompat c = bar.getChild(i);
      if (c != null && c.getViewIdResourceName() != null && c.getViewIdResourceName().endsWith(suffix)) {
        return c;
      }
    }
    return null;
  }

  private static String getExpandedPhoneSummary(AccessibilityNodeInfoCompat row) {
    AccessibilityNodeInfoCompat phoneNode = findFollowingPhoneContainer(row);
    if (phoneNode == null) return null;
    CharSequence desc = phoneNode.getContentDescription();
    if (TextUtils.isEmpty(desc)) desc = phoneNode.getText();
    return TextUtils.isEmpty(desc) ? null : cleanSamsungSuffix(desc.toString());
  }

  private static String extractRawPhoneNumber(AccessibilityNodeInfoCompat row) {
    String summary = getExpandedPhoneSummary(row);
    if (TextUtils.isEmpty(summary)) return null;
    StringBuilder digits = new StringBuilder();
    for (int i = 0; i < summary.length(); i++) {
      char c = summary.charAt(i);
      if ((c >= '0' && c <= '9') || (c == '+' && digits.length() == 0)) digits.append(c);
    }
    return digits.length() >= 3 ? digits.toString() : null;
  }

  private static String cleanSamsungSuffix(String raw) {
    String s = raw.trim();
    s = s.replaceAll("(?i)\\s*Xem thêm\\s+Phím$", "").trim();
    s = s.replaceAll("(?i)\\s*,?\\s*Phím$", "").trim();
    return s;
  }

  private static String extractRowLabel(AccessibilityNodeInfoCompat row, CharSequence fallback) {
    if (!TextUtils.isEmpty(fallback)) return fallback.toString().trim();
    for (int i = 0; i < row.getChildCount(); i++) {
      AccessibilityNodeInfoCompat c = row.getChild(i);
      if (c == null) continue;
      if (!TextUtils.isEmpty(c.getText())) return c.getText().toString().trim();
      if (!TextUtils.isEmpty(c.getContentDescription())) return c.getContentDescription().toString().trim();
    }
    return "";
  }

  private static boolean hasExpandActionChild(AccessibilityNodeInfoCompat container) {
    for (int i = 0; i < container.getChildCount(); i++) {
      AccessibilityNodeInfoCompat c = container.getChild(i);
      if (c == null) continue;
      String cid = c.getViewIdResourceName();
      if (cid != null
          && (cid.endsWith(SUFFIX_EXPAND_CALL)
              || cid.endsWith(SUFFIX_EXPAND_MSG)
              || cid.endsWith(SUFFIX_EXPAND_VCALL)
              || cid.endsWith(SUFFIX_EXPAND_DETAIL))) {
        return true;
      }
    }
    return false;
  }

  private static int[] bottomTabPosition(AccessibilityNodeInfoCompat node) {
    if (!isBottomTabNode(node)) return null;
    AccessibilityNodeInfoCompat parent = node.getParent();
    if (parent == null) return null;
    int total = 0;
    int pos = -1;
    for (int i = 0; i < parent.getChildCount(); i++) {
      AccessibilityNodeInfoCompat sib = parent.getChild(i);
      if (sib != null && isBottomTabNode(sib)) {
        total++;
        if (sib.equals(node)) pos = total;
      }
    }
    return (pos > 0 && total >= 2) ? new int[] {pos, total} : null;
  }

  private static boolean isBottomTabNode(AccessibilityNodeInfoCompat node) {
    if (node.getChildCount() != 1) return false;
    CharSequence cls = node.getClassName();
    if (cls == null || !cls.toString().endsWith("LinearLayout")) return false;
    AccessibilityNodeInfoCompat child = node.getChild(0);
    return child != null
        && child.getViewIdResourceName() != null
        && child.getViewIdResourceName().endsWith(SUFFIX_BOTTOM_TAB_TITLE);
  }

  private static int indexOfChild(
      AccessibilityNodeInfoCompat parent, AccessibilityNodeInfoCompat target) {
    for (int i = 0; i < parent.getChildCount(); i++) {
      if (target.equals(parent.getChild(i))) return i;
    }
    return -1;
  }
}
