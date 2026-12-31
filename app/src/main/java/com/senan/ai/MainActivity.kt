
package com.senan.ai

import android.app.Activity
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import android.content.Intent
import android.provider.Settings
import android.content.pm.PackageManager
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import org.pytorch.executorch.Module
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import org.pytorch.executorch.Tensor
import org.pytorch.executorch.EValue
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer
import org.pytorch.executorch.extension.llm.LlmModule
import org.pytorch.executorch.extension.llm.LlmModuleConfig
import org.pytorch.executorch.extension.llm.LlmCallback
import org.pytorch.executorch.extension.llm.LlmGenerationConfig


class MainActivity : Activity() {
    private var llmModule: LlmModule? = null
    private var llmConfig: LlmModuleConfig? = null
    private var generationConfig: LlmGenerationConfig? = null
    private var selectedImageBitmap: Bitmap? = null
    private lateinit var webView: WebView
   private val IMAGE_PICK_CODE = 2001
    private val MODEL_PICKER_REQUEST = 1001
    private val TOKENIZER_PICKER_REQUEST = 1002
private val TOKENIZER_CONFIG_PICKER_REQUEST = 1003
private val MODEL_CONFIG_PICKER_REQUEST = 1004
   
private data class MultimodalInput(
    val embeddings: FloatArray,
    val sequenceLength: Int,
    val hiddenSize: Int,
    val imagePositions: List<Int>
)

    
    
    
    
    fun openImagePicker() {
    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
        type = "image/*"
        addCategory(Intent.CATEGORY_OPENABLE)
    }

    startActivityForResult(
        Intent.createChooser(intent, "اختر صورة لتحليلها"),
        IMAGE_PICK_CODE
    )
}
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = WebViewClient()

        webView.addJavascriptInterface(
            SenanBridge(),
            "SenanAndroid"
        )

        setContentView(webView)
        inspectGenerationInterface()
        webView.loadUrl("file:///android_asset/index.html")
    }

private fun releaseLlmModule() {
    llmModule?.close()
    llmModule = null
    llmConfig = null
    generationConfig = null
}



