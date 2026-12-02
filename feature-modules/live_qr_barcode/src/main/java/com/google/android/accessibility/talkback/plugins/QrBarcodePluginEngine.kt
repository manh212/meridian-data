/*
 * Copyright 2026 SandFly contributors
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

package com.google.android.accessibility.talkback.plugins

import android.graphics.Bitmap
import com.google.android.accessibility.talkback.recognition.QrBarcodePlugin
import zxingcpp.BarcodeReader

class QrBarcodePluginEngine : QrBarcodePlugin {
  private val nativeReader by lazy {
    try {
      BarcodeReader(BarcodeReader.Options(
        formats = setOf(
          BarcodeReader.Format.QR_CODE, BarcodeReader.Format.EAN_13,
          BarcodeReader.Format.EAN_8, BarcodeReader.Format.UPC_A,
          BarcodeReader.Format.UPC_E, BarcodeReader.Format.CODE_128,
          BarcodeReader.Format.CODE_39, BarcodeReader.Format.DATA_MATRIX,
          BarcodeReader.Format.PDF_417, BarcodeReader.Format.AZTEC,
        ),
        tryHarder = true,
        tryRotate = true,
        tryInvert = true,
        tryDownscale = true,
        maxNumberOfSymbols = 8,
        minLineCount = 3,
        textMode = BarcodeReader.TextMode.PLAIN,
      ))
    } catch (_: LinkageError) {
      null
    }
  }

  override fun read(bitmap: Bitmap): Array<Array<String>> =
    nativeReader?.read(bitmap)?.mapNotNull { result ->
      if (result.error != null) null else arrayOf(result.format.name, result.text.orEmpty())
    }?.toTypedArray() ?: emptyArray()
}
