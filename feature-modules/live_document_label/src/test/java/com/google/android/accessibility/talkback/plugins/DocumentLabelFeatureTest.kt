package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentLabelFeatureTest {
  @Test fun preservesTheEngineBehavior() {
    val formattedDoc = DocumentLabelPluginEngine().formatDocumentSpeech("Sữa tươi NSX: 10/11/2026 HSD: 10/05/2027 Thể tích 180ml", 1200)
    assertTrue(formattedDoc.startsWith("Hạn sử dụng: 10/05/2027. Ngày sản xuất: 10/11/2026."))
  }
}
