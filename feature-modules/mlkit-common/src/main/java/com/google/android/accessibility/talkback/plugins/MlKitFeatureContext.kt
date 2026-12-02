package com.google.android.accessibility.talkback.plugins

import android.content.Context
import com.google.firebase.components.ComponentRegistrar
import com.google.mlkit.common.sdkinternal.MlKitContext

internal fun initializeMlKit(context: Context, vararg featureRegistrars: String) {
  val names = arrayOf("com.google.mlkit.common.internal.CommonComponentRegistrar", *featureRegistrars)
  val registrars = names.map {
    Class.forName(it, true, context.classLoader)
      .asSubclass(ComponentRegistrar::class.java)
      .getConstructor()
      .newInstance()
  }
  MlKitContext.initializeIfNeeded(context, registrars)
}