private fun generateImageDescription() {
    val bitmap = selectedImageBitmap ?: return

    Thread {
        var llm: LlmModule? = null

        try {
            val modelFile = File(filesDir, "models/model.pte")
            if (!modelFile.exists()) {
                throw Exception("ملف النموذج غير موجود")
            }

            val tokenizerFile = File(filesDir, "models/tokenizer.json")
            tokenizerFile.parentFile?.mkdirs()
             val tokenizer = HuggingFaceTokenizer.newInstance(
    assets.open("tokenizer.json"),
    Collections.emptyMap<String, String>()
)
            
            if (!tokenizerFile.exists()) {
                assets.open("tokenizer.json").use { input ->
                    tokenizerFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }

            val config = LlmModuleConfig.create()
                .modulePath(modelFile.absolutePath)
                .tokenizerPath(tokenizerFile.absolutePath)
                .modelType(LlmModule.MODEL_TYPE_TEXT_VISION)
                .temperature(0.7f)
                .numBos(0)
                .numEos(0)
                .loadMode(LlmModuleConfig.LOAD_MODE_FILE)
                .build()

            val loadedLlm = LlmModule(config)
            llm = loadedLlm
            loadedLlm.load()
            val modelModule = org.pytorch.executorch.Module.load(
    modelFile.absolutePath,
    org.pytorch.executorch.Module.LOAD_MODE_FILE,
    0
)
            val processor = LfmImageProcessor()
            val processedImage = processor.process(bitmap)
            val imageTokens = processor.buildImageTokenSequence(
    processedImage.tiles,
    processedImage.numRows,
    processedImage.numCols,
    processedImage.thumbnail
)

val imageTokenText = imageTokens.joinToString("")
            val allImageData = mutableListOf<FloatArray>()

allImageData.addAll(processedImage.imageData)

processedImage.thumbnailData?.let {
    allImageData.add(it)
}

val encodedImages = encodeImages(allImageData)
val prompt = processor.buildImageTokenSequence(
    processedImage.tiles,
    processedImage.numRows,
    processedImage.numCols,
    processedImage.thumbnail
)          
            val prompt = """
<|startoftext|><|im_start|>user
$imageTokenText
صف محتويات الصورة بدقة باللغة العربية. اذكر العناصر والنصوص والأزرار الظاهرة ومواقعها، ولا تخمّن ما لا تستطيع رؤيته.
<|im_end|>
<|im_start|>assistant
""".trimIndent()

            val tokenIds = tokenizer.encode(prompt).map {
    it.toLong()
}.toLongArray()

val imagePositions = findImageBlockPositions(tokenIds)
val multimodalInput = mergeMultimodalEmbeddings(
    textEmbeddings,
    encodedImages,
    imagePositions
) 
val embeddingsTensor = org.pytorch.executorch.Tensor.fromBlob(
    multimodalInput.embeddings,
    longArrayOf(
        1,
        multimodalInput.sequenceLength.toLong(),
        multimodalInput.hiddenSize.toLong()
    )
)
val positionTensor = org.pytorch.executorch.Tensor.fromBlob(
    LongArray(multimodalInput.sequenceLength) { it.toLong() },
    longArrayOf(multimodalInput.sequenceLength.toLong())
)
            val textEmbeddings = encodeTextTokens(
    module,
    tokenIds
)            
            
            runOnUiThread {
                webView.evaluateJavascript(
                    "document.getElementById('imageDescriptionResult').textContent = 'جارٍ تحليل الصورة...';",
                    null
                )
            }

            
            val output = StringBuilder()

            // توليد الوصف دون إعادة عرض قالب السؤال
            loadedLlm.generate(
                prompt,
                512,
                object : LlmCallback {

                    override fun onResult(result: String) {
                        output.append(result)

                        runOnUiThread {
                            webView.evaluateJavascript(
                                "document.getElementById('imageDescriptionResult').textContent = " +
                                    JSONObject.quote(output.toString()) + ";",
                                null
                            )
                        }
                    }

                    override fun onStats(stats: String) {
                        android.util.Log.i(
                            "SENAN_DESCRIPTION",
                            "إحصائيات التوليد: $stats"
                        )
                    }

                    override fun onError(
                        errorCode: Int,
                        message: String
                    ) {
                        android.util.Log.e(
                            "SENAN_DESCRIPTION",
                            "خطأ التوليد ($errorCode): $message"
                        )

                        runOnUiThread {
                            webView.evaluateJavascript(
                                "document.getElementById('imageDescriptionResult').textContent = " +
                                    JSONObject.quote(
                                        "خطأ التوليد ($errorCode): $message"
                                    ) + ";",
                                null
                            )
                        }
                    }

                },
                false
            )

            android.util.Log.i(
                "SENAN_DESCRIPTION",
                "انتهى طلب التوليد"
            )

        } catch (e: Exception) {

            android.util.Log.e(
                "SENAN_DESCRIPTION",
                "فشل تحليل الصورة",
                e
            )

            runOnUiThread {
                webView.evaluateJavascript(
                    "document.getElementById('imageDescriptionResult').textContent = " +
                        JSONObject.quote("فشل التوليد: ${e.message}") + ";",
                    null
                )
            }

        } finally {
    try {
        llm?.close()

        android.util.Log.i(
            "SENAN_DESCRIPTION",
            "تم إغلاق النموذج وتحرير موارده"
        )

    } catch (e: Exception) {
        android.util.Log.e(
            "SENAN_DESCRIPTION",
            "خطأ أثناء إغلاق النموذج",
            e
        )
    }
}

    }.start()
}


private fun buildPositionTensor(
    sequenceLength: Int
): Tensor {
    require(sequenceLength > 0) {
        "طول التسلسل غير صحيح"
    }

    val positions = LongArray(sequenceLength) { index ->
        index.toLong()
    }

    return Tensor.fromBlob(
        positions,
        longArrayOf(sequenceLength.toLong())
    )
}

private fun buildNextTokenTensor(
    tokenId: Long
): Tensor {
    return Tensor.fromBlob(
        longArrayOf(tokenId),
        longArrayOf(1, 1)
    )
}

private fun inspectGenerationInterface() {
    val modelFile = File(filesDir, "models/model.pte")

    if (!modelFile.exists()) {
        android.util.Log.e(
            "SENAN_KV",
            "ملف النموذج غير موجود"
        )
        return
    }

    val module = Module.load(
        modelFile.absolutePath,
        Module.LOAD_MODE_FILE,
        0
    )

    try {
        val methods = module.methodNames()

        for (method in methods) {
            android.util.Log.i(
                "SENAN_KV",
                "Model method: $method"
            )
        }

        android.util.Log.i(
            "SENAN_KV",
            "تم فحص واجهات النموذج"
        )

    } catch (e: Exception) {
        android.util.Log.e(
            "SENAN_KV",
            "فشل فحص الواجهات",
            e
        )
    } finally {
        module.close()
    }
}
    
    private fun openModelPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        startActivityForResult(intent, MODEL_PICKER_REQUEST)
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
       if (requestCode == IMAGE_PICK_CODE &&
    resultCode == Activity.RESULT_OK
) {
    val imageUri = data?.data

    if (imageUri != null) {
        val bitmap = contentResolver.openInputStream(imageUri)?.use {
    BitmapFactory.decodeStream(it)
}

if (bitmap != null) {
   selectedImageBitmap = bitmap
    Toast.makeText(
        this,
        "تمت قراءة الصورة: ${bitmap.width} × ${bitmap.height}",
        Toast.LENGTH_LONG
    ).show()
} else {
    Toast.makeText(
        this,
        "تعذرت قراءة الصورة",
        Toast.LENGTH_LONG
    ).show()
}
    }
}
        if (requestCode == MODEL_PICKER_REQUEST &&
            resultCode == Activity.RESULT_OK
        ) {
            val uri = data?.data ?: return

            Thread {
                try {
                    val directory = File(
                        this@MainActivity.filesDir,
                        "models"
                    )

                    if (!directory.exists()) {
                        directory.mkdirs()
                    }

                    val modelFile = File(directory, "model.pte")
                     if (modelFile.exists()) {
                            modelFile.delete()
                           }
                    val inputStream =
                        this@MainActivity.contentResolver
                            .openInputStream(uri)
                            ?: throw Exception("تعذر قراءة الملف")

                    inputStream.use { input ->
    FileOutputStream(modelFile).use { output ->
        input.copyTo(output)
    }

    android.util.Log.d(
        "SENAN_MODEL",
        "تم نسخ الملف: ${modelFile.length()} bytes"
    )
}

if (!modelFile.exists() || modelFile.length() == 0L) {
    throw Exception("ملف النموذج فارغ أو لم يُنسخ")
}

                    this@MainActivity.runOnUiThread {
    Toast.makeText(
        this@MainActivity,
        "MODEL IMPORTED: ${modelFile.length()} bytes",
        Toast.LENGTH_LONG
    ).show()
}

} catch (e: Exception) {
    this@MainActivity.runOnUiThread {
        Toast.makeText(
            this@MainActivity,
            "فشل الاستيراد: ${e.message}",
            Toast.LENGTH_LONG
        ).show()
    }
}
            }.start()
        }
    }
    
