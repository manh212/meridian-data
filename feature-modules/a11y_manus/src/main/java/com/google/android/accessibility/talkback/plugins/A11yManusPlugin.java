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

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.google.android.accessibility.utils.AppAccessibilityPlugin;
import com.google.android.accessibility.utils.Role;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Dynamic accessibility plugin for Manus ({@code tech.butterfly.app}).
 *
 * <ul>
 *   <li>Eliminates duplicate focus on the chat composer by hiding the placeholder wrapper around
 *       the {@code EditText} and transferring its description to the {@code EditText}.
 *   <li>Labels the 5-star rating row below assistant responses ("1 sao" through "5 sao").
 *   <li>Labels high-confidence unlabeled icons in the top bar (Menu, Tùy chọn khác), message
 *       action bar (Sao chép), and composer toolbar (Đính kèm, Nhập bằng giọng nói, Gửi).
 *   <li>Assigns {@code ROLE_BUTTON} to clickable icon controls, model selector, and suggestion
 *       cards.
 *   <li>Exposes a direct "Sao chép nội dung" action in Meridian's Actions menu on message bubbles.
 * </ul>
 */
public final class A11yManusPlugin implements AppAccessibilityPlugin {

  public static final String PACKAGE_NAME = "tech.butterfly.app";
  private static final int ACTION_ID_COPY_MESSAGE = 0x5f440001;
  private static final int STAR_COUNT = 5;
  private static final int ROW_Y_TOLERANCE_PX = 16;
  private static final int WRAPPER_BOUNDS_TOLERANCE_PX = 8;
  private static final int TOP_BAR_MAX_BOTTOM_PX = 320;
  private static final int ICON_BUTTON_MAX_SIZE_PX = 200;

  @Override
  public String pluginId() {
    return "a11y_manus";
  }

  @Override
  public Set<String> targetPackages() {
    return Collections.singleton(PACKAGE_NAME);
  }

  @Override
  public boolean shouldHideNode(AccessibilityNodeInfoCompat node) {
    if (node == null) {
      return false;
    }
    return isInputPlaceholderWrapper(node);
  }

  @Override
  public CharSequence filterContentDescription(
      AccessibilityNodeInfoCompat node, CharSequence contentDescription) {
    if (node == null) {
      return contentDescription;
    }

    if (isEditText(node) && TextUtils.isEmpty(contentDescription) && TextUtils.isEmpty(node.getText())) {
      AccessibilityNodeInfoCompat parent = node.getParent();
      if (parent != null) {
        CharSequence parentDesc = parent.getContentDescription();
        if (!TextUtils.isEmpty(parentDesc)) {
          return parentDesc;
        }
        AccessibilityNodeInfoCompat grandParent = parent.getParent();
        if (grandParent != null) {
          CharSequence grandParentDesc = grandParent.getContentDescription();
          if (!TextUtils.isEmpty(grandParentDesc)) {
            return grandParentDesc;
          }
        }
      }
      return contentDescription;
    }

    if (!TextUtils.isEmpty(contentDescription) || !TextUtils.isEmpty(node.getText())) {
      return contentDescription;
    }

    if (!node.isClickable()) {
      return contentDescription;
    }

    String inferred = inferUnlabeledButtonLabel(node);
    return inferred != null ? inferred : contentDescription;
  }

  @Override
  public Integer getRoleOverride(AccessibilityNodeInfoCompat node) {
    if (node == null || !node.isClickable() || isEditText(node)) {
      return null;
    }
    CharSequence desc = node.getContentDescription();
    if (!TextUtils.isEmpty(desc)) {
      if (isTopBarModelSelector(node, desc) || isSuggestionCard(node)) {
        return Role.ROLE_BUTTON;
      }
      return null;
    }
    if (inferUnlabeledButtonLabel(node) != null || isSmallUnlabeledIconButton(node)) {
      return Role.ROLE_BUTTON;
    }
    return null;
  }

