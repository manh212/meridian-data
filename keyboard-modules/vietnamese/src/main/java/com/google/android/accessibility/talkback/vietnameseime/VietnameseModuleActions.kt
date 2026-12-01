package com.google.android.accessibility.talkback.vietnameseime

import android.content.Context
import androidx.annotation.Keep
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.accessibility.talkback.ActorState
import com.google.android.accessibility.talkback.Pipeline
import com.google.android.accessibility.talkback.appstore.KeyboardModule
import com.google.android.accessibility.talkback.focusmanagement.AccessibilityFocusMonitor
import com.google.android.accessibility.talkback.menurules.NodeMenu
import com.google.android.accessibility.talkback.menurules.VietnameseTextActionsMenu

@Keep
class VietnameseModuleActions : KeyboardModule.Actions {
  override fun takesTwoFingerGestures(): Boolean =
    VietnameseKeyboardService.shouldTakeOverTwoFingerGesturesOnScreen()

  override fun handleTwoFingerGesture(gestureId: Int): Boolean =
    VietnameseKeyboardService.handleScreenTwoFingerGesture(gestureId)

  override fun isSpellCheckEnabled(context: Context): Boolean =
    VietnameseTextActionsMenu.isSpellCheckEnabled(context)

  override fun navigateToSpellingError(
    context: Context,
    node: AccessibilityNodeInfoCompat,
    pipeline: Pipeline.FeedbackReturner,
    next: Boolean,
  ): Boolean = VietnameseTextActionsMenu.navigateToSpellingError(context, node, pipeline, next)

  override fun checkSpellingFullField(
    context: Context,
    node: AccessibilityNodeInfoCompat?,
    pipeline: Pipeline.FeedbackReturner,
  ): Boolean = VietnameseTextActionsMenu.checkSpellingFullField(context, node, pipeline)

  override fun createTextActions(
    pipeline: Pipeline.FeedbackReturner,
    actorState: ActorState,
    focusMonitor: AccessibilityFocusMonitor,
  ): NodeMenu = VietnameseTextActionsMenu(pipeline, actorState, focusMonitor)
}
