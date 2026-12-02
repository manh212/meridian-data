package com.google.android.accessibility.talkback.plugins

import android.graphics.Bitmap
import android.graphics.Color
import com.google.android.accessibility.talkback.recognition.CurrencyInputLayout
import com.google.android.accessibility.talkback.recognition.CurrencyModelOutput
import com.google.android.accessibility.talkback.recognition.CurrencyPrediction
import com.google.android.accessibility.talkback.recognition.CurrencyReaderPlugin
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

class CurrencyReaderPluginEngine(modelFile: File) : CurrencyReaderPlugin {
  private val interpreter: Interpreter
  private val width: Int
  private val height: Int
  private val channelsFirst: Boolean
  private val floatInput: FloatArray?
  private val inputType: DataType
  private val outputType: DataType
  private val outputShape: IntArray
  private val inputScale: Float
  private val inputZeroPoint: Int
  private val outputScale: Float
  private val outputZeroPoint: Int
  private val inputBuffer: ByteBuffer
  private val outputBuffer: ByteBuffer

  init {
    val bytes = modelFile.readBytes()
    val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
    model.put(bytes).rewind()
    interpreter = Interpreter(model, Interpreter.Options().setNumThreads(2))
    val input = interpreter.getInputTensor(0)
    val layout = CurrencyInputLayout.from(input.shape())
    height = layout.height
    width = layout.width
    channelsFirst = layout.channelsFirst
    inputType = input.dataType()
    floatInput = if (inputType == DataType.FLOAT32) FloatArray(width * height * 3) else null
    require(inputType == DataType.FLOAT32 || inputType == DataType.UINT8)
    inputScale = input.quantizationParams().scale
    inputZeroPoint = input.quantizationParams().zeroPoint
    if (inputType == DataType.UINT8) require(inputScale > 0f)
    val output = interpreter.getOutputTensor(0)
    outputType = output.dataType()
    require(outputType == DataType.FLOAT32 || outputType == DataType.UINT8)
    outputScale = output.quantizationParams().scale
    outputZeroPoint = output.quantizationParams().zeroPoint
    if (outputType == DataType.UINT8) require(outputScale > 0f)
    outputShape = output.shape()
    require(outputShape.size == 3 && outputShape[0] == 1 &&
      (outputShape[1] == 13 || outputShape[2] == 13))
    inputBuffer = ByteBuffer.allocateDirect(width * height * 3 * inputType.byteSize()).order(ByteOrder.nativeOrder())
    outputBuffer = ByteBuffer.allocateDirect(outputShape.reduce(Int::times) * outputType.byteSize()).order(ByteOrder.nativeOrder())
  }

  override fun detect(bitmap: Bitmap): CurrencyPrediction? {
    val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
    try {
      val pixels = IntArray(width * height)
      scaled.getPixels(pixels, 0, width, 0, 0, width, height)
      inputBuffer.clear()
      if (inputType == DataType.FLOAT32) {
        val floats = requireNotNull(floatInput)
        if (channelsFirst) {
          val planeSize = pixels.size
          for (index in pixels.indices) {
            val pixel = pixels[index]
            floats[index] = Color.red(pixel) / 255f
            floats[planeSize + index] = Color.green(pixel) / 255f
            floats[2 * planeSize + index] = Color.blue(pixel) / 255f
          }
        } else {
          var index = 0
          for (pixel in pixels) {
            floats[index++] = Color.red(pixel) / 255f
            floats[index++] = Color.green(pixel) / 255f
            floats[index++] = Color.blue(pixel) / 255f
          }
        }
        inputBuffer.asFloatBuffer().put(floats)
      } else if (channelsFirst) {
        for (pixel in pixels) putChannel(Color.red(pixel))
        for (pixel in pixels) putChannel(Color.green(pixel))
        for (pixel in pixels) putChannel(Color.blue(pixel))
      } else {
        for (pixel in pixels) {
          putChannel(Color.red(pixel))
          putChannel(Color.green(pixel))
          putChannel(Color.blue(pixel))
        }
      }
      inputBuffer.rewind()
      outputBuffer.clear()
      interpreter.run(inputBuffer, outputBuffer)
      outputBuffer.rewind()
      val scores = FloatArray(outputShape.reduce(Int::times))
      if (outputType == DataType.FLOAT32) {
        outputBuffer.asFloatBuffer().get(scores)
      } else {
        for (index in scores.indices) {
          scores[index] = (outputBuffer.get().toInt() and 0xff).minus(outputZeroPoint) * outputScale
        }
      }
      return CurrencyModelOutput.best(scores, outputShape)
    } finally {
      if (scaled !== bitmap) scaled.recycle()
    }
  }

  private fun putChannel(channel: Int) {
    val normalized = channel / 255f
    if (inputType == DataType.FLOAT32) inputBuffer.putFloat(normalized)
    else inputBuffer.put((normalized / inputScale + inputZeroPoint).roundToInt().coerceIn(0, 255).toByte())
  }

  override fun close() = interpreter.close()
}
