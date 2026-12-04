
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
class MainActivity : Activity() {

    private lateinit var webView: WebView

    private val MODEL_PICKER_REQUEST = 1001
    private val TOKENIZER_PICKER_REQUEST = 1002
private val TOKENIZER_CONFIG_PICKER_REQUEST = 1003
private val MODEL_CONFIG_PICKER_REQUEST = 1004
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
        webView.loadUrl("file:///android_asset/index.html")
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

    inner class SenanBridge {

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
    }
}
