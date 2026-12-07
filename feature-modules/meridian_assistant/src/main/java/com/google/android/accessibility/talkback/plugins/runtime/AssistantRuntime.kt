package com.google.android.accessibility.talkback.plugins.runtime

import android.os.Handler
import com.google.android.accessibility.talkback.TalkBackService
import com.google.android.accessibility.talkback.taskassistant.*
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

class AssistantRuntime : AssistantRuntimeContract {
  private val owners = mapOf(
    "TaskProtocol" to TaskProtocol, "TaskPrompt" to TaskPrompt, "TaskApiProtocol" to TaskApiProtocol,
    "AssistantLanguage" to AssistantLanguage, "AssistantTargets" to AssistantTargets,
    "OfflineCommandParser" to OfflineCommandParser, "AssistantScreenIndex" to AssistantScreenIndex,
  )
  private val methods = ConcurrentHashMap<String, java.lang.reflect.Method>()

  override fun invoke(owner: String, method: String, arguments: Array<out Any?>): Any? {
    val receiver: Any
    val values: Array<out Any?>
    if (owner == "OfflineTaskScreen") {
      if (method == "equalNames") return PluginOfflineTaskScreen.equalNames(arguments[0] as String, arguments[1] as String)
      @Suppress("UNCHECKED_CAST")
      val apps = arguments[1] as List<TaskApp>
      receiver = PluginOfflineTaskScreen(arguments[0] as TaskScreen, apps)
      values = arguments.drop(2).toTypedArray()
    } else {
      receiver = owners.getValue(owner)
      values = arguments
    }
    val key = "$owner:$method:${values.size}"
    val target = methods.getOrPut(key) {
      receiver.javaClass.methods.single { it.name == method && it.parameterCount == values.size }
    }
    return try {
      target.invoke(receiver, *values)
    } catch (error: InvocationTargetException) {
      throw error.targetException
    }
  }

  override fun engine(host: TaskHost, apps: List<TaskApp>, conversation: List<String>): AssistantTaskSession =
    PluginTaskEngine(host, apps, conversation)

  override fun speechTurn(startedAt: Long): AssistantSpeechTurn = PluginSpeechEndpoint(startedAt)

  override fun offline(
    service: TalkBackService, main: Handler, worker: Executor, reader: TaskScreenReader,
    canOperate: () -> Boolean, announce: (String) -> Unit, apps: () -> List<TaskApp>,
    askConfirm: ((String, () -> Unit) -> Boolean)?, onTailHandoff: ((String) -> Unit)?,
    quickVoice: (String, (Boolean) -> Unit) -> Boolean, cancelQuickVoice: () -> Unit,
  ): AssistantOfflineSession = PluginOfflineTaskRunner(
    service, main, worker, reader, canOperate, announce, apps, askConfirm, onTailHandoff, quickVoice, cancelQuickVoice,
  )
}
