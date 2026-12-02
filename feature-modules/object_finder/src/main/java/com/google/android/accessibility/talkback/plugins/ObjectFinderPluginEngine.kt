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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import com.google.android.accessibility.talkback.recognition.CocoObjectCatalog
import com.google.android.accessibility.talkback.recognition.DetectedObject
import com.google.android.accessibility.talkback.recognition.ObjectFinderRecognizer
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import java.io.File
import java.nio.ByteBuffer

class ObjectFinderPluginEngine(context: Context, modelFile: File) : ObjectFinderRecognizer {
  private var target: Int? = null
  private var detector = open(context, modelFile, null)
  private val context = context.applicationContext
  private val modelFile = modelFile

  override fun detect(bitmap: Bitmap, targetClassId: Int?): DetectedObject? {
    if (target != targetClassId) {
      val replacement = open(context, modelFile, targetClassId)
      detector.close()
      detector = replacement
      target = targetClassId
    }
    return BitmapImageBuilder(bitmap).build().use { image ->
      detector.detect(image).detections().mapNotNull { detection ->
        val category = detection.categories().maxByOrNull { it.score() } ?: return@mapNotNull null
        val entry = objectsByName[category.categoryName()] ?: return@mapNotNull null
        val box = detection.boundingBox()
        toDetectedObject(entry.key, entry.value, category.score(), box, bitmap.width, bitmap.height)
      }.maxByOrNull { it.confidence }
    }
  }

  override fun close() = detector.close()

  companion object {
    private val objectsByName = listOf(
      0 to "person", 1 to "bicycle", 2 to "car", 3 to "motorcycle",
      13 to "bench", 15 to "cat", 16 to "dog", 24 to "backpack", 25 to "umbrella",
      26 to "handbag", 28 to "suitcase", 39 to "bottle", 41 to "cup", 42 to "fork",
      43 to "knife", 44 to "spoon", 45 to "bowl", 56 to "chair", 57 to "couch",
      58 to "potted plant", 59 to "bed", 60 to "dining table", 61 to "toilet", 62 to "tv",
      63 to "laptop", 64 to "mouse", 65 to "remote", 66 to "keyboard", 67 to "cell phone",
      68 to "microwave", 69 to "oven", 71 to "sink", 72 to "refrigerator",
      73 to "book", 74 to "clock", 76 to "scissors",
    ).associate { (id, name) ->
      name to CocoObjectCatalog.DAILY_LABELS_VI.entries.first { it.key == id }
    }

    private fun open(context: Context, modelFile: File, target: Int?): ObjectDetector {
      val bytes = modelFile.readBytes()
      val model = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
      val labels = objectsByName.filterValues { target == null || it.key == target }.keys.toList()
      val options = ObjectDetector.ObjectDetectorOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(model).build())
        .setScoreThreshold(CocoObjectCatalog.MIN_CONFIDENCE)
        .setCategoryAllowlist(labels)
        .setMaxResults(5)
        .build()
      return ObjectDetector.createFromOptions(context, options)
    }

    private fun toDetectedObject(
      id: Int, label: String, score: Float, box: RectF, width: Int, height: Int,
    ): DetectedObject? {
      val left = (box.left / width).coerceIn(0f, 1f)
      val right = (box.right / width).coerceIn(0f, 1f)
      val top = (box.top / height).coerceIn(0f, 1f)
      val bottom = (box.bottom / height).coerceIn(0f, 1f)
      if (!(right > left && bottom > top)) return null
      return DetectedObject(id, label, score, (left + right) / 2, (top + bottom) / 2, right - left, bottom - top)
    }
  }
}