private fun bitmapToVisionTensor(bitmap: Bitmap): Tensor {
    val resized = Bitmap.createScaledBitmap(
        bitmap, 512, 512, true
    )

    val pixels = IntArray(512 * 512)
    resized.getPixels(pixels, 0, 512, 0, 0, 512, 512)

    val input = FloatArray(3 * 512 * 512)

    for (i in pixels.indices) {
        val pixel = pixels[i]

        val r = ((pixel shr 16) and 0xFF) / 255.0f
        val g = ((pixel shr 8) and 0xFF) / 255.0f
        val b = (pixel and 0xFF) / 255.0f

        input[i] = (r - 0.5f) / 0.5f
        input[512 * 512 + i] = (g - 0.5f) / 0.5f
        input[2 * 512 * 512 + i] = (b - 0.5f) / 0.5f
    }

    return Tensor.fromBlob(
        input,
        longArrayOf(1, 3, 512, 512)
    )
}
private fun testVisionTensor(): String {
    return try {
        val bitmap = selectedImageBitmap
            ?: return "يرجى اختيار صورة أولاً"

        val tensor = bitmapToVisionTensor(bitmap)

        "نجح إنشاء Tensor\n" +
        "Shape: ${tensor.shape().contentToString()}"
    } catch (e: Exception) {
        "فشل إنشاء Tensor: ${e.message}"
    }
}

private fun testVisionEncoder(): String {
    var module: Module? = null

    return try {
        val bitmap = selectedImageBitmap
            ?: return "يرجى اختيار صورة أولاً"

        val modelFile = File(filesDir, "models/model.pte")

        if (!modelFile.exists()) {
            return "ملف النموذج غير موجود"
        }

        val tensor = bitmapToVisionTensor(bitmap)

        module = Module.load(
            modelFile.absolutePath,
            Module.LOAD_MODE_FILE,
            0
        )

        val output = module.execute(
            "vision_encoder",
            EValue.from(tensor)
        )[0].toTensor()

        "نجح تشغيل Vision Encoder\n" +
        "Output Shape: ${output.shape().contentToString()}"

    } catch (e: Exception) {
        "فشل Vision Encoder: ${e.message}"
    } finally {
        module?.close()
    }
}

