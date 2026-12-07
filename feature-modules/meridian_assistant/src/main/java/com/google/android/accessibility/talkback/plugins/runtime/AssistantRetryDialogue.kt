package com.google.android.accessibility.talkback.plugins.runtime

class AssistantRetryDialogue {
  private data class Pending(val token: Long, val question: String, val retry: () -> Unit, val revise: () -> Unit)
  private var pending: Pending? = null
  val active: Boolean get() = pending != null

  fun offer(token: Long, reason: String, retry: () -> Unit, revise: () -> Unit): String {
    val question = "${reason.trim().trimEnd('.', '?')}. Bạn có muốn thử lại không?"
    pending = Pending(token, question, retry, revise)
    return question
  }

  fun accept(token: Long): Boolean = resolve(token, true)
  fun reject(token: Long): Boolean = resolve(token, false)

  private fun resolve(token: Long, accepted: Boolean): Boolean {
    val request = pending?.takeIf { it.token == token } ?: return false
    pending = null
    if (accepted) request.retry() else request.revise()
    return true
  }

  fun handle(token: Long, text: String, repeat: (String) -> Unit): Boolean {
    val request = pending?.takeIf { it.token == token } ?: return false
    when {
      AssistantLanguage.affirmative(text) -> accept(token)
      AssistantLanguage.negative(text) -> reject(token)
      else -> repeat(request.question)
    }
    return true
  }

  fun clear() { pending = null }
}
