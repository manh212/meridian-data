package com.google.android.accessibility.talkback.plugins

import com.google.android.accessibility.talkback.plugins.runtime.AssistantRetryDialogue
import org.junit.Assert.*
import org.junit.Test

class AssistantRetryDialogueTest {
  @Test fun explanationKeepsRecoveryPendingAndAffirmationRunsItExactlyOnce() {
    for (answer in listOf("có", "đúng", "ok", "chính xác")) {
      val dialogue = AssistantRetryDialogue()
      var retries = 0
      var revisions = 0
      val question = dialogue.offer(1, "Chưa lấy được dữ liệu", { retries++ }, { revisions++ })
      var repeated = ""
      assertTrue(dialogue.handle(1, "Tại sao chưa được?", { repeated = it }))
      assertEquals(question, repeated)
      assertEquals(0, retries)
      assertTrue(dialogue.handle(1, answer, {}))
      assertEquals(1, retries)
      assertFalse(dialogue.accept(1))
      assertEquals(0, revisions)
    }
  }

  @Test fun replacementAndManualCancellationInvalidateLateReplies() {
    val dialogue = AssistantRetryDialogue()
    var retries = 0
    var revisions = 0
    dialogue.offer(1, "Lỗi trước", { retries++ }, { revisions++ })
    dialogue.offer(2, "Lỗi hiện tại", { retries++ }, { revisions++ })
    assertFalse(dialogue.accept(1))
    assertTrue(dialogue.handle(2, "không", {}))
    assertEquals(1, revisions)
    dialogue.offer(3, "Lỗi khác", { retries++ }, { revisions++ })
    dialogue.clear()
    assertFalse(dialogue.accept(3))
    assertEquals(0, retries)
  }
}