private fun testMultimodalMerge(): String {
    var module: Module? = null

    return try {
        val bitmap = selectedImageBitmap
            ?: return "يرجى اختيار صورة أولاً"

        val modelFile = File(filesDir, "models/model.pte")

        if (!modelFile.exists()) {
            return "ملف النموذج غير موجود"
        }

        module = Module.load(
            modelFile.absolutePath,
            Module.LOAD_MODE_FILE,
            0
        )

        // 1. استخراج خصائص الصورة
        val imageTensor = bitmapToVisionTensor(bitmap)

        val imageEmbeddings = module.execute(
            "vision_encoder",
            EValue.from(imageTensor)
        )[0].toTensor()

        // 2. تجهيز السؤال وقالب المحادثة
        val tokenizer = HuggingFaceTokenizer.newInstance(
            assets.open("tokenizer.json"),
            java.util.Collections.emptyMap<String, String>()
        )

        try {
            val prompt =
                "<|startoftext|><|im_start|>user\n" +
                "<image>صف لي محتويات هذه الصورة باللغة العربية." +
                "<|im_end|>\n" +
                "<|im_start|>assistant\n"

            val encoding = tokenizer.encode(
                prompt,
                false,
                false
            )

            val ids = encoding.getIds()
            val imagePosition = ids.indexOf(396L)

            if (imagePosition < 0) {
                return "لم يتم العثور على رمز الصورة"
            }

            // 3. تحويل السؤال إلى تضمينات
            val idsTensor = Tensor.fromBlob(
                ids,
                longArrayOf(1, ids.size.toLong())
            )

            val textEmbeddingTensor = module.execute(
    "token_embedding",
    EValue.from(idsTensor)
)[0].toTensor()
            // 4. قراءة تضمينات الصورة
val imageData = imageEmbeddings.dataAsFloatArray

val textEmbeddings = textEmbeddingTensor.dataAsFloatArray

            val imageTokens = 256
            val hiddenSize = 1024
            val mergedLength = ids.size - 1 + imageTokens

            // 5. دمج السؤال والصورة في تسلسل واحد
            val merged = FloatArray(
                mergedLength * hiddenSize
            )

            var destination = 0

            for (i in ids.indices) {

                if (i == imagePosition) {
                    System.arraycopy(
                        imageData,
                        0,
                        merged,
                        destination * hiddenSize,
                        imageTokens * hiddenSize
                    )

                    destination += imageTokens

                } else {
                    System.arraycopy(
                        textEmbeddings,
                        i * hiddenSize,
                        merged,
                        destination * hiddenSize,
                        hiddenSize
                    )

                    destination++
                }
            }

            val mergedTensor = Tensor.fromBlob(
                merged,
                longArrayOf(
                    1,
                    mergedLength.toLong(),
                    hiddenSize.toLong()
                )
            )

            "نجح دمج الصورة والسؤال\n" +
            "عدد رموز السؤال: ${ids.size}\n" +
            "موضع الصورة: $imagePosition\n" +
            "عدد رموز الصورة: $imageTokens\n" +
            "شكل Tensor النهائي: " +
            mergedTensor.shape().contentToString()

        } finally {
            tokenizer.close()
        }

    } catch (e: Exception) {
        "فشل دمج الصورة والسؤال: ${e.message}"
    } finally {
        module?.close()
    }
}


private fun testTokenEmbedding(): String {
    var module: Module? = null
    var tokenizer: HuggingFaceTokenizer? = null

    return try {
        val modelFile = File(filesDir, "models/model.pte")

        if (!modelFile.exists()) {
            return "ملف النموذج غير موجود"
        }

        tokenizer = HuggingFaceTokenizer.newInstance(
            assets.open("tokenizer.json"),
            java.util.Collections.emptyMap<String, String>()
        )

        val encoding = tokenizer.encode(
            "صف لي محتويات هذه الصورة باللغة العربية.",
            false,
            false
        )

        val ids = encoding.getIds()

        val idsTensor = Tensor.fromBlob(
            ids,
            longArrayOf(1, ids.size.toLong())
        )

        module = Module.load(
            modelFile.absolutePath,
            Module.LOAD_MODE_FILE,
            0
        )

        val output = module.execute(
            "token_embedding",
            EValue.from(idsTensor)
        )[0].toTensor()

        "نجح Token Embedding\n" +
        "Output Shape: ${output.shape().contentToString()}"

    } catch (e: Exception) {
        "فشل Token Embedding: ${e.message}"
    } finally {
        module?.close()
        tokenizer?.close()
    }
}

