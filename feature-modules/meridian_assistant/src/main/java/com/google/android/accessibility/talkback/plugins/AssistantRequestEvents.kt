package com.google.android.accessibility.talkback.plugins

internal class AssistantRequestEvents {
  private var token: Long? = null
  private var processing = false
  private var publish: ((String) -> Unit)? = null

  fun begin(token: Long, publish: (String) -> Unit) {
    cancel()
    this.token = token
    this.publish = publish
  }

  fun processing(token: Long) {
    if (this.token != token || processing) return
    processing = true
    publish?.invoke("processing")
  }

  fun complete(token: Long, event: String): Boolean {
    require(event in setOf("success", "error", "cancel", "waiting"))
    if (this.token != token) return false
    val callback = publish
    clear()
    callback?.invoke(event)
    return true
  }

  fun cancel(): Boolean {
    val callback = publish.takeIf { processing }
    clear()
    callback?.invoke("cancel")
    return callback != null
  }

  fun abandon(token: Long) {
    if (this.token == token) cancel()
  }

  private fun clear() {
    token = null
    processing = false
    publish = null
  }
}