  @Override
  public List<ActionItem> getActionsForNode(Context context, AccessibilityNodeInfoCompat node) {
    if (context == null || node == null || !isCopyableMessageNode(node)) {
      return Collections.emptyList();
    }
    CharSequence desc = node.getContentDescription();
    if (TextUtils.isEmpty(desc)) {
      return Collections.emptyList();
    }
    String messageText = desc.toString().trim();
    if (messageText.isEmpty()) {
      return Collections.emptyList();
    }
    List<ActionItem> actions = new ArrayList<>(1);
    actions.add(
        new ActionItem(
            ACTION_ID_COPY_MESSAGE,
            "Sao chép nội dung",
            (ctx, target, speech) -> {
              ClipboardManager clipboard =
                  (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
              if (clipboard == null) {
                return false;
              }
              clipboard.setPrimaryClip(ClipData.newPlainText("Manus", messageText));
              if (speech != null) {
                speech.speak("Đã sao chép");
              }
              return true;
            }));
    return actions;
  }

  private static String inferUnlabeledButtonLabel(AccessibilityNodeInfoCompat node) {
    String starLabel = inferStarRatingLabel(node);
    if (starLabel != null) {
      return starLabel;
    }
    String topBarLabel = inferTopBarLabel(node);
    if (topBarLabel != null) {
      return topBarLabel;
    }
    String messageBarLabel = inferMessageActionLabel(node);
    if (messageBarLabel != null) {
      return messageBarLabel;
    }
    return inferComposerToolbarLabel(node);
  }

  private static String inferStarRatingLabel(AccessibilityNodeInfoCompat node) {
    if (!isImageView(node)) {
      return null;
    }
    AccessibilityNodeInfoCompat parent = node.getParent();
    if (parent == null || parent.getChildCount() < STAR_COUNT) {
      return null;
    }
    Rect nodeBounds = new Rect();
    node.getBoundsInScreen(nodeBounds);
    if (nodeBounds.isEmpty() || nodeBounds.height() > 120) {
      return null;
    }

    List<AccessibilityNodeInfoCompat> sameRowStars = new ArrayList<>();
    int childCount = parent.getChildCount();
    for (int i = 0; i < childCount; i++) {
      AccessibilityNodeInfoCompat sibling = parent.getChild(i);
      if (sibling == null || !isUnlabeledClickableImageView(sibling)) {
        continue;
      }
      Rect sb = new Rect();
      sibling.getBoundsInScreen(sb);
      if (sb.isEmpty()) {
        continue;
      }
      if (Math.abs(sb.top - nodeBounds.top) <= ROW_Y_TOLERANCE_PX
          && Math.abs(sb.bottom - nodeBounds.bottom) <= ROW_Y_TOLERANCE_PX
          && Math.abs(sb.height() - nodeBounds.height()) <= ROW_Y_TOLERANCE_PX) {
        sameRowStars.add(sibling);
      }
    }

    if (sameRowStars.size() != STAR_COUNT) {
      return null;
    }

    sameRowStars.sort(Comparator.comparingInt(A11yManusPlugin::leftOf));
    for (int i = 0; i < sameRowStars.size(); i++) {
      if (sameRowStars.get(i).equals(node)) {
        return (i + 1) + " sao";
      }
    }
    return null;
  }

  private static String inferTopBarLabel(AccessibilityNodeInfoCompat node) {
    if (!isImageView(node)) {
      return null;
    }
    Rect nodeBounds = new Rect();
    node.getBoundsInScreen(nodeBounds);
    if (nodeBounds.isEmpty() || nodeBounds.bottom > TOP_BAR_MAX_BOTTOM_PX) {
      return null;
    }
    AccessibilityNodeInfoCompat parent = node.getParent();
    if (parent == null || parent.getChildCount() < 2) {
      return null;
    }

    Rect modelBounds = new Rect();
    boolean hasModelSelector = false;
    int childCount = parent.getChildCount();
    for (int i = 0; i < childCount; i++) {
      AccessibilityNodeInfoCompat sibling = parent.getChild(i);
      if (sibling == null) {
        continue;
      }
      CharSequence desc = sibling.getContentDescription();
      if (sibling.isClickable() && !TextUtils.isEmpty(desc) && desc.toString().startsWith("Manus")) {
        sibling.getBoundsInScreen(modelBounds);
        hasModelSelector = !modelBounds.isEmpty();
        break;
      }
    }

    AccessibilityNodeInfoCompat leftmost = null;
    AccessibilityNodeInfoCompat rightmost = null;
    int minLeft = Integer.MAX_VALUE;
    int maxRight = Integer.MIN_VALUE;
    int rowButtonCount = 0;
    for (int i = 0; i < childCount; i++) {
      AccessibilityNodeInfoCompat sibling = parent.getChild(i);
      if (sibling == null || !isUnlabeledClickableImageView(sibling)) {
        continue;
      }
      Rect sb = new Rect();
      sibling.getBoundsInScreen(sb);
      if (sb.isEmpty() || sb.bottom > TOP_BAR_MAX_BOTTOM_PX) {
        continue;
      }
      if (hasModelSelector
          && (sb.bottom < modelBounds.top - 40 || sb.top > modelBounds.bottom + 40)) {
        continue;
      }
      rowButtonCount++;
      if (sb.left < minLeft) {
        minLeft = sb.left;
        leftmost = sibling;
      }
      if (sb.right > maxRight) {
        maxRight = sb.right;
        rightmost = sibling;
      }
    }

    if (rowButtonCount < 2) {
      return null;
    }
    if (leftmost != null && leftmost.equals(node) && nodeBounds.left <= 160) {
      return "Menu";
    }
    if (rightmost != null
        && rightmost.equals(node)
        && (!hasModelSelector || nodeBounds.left > modelBounds.right)) {
      return "Tùy chọn khác";
    }
    return null;
  }

  private static String inferMessageActionLabel(AccessibilityNodeInfoCompat node) {
    AccessibilityNodeInfoCompat parent = node.getParent();
    if (parent == null || parent.getChildCount() < STAR_COUNT + 1) {
      return null;
    }
    Rect nodeBounds = new Rect();
    node.getBoundsInScreen(nodeBounds);
    if (nodeBounds.isEmpty()) {
      return null;
    }

    int starCountOnSameBand = 0;
    int minStarLeft = Integer.MAX_VALUE;
    int leftmostActionLeft = Integer.MAX_VALUE;
    AccessibilityNodeInfoCompat leftmostAction = null;

    int childCount = parent.getChildCount();
    for (int i = 0; i < childCount; i++) {
      AccessibilityNodeInfoCompat sibling = parent.getChild(i);
      if (sibling == null || !sibling.isClickable()) {
        continue;
      }
      if (!TextUtils.isEmpty(sibling.getContentDescription()) || !TextUtils.isEmpty(sibling.getText())) {
        continue;
      }
      Rect sb = new Rect();
      sibling.getBoundsInScreen(sb);
      if (sb.isEmpty()) {
        continue;
      }
      int cy = (sb.top + sb.bottom) / 2;
      int nodeCy = (nodeBounds.top + nodeBounds.bottom) / 2;
      if (Math.abs(cy - nodeCy) > 36) {
        continue;
      }
      if (isImageView(sibling) && sb.height() <= 100 && sb.left > nodeBounds.right) {
        starCountOnSameBand++;
        if (sb.left < minStarLeft) {
          minStarLeft = sb.left;
        }
      }
      if (sb.left < leftmostActionLeft) {
        leftmostActionLeft = sb.left;
        leftmostAction = sibling;
      }
    }

    if (starCountOnSameBand == STAR_COUNT
        && leftmostAction != null
        && leftmostAction.equals(node)
        && nodeBounds.right < minStarLeft) {
      return "Sao chép";
    }
    return null;
  }

  private static String inferComposerToolbarLabel(AccessibilityNodeInfoCompat node) {
    if (!isImageView(node)) {
      return null;
    }
    AccessibilityNodeInfoCompat parent = node.getParent();
    if (parent == null || parent.getChildCount() < 3) {
      return null;
    }

    Rect editBounds = findDescendantEditTextBounds(parent);
    if (editBounds == null || editBounds.isEmpty()) {
      return null;
    }

    Rect nodeBounds = new Rect();
    node.getBoundsInScreen(nodeBounds);
    if (nodeBounds.isEmpty() || nodeBounds.top < editBounds.bottom - 10) {
      return null;
    }

    List<AccessibilityNodeInfoCompat> rowButtons = new ArrayList<>();
    int maxRightAmongAllRowIcons = Integer.MIN_VALUE;
    AccessibilityNodeInfoCompat rightmostIcon = null;

    int childCount = parent.getChildCount();
    for (int i = 0; i < childCount; i++) {
      AccessibilityNodeInfoCompat sibling = parent.getChild(i);
      if (sibling == null) {
        continue;
      }
      Rect sb = new Rect();
      sibling.getBoundsInScreen(sb);
      if (sb.isEmpty() || sb.top < editBounds.bottom - 10) {
        continue;
      }
      if (Math.abs(sb.top - nodeBounds.top) <= ROW_Y_TOLERANCE_PX
          && Math.abs(sb.bottom - nodeBounds.bottom) <= ROW_Y_TOLERANCE_PX) {
        if (isImageView(sibling) && sb.right > maxRightAmongAllRowIcons) {
          maxRightAmongAllRowIcons = sb.right;
          rightmostIcon = sibling;
        }
        if (isUnlabeledClickableImageView(sibling)) {
          rowButtons.add(sibling);
        }
      }
    }

    if (rowButtons.isEmpty()) {
      return null;
    }
    rowButtons.sort(Comparator.comparingInt(A11yManusPlugin::leftOf));

    if (rowButtons.get(0).equals(node) && nodeBounds.left <= editBounds.left + 40) {
      return "Đính kèm";
    }

    if (rightmostIcon != null && rightmostIcon.equals(node) && nodeBounds.right >= editBounds.right - 40) {
      return "Gửi";
    }

    int editCenterX = (editBounds.left + editBounds.right) / 2;
    if (nodeBounds.left > editCenterX
        && rightmostIcon != null
        && !rightmostIcon.equals(node)
        && rowButtons.get(rowButtons.size() - 1).equals(node)) {
      return "Nhập bằng giọng nói";
    }

    return null;
  }

  private static boolean isInputPlaceholderWrapper(AccessibilityNodeInfoCompat node) {
    if (isEditText(node) || node.getChildCount() != 1) {
      return false;
    }
    AccessibilityNodeInfoCompat child = node.getChild(0);
    if (child == null || !isEditText(child)) {
      return false;
    }
    Rect parentBounds = new Rect();
    Rect childBounds = new Rect();
    node.getBoundsInScreen(parentBounds);
    child.getBoundsInScreen(childBounds);
    if (parentBounds.isEmpty() || childBounds.isEmpty()) {
      return false;
    }
    return Math.abs(parentBounds.left - childBounds.left) <= WRAPPER_BOUNDS_TOLERANCE_PX
        && Math.abs(parentBounds.top - childBounds.top) <= WRAPPER_BOUNDS_TOLERANCE_PX
        && Math.abs(parentBounds.right - childBounds.right) <= WRAPPER_BOUNDS_TOLERANCE_PX
        && Math.abs(parentBounds.bottom - childBounds.bottom) <= WRAPPER_BOUNDS_TOLERANCE_PX;
  }

  private static boolean isTopBarModelSelector(
      AccessibilityNodeInfoCompat node, CharSequence desc) {
    if (!desc.toString().startsWith("Manus")) {
      return false;
    }
    AccessibilityNodeInfoCompat parent = node.getParent();
    return parent != null && parent.getChildCount() >= 3;
  }

  private static boolean isSuggestionCard(AccessibilityNodeInfoCompat node) {
    AccessibilityNodeInfoCompat parent = node.getParent();
    if (parent == null) {
      return false;
    }
    CharSequence parentClass = parent.getClassName();
    return parentClass != null && parentClass.toString().endsWith("HorizontalScrollView");
  }

  private static boolean isSmallUnlabeledIconButton(AccessibilityNodeInfoCompat node) {
    if (!node.isClickable() || node.getChildCount() > 1) {
      return false;
    }
    if (!TextUtils.isEmpty(node.getContentDescription()) || !TextUtils.isEmpty(node.getText())) {
      return false;
    }
    Rect bounds = new Rect();
    node.getBoundsInScreen(bounds);
    return !bounds.isEmpty()
        && bounds.width() <= ICON_BUTTON_MAX_SIZE_PX
        && bounds.height() <= ICON_BUTTON_MAX_SIZE_PX;
  }

  private static boolean isCopyableMessageNode(AccessibilityNodeInfoCompat node) {
    if (!node.isLongClickable() || isEditText(node) || isImageView(node)) {
      return false;
    }
    AccessibilityNodeInfoCompat cursor = node.getParent();
    int depth = 0;
    while (cursor != null && depth < 4) {
      CharSequence cls = cursor.getClassName();
      if (cls != null && cls.toString().endsWith("ScrollView")
          && !cls.toString().endsWith("HorizontalScrollView")) {
        return true;
      }
      cursor = cursor.getParent();
      depth++;
    }
    return false;
  }

  private static Rect findDescendantEditTextBounds(AccessibilityNodeInfoCompat root) {
    int childCount = root.getChildCount();
    for (int i = 0; i < childCount; i++) {
      AccessibilityNodeInfoCompat child = root.getChild(i);
      if (child == null) {
        continue;
      }
      Rect found = findEditTextBoundsRecursive(child, 0);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  private static Rect findEditTextBoundsRecursive(AccessibilityNodeInfoCompat node, int depth) {
    if (isEditText(node)) {
      Rect r = new Rect();
      node.getBoundsInScreen(r);
      return r;
    }
    if (depth >= 4) {
      return null;
    }
    int count = node.getChildCount();
    for (int i = 0; i < count; i++) {
      AccessibilityNodeInfoCompat child = node.getChild(i);
      if (child == null) {
        continue;
      }
      Rect found = findEditTextBoundsRecursive(child, depth + 1);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  private static boolean isUnlabeledClickableImageView(AccessibilityNodeInfoCompat node) {
    return isImageView(node)
        && node.isClickable()
        && TextUtils.isEmpty(node.getContentDescription())
        && TextUtils.isEmpty(node.getText());
  }

  private static boolean isImageView(AccessibilityNodeInfoCompat node) {
    CharSequence cls = node.getClassName();
    return cls != null && cls.toString().endsWith("ImageView");
  }

  private static boolean isEditText(AccessibilityNodeInfoCompat node) {
    CharSequence cls = node.getClassName();
    return cls != null && cls.toString().endsWith("EditText");
  }

  private static int leftOf(AccessibilityNodeInfoCompat node) {
    Rect r = new Rect();
    node.getBoundsInScreen(r);
    return r.left;
  }
}