private fun testTextDecoder(): String {
    var module: Module? = null
    var tokenizer: HuggingFaceTokenizer? = null

    return try {
        val modelFile = File(filesDir, "models/model.pte")
        if (!modelFile.exists()) {
            return "ملف النموذج غير موجود"
        }

        tokenizer = HuggingFaceTokenizer.newInstance(
            assets.open("tokenizer.json"),
            java.util.Collections.emptyMap<String, String>()
        )

        val encoding = tokenizer.encode(
            "صف لي محتويات هذه الصورة باللغة العربية.",
            false,
            false
        )

        val ids = encoding.getIds()

        val idsTensor = Tensor.fromBlob(
            ids,
            longArrayOf(1, ids.size.toLong())
        )

        val positions = LongArray(ids.size) { it.toLong() }

        val positionsTensor = Tensor.fromBlob(
            positions,
            longArrayOf(positions.size.toLong())
        )

        module = Module.load(
            modelFile.absolutePath,
            Module.LOAD_MODE_FILE,
            0
        )

        val embeddings = module.execute(
            "token_embedding",
            EValue.from(idsTensor)
        )[0].toTensor()

        val logits = module.execute(
            "text_decoder",
            EValue.from(embeddings),
            EValue.from(positionsTensor)
        )[0].toTensor()

        "نجح تشغيل Text Decoder\n" +
        "Output Shape: ${logits.shape().contentToString()}"

    } catch (e: Exception) {
        "فشل Text Decoder: ${e.message}"
    } finally {
        module?.close()
        tokenizer?.close()
    }
}
private fun inspectCacheSettings(): String {
    var module: Module? = null

    return try {
        val modelFile = File(filesDir, "models/model.pte")

        if (!modelFile.exists()) {
            return "ملف النموذج غير موجود"
        }

        module = Module.load(
            modelFile.absolutePath,
            Module.LOAD_MODE_FILE,
            0
        )

        val kvCache = module.execute(
            "use_kv_cache"
        )[0].toBool()

        val sdpaCache = module.execute(
            "use_sdpa_with_kv_cache"
        )[0].toBool()

        "إعدادات النموذج:\n" +
        "use_kv_cache: $kvCache\n" +
        "use_sdpa_with_kv_cache: $sdpaCache"

    } catch (e: Exception) {
        "فشل فحص الإعدادات: ${e.message}"
    } finally {
        module?.close()
    }
}


private fun inspectEosResult(): String {
    var module: Module? = null

    return try {
        val modelFile = File(filesDir, "models/model.pte")

        if (!modelFile.exists()) {
            return "ملف النموذج غير موجود"
        }

        module = Module.load(
            modelFile.absolutePath,
            Module.LOAD_MODE_FILE,
            0
        )

        val report = StringBuilder()
        report.append("تقرير القيم الفعلية للنموذج\n\n")

        val boolMethods = listOf(
            "enable_dynamic_shape",
            "use_kv_cache",
            "use_sdpa_with_kv_cache"
        )

        val intMethods = listOf(
            "get_max_seq_len",
            "get_max_context_len",
            "get_vocab_size"
        )

        for (name in boolMethods) {
            val value = module.execute(name)[0].toBool()
            report.append("$name: $value\n")
        }

        for (name in intMethods) {
            val value = module.execute(name)[0].toInt()
            report.append("$name: $value\n")
        }

        val eos = module.execute("get_eos_ids")[0]
        report.append("\nget_eos_ids:\n")
        report.append(eos.toString())

        report.toString()

    } catch (e: Exception) {
        "فشل قراءة القيم: ${e.message}"
    } finally {
        module?.close()
    }
}


private fun inspectVisionPrompt(): String {
    var tokenizer: HuggingFaceTokenizer? = null

    return try {
        tokenizer = HuggingFaceTokenizer.newInstance(
            assets.open("tokenizer.json"),
            java.util.Collections.emptyMap<String, String>()
        )

        val prompt =
            "<|startoftext|><|im_start|>user\n" +
            "<image>صف لي محتويات هذه الصورة بالتفصيل باللغة العربية." +
            "<|im_end|>\n" +
            "<|im_start|>assistant\n"

        val encoding = tokenizer.encode(
            prompt,
            false,
            false
        )

        val ids = encoding.getIds()
        val imagePosition = ids.indexOf(396L)

        "نجح تجهيز قالب السؤال\n" +
        "عدد الرموز: ${ids.size}\n" +
        "موضع رمز الصورة: $imagePosition\n" +
        "معرّف رمز الصورة: 396\n" +
        "معرّف بداية النص: 1\n" +
        "الرموز:\n${ids.contentToString()}"

    } catch (e: Exception) {
        "فشل تجهيز السؤال: ${e.message}"
    } finally {
        tokenizer?.close()
    }
}



    inner class SenanBridge {
        @JavascriptInterface
fun chooseImage() {
    this@MainActivity.runOnUiThread {
        openImagePicker()
    }
}
@JavascriptInterface
fun chooseModel() {
    this@MainActivity.runOnUiThread {
        Toast.makeText(
            this@MainActivity,
            "وصل طلب استيراد النموذج",
            Toast.LENGTH_LONG
        ).show()

        openModelPicker()
    }
}
@JavascriptInterface
fun runTokenEmbeddingTest(): String {
    return this@MainActivity.testTokenEmbedding()
}

@JavascriptInterface
fun runTextDecoderTest(): String {
    return this@MainActivity.testTextDecoder()
}

@JavascriptInterface
fun inspectCacheSettingsFromApp(): String {
    return this@MainActivity.inspectCacheSettings()
}

  @JavascriptInterface
fun testVisionTensorFromApp(): String {
    return this@MainActivity.testVisionTensor()
}
   @JavascriptInterface
fun runVisionEncoderTest(): String {
    return this@MainActivity.testVisionEncoder()
}

@JavascriptInterface
fun inspectEosResultFromApp(): String {
    return this@MainActivity.inspectEosResult()
}

@JavascriptInterface
fun inspectVisionPromptFromApp(): String {
    return this@MainActivity.inspectVisionPrompt()
}

@JavascriptInterface
fun runMultimodalMergeTest(): String {
    return this@MainActivity.testMultimodalMerge()
}
    
        @JavascriptInterface
fun inspectModelMethods(): String {
    val modelFile = File(filesDir, "models/model.pte")

    if (!modelFile.exists()) {
        return """{"error":"ملف النموذج غير موجود"}"""
    }

    var module: Module? = null

    return try {
        module = Module.load(
            modelFile.absolutePath,
            Module.LOAD_MODE_FILE,
            0
        )

        val methods = JSONArray()

        for (name in module.getMethods()) {
            methods.put(name)
        }

        JSONObject().apply {
            put("success", true)
            put("methods", methods)
       put("schema", module.execute("get_model_schema")[0].toStr())
        }.toString()

    } catch (e: Exception) {
        JSONObject().apply {
            put("success", false)
            put("error", e.message ?: "خطأ غير معروف")
        }.toString()

    } finally {
        module?.close()
    }
}
        @JavascriptInterface
        fun getInstalledApps(): String {
            val apps = JSONArray()
            val manager = packageManager

            val installed = manager.getInstalledApplications(
                PackageManager.GET_META_DATA
            )

            for (app in installed) {
                val item = JSONObject()
                item.put(
                    "name",
                    manager.getApplicationLabel(app).toString()
                )
                item.put("packageName", app.packageName)
                apps.put(item)
            }

            return apps.toString()
        }

        @JavascriptInterface
        fun openApp(packageName: String): Boolean {
            return try {
                val intent = packageManager
                    .getLaunchIntentForPackage(packageName)

                if (intent != null) {
                    SenanAutomationService.targetPackage = packageName
                    startActivity(intent)
                    true
                } else {
                    false
                }
            } catch (e: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun openAccessibilitySettings() {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            )
        }

        @JavascriptInterface
        fun performAction(action: String, value: String) {
            SenanAutomationService.perform(action, value)
        }

        @JavascriptInterface
        fun approveAction() {
            SenanAutomationService.approvePendingAction()
        }

        @JavascriptInterface
        fun rejectAction() {
            SenanAutomationService.rejectPendingAction()
        }

        @JavascriptInterface
        fun getPendingAction(): String {
            return SenanAutomationService.pendingAction
        }

        @JavascriptInterface
        fun getPendingValue(): String {
            return SenanAutomationService.pendingValue
        }

        @JavascriptInterface
        fun setTargetApp(packageName: String) {
            SenanAutomationService.targetPackage = packageName
        }

        @JavascriptInterface
        fun getScanResult(): String {
            val packageName =
                SenanAutomationService.lastScanPackage

            val result =
                SenanAutomationService.lastScanResult

            if (packageName != "com.blockchainvault") {
                return "لم يتم العثور على قراءة جديدة من Pi Network.\nمصدر آخر قراءة: $packageName"
            }

            return "مصدر القراءة: Pi Network\n\n$result"
        }

        @JavascriptInterface
        fun schedule(
            delayMinutes: Int,
            action: String,
            value: String
        ) {
            TaskScheduler.schedule(
                this@MainActivity,
                delayMinutes,
                action,
                value
            )
        }

        @JavascriptInterface
        fun showMessage(message: String) {
            runOnUiThread {
                Toast.makeText(
                    this@MainActivity,
                    message,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
  
@JavascriptInterface
fun inspectTokenizerTokens(): String {
    var tokenizer: HuggingFaceTokenizer? = null

    return try {
        val root = JSONObject(
            this@MainActivity.assets.open("tokenizer.json")
                .bufferedReader()
                .use { it.readText() }
        )

        val names = listOf(
    "<|startoftext|>",
    "<|im_start|>",
    "<|im_end|>",
    "<image>",
    "<|image_start|>",
    "<|image_end|>",
    "<|img_thumbnail|>",
    "<|img_row_1_col_1|>",
    "<|img_row_1_col_2|>",
    "<|img_row_2_col_1|>",
    "<|img_row_2_col_2|>"
)

        val result = JSONObject()
        val added = root.optJSONArray("added_tokens")
        val vocab = root.optJSONObject("model")
            ?.optJSONObject("vocab")

        for (name in names) {
            var id = -1

            if (added != null) {
                for (i in 0 until added.length()) {
                    val item = added.optJSONObject(i) ?: continue
                    if (item.optString("content") == name) {
                        id = item.optInt("id", -1)
                        break
                    }
                }
            }

            if (id == -1 && vocab != null) {
                id = vocab.optInt(name, -1)
            }

            result.put(name, id)
        }

        // تحميل محرك الترميز من الملف المحلي
        tokenizer = HuggingFaceTokenizer.newInstance(
            this@MainActivity.assets.open("tokenizer.json"),
            java.util.Collections.emptyMap<String, String>()
        )

        // اختبار تحويل سؤال عربي إلى أرقام
        val sample = "صف لي محتويات هذه الصورة باللغة العربية."
        val encoding = tokenizer.encode(sample, false, false)

        val ids = JSONArray()
        for (id in encoding.getIds()) {
            ids.put(id)
        }

        val tokens = JSONArray()
        for (token in encoding.getTokens()) {
            tokens.put(token)
        }

        result.put("arabic_test", JSONObject().apply {
            put("text", sample)
            put("ids", ids)
            put("tokens", tokens)
            put("token_count", ids.length())
        })

        result.put("success", true)
        result.toString()

    } catch (e: Exception) {
        JSONObject().apply {
            put("success", false)
            put("error", e.toString())
        }.toString()
    } finally {
        tokenizer?.close()
    }
}
   @JavascriptInterface
fun describeSelectedImage() {
    runOnUiThread {
        webView.evaluateJavascript(
            "document.getElementById('imageDescriptionResult').textContent = 'بدأ تحليل الصورة...';",
            null
        )
        this@MainActivity.generateImageDescription()
    }
}
   
}


private fun encodeImages(
private fun encodeImages(tiles: List<FloatArray>): List<FloatArray> {
    val encodedImages = mutableListOf<FloatArray>()

    val modelFile = File(filesDir, "models/model.pte")
    if (!modelFile.exists()) {
        throw Exception("ملف النموذج غير موجود")
    }

    val module = org.pytorch.executorch.Module.load(
        modelFile.absolutePath,
        org.pytorch.executorch.Module.LOAD_MODE_FILE,
        0
    )

    try {
        for (imageData in tiles) {
            require(imageData.size == 3 * 512 * 512) {
                "حجم بيانات الصورة غير صحيح"
            }

            val inputTensor = org.pytorch.executorch.Tensor.fromBlob(
                imageData,
                longArrayOf(1, 3, 512, 512)
            )

            val result = module.execute(
                "vision_encoder",
                org.pytorch.executorch.EValue.from(inputTensor)
            )

            val output = result[0].toTensor().dataAsFloatArray

            require(output.size == 256 * 1024) {
                "حجم مخرجات مشفر الرؤية غير صحيح"
            }

            encodedImages.add(output)
        }
    } finally {
        module.close()
    }

    return encodedImages
}

private fun mergeEncodedImages(
    encodedImages: List<FloatArray>
): FloatArray {

    if (encodedImages.isEmpty()) {
        throw Exception("لا توجد صور مرمّزة")
    }

    val expectedSize = 256 * 1024

    encodedImages.forEachIndexed { index, image ->

        if (image.size != expectedSize) {
            throw Exception(
                "حجم مخرجات الصورة رقم ${index + 1} غير صحيح: ${image.size}"
            )
        }
    }

    val merged = FloatArray(
        encodedImages.size * expectedSize
    )

    var offset = 0

    for (image in encodedImages) {
        image.copyInto(
            merged,
            destinationOffset = offset
        )

        offset += image.size
    }

    return merged
}


private fun mergeMultimodalEmbeddings(
    textEmbeddings: FloatArray,
    encodedImages: List<FloatArray>,
    imagePositions: List<Int>
): MultimodalInput {

    val hiddenSize = 1024
    val imageTokenCount = 256

    if (textEmbeddings.size % hiddenSize != 0) {
        throw Exception("حجم تضمينات النص غير صحيح")
    }

    if (encodedImages.size != imagePositions.size) {
        throw Exception("عدد الصور لا يطابق عدد مواضعها")
    }

    val textLength = textEmbeddings.size / hiddenSize
    val merged = textEmbeddings.copyOf()
    val sortedImages = imagePositions.indices.sortedBy {
        imagePositions[it]
    }

    var previousEnd = -1
    val finalImagePositions = mutableListOf<Int>()

    for (imageIndex in sortedImages) {
        val position = imagePositions[imageIndex]
        val end = position + imageTokenCount

        if (position < 0 || end > textLength || position < previousEnd) {
            throw Exception("موضع رموز الصورة غير صحيح")
        }

        val image = encodedImages[imageIndex]

        if (image.size != imageTokenCount * hiddenSize) {
            throw Exception("شكل تضمينات الصورة غير صحيح")
        }

        image.copyInto(
            merged,
            position * hiddenSize
        )

        finalImagePositions.add(position)
        previousEnd = end
    }

    return MultimodalInput(
        embeddings = merged,
        sequenceLength = textLength,
        hiddenSize = hiddenSize,
        imagePositions = finalImagePositions
    )
}

private fun encodeTextTokens(
    module: org.pytorch.executorch.Module,
    tokenIds: LongArray
): FloatArray {

    if (tokenIds.isEmpty()) {
        throw Exception("قائمة رموز النص فارغة")
    }

    val inputTensor = org.pytorch.executorch.Tensor.fromBlob(
        tokenIds,
        longArrayOf(1, tokenIds.size.toLong())
    )

    val result = module.execute(
        "token_embedding",
        org.pytorch.executorch.EValue.from(inputTensor)
    )

    val outputTensor = result[0].toTensor()

    val expectedSize = tokenIds.size * 1024

    val embeddings = outputTensor.dataAsFloatArray

    if (embeddings.size != expectedSize) {
        throw Exception(
            "حجم تضمينات النص غير متوقع: ${embeddings.size}"
        )
    }

    return embeddings
}

private fun getImageTokenCount(
    width: Int,
    height: Int
): Int {

    val factor = 32

    require(width > 0 && height > 0)

    require(width % factor == 0 && height % factor == 0) {
        "أبعاد الصورة يجب أن تكون من مضاعفات $factor"
    }

    return (width / factor) * (height / factor)
}
private fun findImageTokenPositions(tokenIds: LongArray): List<Int> {
    val imageTokenId = 396L
    return tokenIds.indices.filter {
        tokenIds[it] == imageTokenId
    }
}
private fun findImageBlockPositions(
    tokenIds: LongArray
): List<Int> {

    val imageTokenId = 396L
    val positions = mutableListOf<Int>()

    var i = 0

    while (i < tokenIds.size) {

        if (tokenIds[i] == imageTokenId) {
            val start = i
            var count = 0

            while (i < tokenIds.size &&
                tokenIds[i] == imageTokenId
            ) {
                count++
                i++
            }

            if (count != 256) {
                throw Exception(
                    "عدد رموز الصورة غير صحيح: $count"
                )
            }

            positions.add(start)
        } else {
            i++
        }
    }

    return positions
}
}
