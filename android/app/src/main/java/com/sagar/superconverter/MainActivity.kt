package com.sagar.superconverter

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.os.Bundle
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.core.app.NotificationCompat
import androidx.webkit.WebViewAssetLoader
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<android.net.Uri>>? = null
    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        filePathCallback?.onReceiveValue(uris.toTypedArray())
        filePathCallback = null
    }
    private val appUrl = "https://sagar7869.github.io/super-converter-sagar/"
    private val assetLoader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    private var scannerStarting = false
    private var pendingScanPdfUri: android.net.Uri? = null
    private var pendingNotification: Pair<String, String>? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingNotification
        pendingNotification = null
        if (granted && pending != null) postDownloadNotification(pending.first, pending.second)
    }

    private val scannerLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        scannerStarting = false
        if (result.resultCode != RESULT_OK) {
            notifyWeb("scanCancelled", "{}")
            return@registerForActivityResult
        }
        try {
            val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pdfUri = scan?.pdf?.uri
            if (pdfUri == null) {
                notifyWeb("scanFailed", JSONObject.quote("No PDF was returned by the scanner."))
                return@registerForActivityResult
            }
            val pages = scan.pages.orEmpty()
            // Keep the scanner PDF in temporary app-owned storage. Do not publish it
            // to Downloads until the user reviews thumbnails and taps Save as PDF.
            webView.evaluateJavascript(
                "(function(){var p=document.getElementById('panel-jpgpdf');return p&&!p.classList.contains('hidden')?'jpgpdf':'scan';})()"
            ) { panelValue ->
                try {
                    val activePanel = panelValue?.trim('"') ?: "scan"
                    pendingScanPdfUri = if (activePanel == "scan") pdfUri else null
                    pages.forEachIndexed { index, page ->
                        try {
                            val pagePayload = JSONObject()
                                .put("index", index + 1)
                                .put("total", pages.size)
                                .put("dataUrl", pageImageDataUrl(page.imageUri))
                            notifyWeb("scanPage", pagePayload.toString())
                        } catch (pageError: Exception) {
                            android.util.Log.w("SuperConverter", "Could not return scanned page ${index + 1}", pageError)
                        }
                    }
                    val payload = JSONObject()
                        .put("name", "Scanned pages ready")
                        .put("uri", "")
                        .put("location", "Not saved yet")
                        .put("pages", scan.pdf?.pageCount ?: pages.size)
                        .put("importedPages", pages.size)
                        .put("targetPanel", activePanel)
                    notifyWeb("scanCompleted", payload.toString())
                } catch (error: Exception) {
                    notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Unable to finish scan."))
                }
            }
        } catch (error: Exception) {
            notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Unable to save scanned PDF."))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(11, 17, 32)
        window.navigationBarColor = Color.rgb(11, 17, 32)
        webView = WebView(this)
        webView.setBackgroundColor(Color.rgb(11, 17, 32))
        webView.overScrollMode = WebView.OVER_SCROLL_NEVER
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        // Android's document picker returns user-granted content:// URIs.
        // WebView must be allowed to read those selected documents.
        webView.settings.allowContentAccess = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = false
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<android.net.Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                // The Smart Scan camera input has capture="environment". Route it to
                // ML Kit instead of Android's document picker (which looks like file selection).
                if (fileChooserParams?.isCaptureEnabled == true) {
                    // Complete the current WebView chooser request before opening the
                    // native scanner; otherwise the input can remain locked after one scan.
                    filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = null
                    startDocumentScanner()
                    return true
                }
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                val types = fileChooserParams?.acceptTypes
                    ?.flatMap { it.split(",") }
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.toTypedArray()
                    ?.takeIf { it.isNotEmpty() } ?: arrayOf("*/*")
                return try {
                    filePickerLauncher.launch(types)
                    true
                } catch (error: Exception) {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
                    ?: super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return !(url.startsWith("https://sagar7869.github.io/super-converter-sagar/") ||
                    url.startsWith("https://appassets.androidplatform.net/assets/"))
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (url.startsWith(appUrl)) {
                    view.evaluateJavascript(
                        """
                        (function(){
                          var scan=document.getElementById('panel-scan');
                          if(scan&&!document.getElementById('native-scan-status')){
                            var s=document.createElement('div');
                            s.id='native-scan-status';s.className='tool-desc';
                            s.setAttribute('role','status');s.setAttribute('aria-live','polite');
                            s.style.marginTop='8px';
                            var camera=scan.querySelector('.camera-box');
                            if(camera)camera.insertAdjacentElement('afterend',s);else scan.appendChild(s);
                          }
                          // Always open the native multi-page scanner from the camera button.
                          // This avoids WebView deciding to show a one-file picker instead.
                          function bindNativeScannerButton(button,fallbackInputId){
                            if(!button||button.dataset.nativeScannerBound)return;
                            button.dataset.nativeScannerBound='1';
                            button.removeAttribute('onclick');
                            button.addEventListener('click',function(event){
                              event.preventDefault();
                              if(window.SuperConverterNative&&typeof window.SuperConverterNative.postMessage==='function'){
                                window.SuperConverterNative.postMessage('launchScanner');
                              }else{
                                var input=document.getElementById(fallbackInputId);
                                if(input)input.click();
                              }
                            });
                          }
                          if(scan)bindNativeScannerButton(scan.querySelector('.camera-box[onclick*="camera-input"]'),'camera-input');
                          var jpgPanel=document.getElementById('panel-jpgpdf');
                          if(jpgPanel)bindNativeScannerButton(jpgPanel.querySelector('.jpgpdf-camera-btn'),'jpgpdf-camera-input');
                          // Keep the Android WebView visually stable instead of flashing
                          // entrance/shimmer animations while the published page initializes.
                          if(!document.getElementById('android-stable-ui-style')){
                            var stableStyle=document.createElement('style');
                            stableStyle.id='android-stable-ui-style';
                            stableStyle.textContent='html,body{background-color:#0b1120!important;transition:none!important} .tool-card,.panel,.options-panel,.extra-drop,.camera-box,.save-box,.output-modal-box{animation:none!important;transition:box-shadow .18s ease,border-color .18s ease!important} .drop-zone:before,.extra-drop:before{animation:none!important;opacity:0!important}';
                            document.head.appendChild(stableStyle);
                          }
                          // Published web UI may be older than this APK. Override only
                          // Smart Scan save so Next previews pages and Save asks for a name.
                          window.saveScannedPDF=async function(){
                            if(!window.scannedPages||!window.scannedPages.length){alert('Please scan at least one page.');return;}
                            var filename=await window.v16AskName('Save Scanned PDF','Enter the file name for your scanned PDF.','HD_Scanned_Document');
                            if(!filename)return;
                            var btn=document.getElementById('save-pdf-btn');
                            if(btn){btn.disabled=true;btn.innerText='Saving PDF…';}
                            var status=document.getElementById('native-scan-status');
                            if(status)status.innerText='Saving '+filename+'.pdf to Downloads…';
                            try{window.SuperConverterNative.postMessage('saveScannedPdf:'+filename);}
                            catch(error){
                              if(btn){btn.disabled=false;btn.innerText='💾 SAVE AS PDF';}
                              if(status)status.innerText='Save failed: '+(error.message||error);
                            }
                          };
                          // Older published web pages only receive the final native PDF
                          // callback. Bridge each JPEG page into the existing thumbnail/PDF flow.
                          if(!window.__nativeScanPageHandlerV2){
                            var previous=window.SuperConverterNativeResult;
                            window.SuperConverterNativeResult=function(type,data){
                              var status=document.getElementById('native-scan-status');
                              if(type==='scanPage'&&data&&data.dataUrl){
                                try{
                                  var encoded=data.dataUrl.split(',')[1]||'';
                                  var binary=atob(encoded),bytes=new Uint8Array(binary.length);
                                  for(var i=0;i<binary.length;i++)bytes[i]=binary.charCodeAt(i);
                                  var jpgPanel=document.getElementById('panel-jpgpdf');
                                  var isJpgPanel=jpgPanel&&!jpgPanel.classList.contains('hidden');
                                  var blob=new Blob([bytes],{type:'image/jpeg'});
                                  if(isJpgPanel&&typeof addJpgPdfCameraPhoto==='function'){
                                    var file=new File([blob],'Scanned_Page_'+(data.index||Date.now())+'.jpg',{type:'image/jpeg',lastModified:Date.now()});
                                    addJpgPdfCameraPhoto([file]);
                                    var jpgStatus=document.getElementById('jpgpdf-status');
                                    if(jpgStatus)jpgStatus.innerText='Importing scanned photos… '+(data.index||'')+'/'+(data.total||'');
                                  }else{
                                    var pageUrl=URL.createObjectURL(blob);
                                    if(typeof scannedPages!=='undefined')scannedPages.push(pageUrl);
                                    if(typeof renderPages==='function')renderPages();
                                    if(status)status.innerText='Importing scanned pages… '+(data.index||'')+'/'+(data.total||'');
                                  }
                                }catch(error){
                                  var jpgStatus=document.getElementById('jpgpdf-status');
                                  if(jpgStatus)jpgStatus.innerText='Could not import scan photo: '+(error.message||error);
                                  else if(status)status.innerText='Could not import scan preview: '+(error.message||error);
                                }
                                return;
                              }
                              if(type==='scanCompleted'&&data){
                                var jpgPanelDone=document.getElementById('panel-jpgpdf');
                                var isJpgDone=data.targetPanel==='jpgpdf'||(jpgPanelDone&&!jpgPanelDone.classList.contains('hidden'));
                                if(isJpgDone){
                                  if(typeof extraStatus==='function')extraStatus('jpgpdf','✓ '+(data.importedPages||0)+' scanned photo(s) added. Review the image list and create the PDF.');
                                  return;
                                }
                                if(typeof previous==='function')previous(type,data);
                                if(typeof renderPages==='function')renderPages();
                                var count=(typeof scannedPages!=='undefined')?scannedPages.length:0;
                                if(status)status.innerText='✓ '+count+' page(s) ready. Review thumbnails, scan more pages, then tap SAVE AS PDF. Nothing has been saved yet.';
                                return;
                              }
                              if(type==='scanFailed'){
                                var jpgFail=document.getElementById('panel-jpgpdf');
                                if(jpgFail&&!jpgFail.classList.contains('hidden')){if(typeof extraStatus==='function')extraStatus('jpgpdf','❌ Scanner error: '+String(data||'Please try again.'));return;}
                                if(status)status.innerText='Scanner/save error: '+String(data||'Please try again.');
                                var saveBtn=document.getElementById('save-pdf-btn');
                                if(saveBtn){saveBtn.disabled=false;saveBtn.innerText='💾 SAVE AS PDF';}
                                return;
                              }
                              if(type==='scanCancelled'){
                                var jpgCancel=document.getElementById('panel-jpgpdf');
                                if(jpgCancel&&!jpgCancel.classList.contains('hidden')){if(typeof extraStatus==='function')extraStatus('jpgpdf','Scan cancelled.');return;}
                                if(status)status.innerText='Scan cancelled. You can start a new scan anytime.';
                                return;
                              }
                              if(type==='scanSaved'){
                                if(status)status.innerText='✓ '+(data.name||'Scanned PDF')+' saved in '+(data.location||'Downloads')+'. A notification will appear if notifications are allowed.';
                                var savedBtn=document.getElementById('save-pdf-btn');
                                if(savedBtn){savedBtn.disabled=false;savedBtn.innerText='💾 SAVE AS PDF';}
                                return;
                              }
                              if(typeof previous==='function')previous(type,data);
                            };
                            window.__nativeScanPageHandlerV2=true;
                          }
                          if(!document.getElementById('tab-pdfeditor-native')){
                            var g=document.querySelector('.tool-grid');
                            if(g){
                              var b=document.createElement('button');
                              b.id='tab-pdfeditor-native';b.className='tool-card';b.type='button';
                              b.textContent='✏️ Edit PDF';
                              b.addEventListener('click',function(){location.href='https://appassets.androidplatform.net/assets/pdf-editor.html'});
                              g.appendChild(b);
                            }
                          }
                        })();
                        """.trimIndent(),
                        null
                    )
                }
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(
                webView,
                "SuperConverterNative",
                setOf("https://sagar7869.github.io", "https://appassets.androidplatform.net")
            ) { _, message, sourceOrigin, isMainFrame, _ ->
                if (isMainFrame && sourceOrigin.host == "sagar7869.github.io") {
                    when {
                        message.data == "launchScanner" -> runOnUiThread { startDocumentScanner() }
                        message.data?.startsWith("saveScannedPdf:") == true -> {
                            val requestedName = message.data.orEmpty().removePrefix("saveScannedPdf:")
                            runOnUiThread { savePendingScannedPdf(requestedName) }
                        }
                    }
                }
            }
        }
        setContentView(webView)
        webView.loadUrl(appUrl)
    }

    private fun startDocumentScanner() {
        if (scannerStarting) return
        scannerStarting = true
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(100)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG
            )
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()

        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(this)
            .addOnSuccessListener { intentSender ->
                try {
                    scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                } catch (error: Exception) {
                    scannerStarting = false
                    notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Scanner could not start."))
                }
            }
            .addOnFailureListener { error ->
                scannerStarting = false
                notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Scanner could not start."))
            }
    }

    // Return a memory-bounded JPEG preview to the web app so it can render page
    // thumbnails and let the user re-create/export a PDF from the scanned pages.
    private fun pageImageDataUrl(uri: android.net.Uri): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: error("Could not read scanned page image.")
        val maxSide = 1800
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
        val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Could not decode scanned page image.")
        val scaled = if (maxOf(bitmap.width, bitmap.height) > maxSide) {
            val factor = maxSide.toFloat() / maxOf(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * factor).toInt().coerceAtLeast(1),
                (bitmap.height * factor).toInt().coerceAtLeast(1), true).also { if (it !== bitmap) bitmap.recycle() }
        } else bitmap
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 86, output)
        scaled.recycle()
        return "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }

    private data class SavedPdf(val name: String, val uri: String, val location: String)

    private fun savePdfToDownloads(sourceUri: android.net.Uri, requestedName: String): SavedPdf {
        val cleanBase = requestedName.trim().replace(Regex("[\\\\/:*?\\\"<>|]"), "_").removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Scanned_Document" }
        val name = "$cleanBase.pdf"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/Super Converter")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val destination = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create the PDF in Downloads.")
            try {
                val input = contentResolver.openInputStream(sourceUri) ?: error("Could not read scanned PDF.")
                input.use { source ->
                    contentResolver.openOutputStream(destination)?.use { output -> source.copyTo(output) }
                        ?: error("Could not write scanned PDF.")
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(destination, values, null, null)
                return SavedPdf(name, destination.toString(), "Downloads / Super Converter")
            } catch (error: Exception) {
                contentResolver.delete(destination, null, null)
                throw error
            }
        }
        // Android 5–9 fallback: app-specific storage, without broad file permissions.
        val folder = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Super Converter")
        if (!folder.exists() && !folder.mkdirs()) error("Could not create the app download folder.")
        val file = File(folder, name)
        val input = contentResolver.openInputStream(sourceUri) ?: error("Could not read scanned PDF.")
        input.use { source -> FileOutputStream(file).use { output -> source.copyTo(output) } }
        return SavedPdf(name, android.net.Uri.fromFile(file).toString(), "App storage / Downloads / Super Converter")
    }

    private fun savePendingScannedPdf(requestedName: String) {
        val source = pendingScanPdfUri
        if (source == null) {
            notifyWeb("scanFailed", JSONObject.quote("Scanned PDF is no longer available. Please scan again."))
            return
        }
        try {
            val saved = savePdfToDownloads(source, requestedName)
            pendingScanPdfUri = null
            val payload = JSONObject()
                .put("name", saved.name)
                .put("uri", saved.uri)
                .put("location", saved.location)
            notifyWeb("scanSaved", payload.toString())
            postDownloadNotification(saved.name, saved.location)
        } catch (error: Exception) {
            notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Could not save the scanned PDF."))
        }
    }

    private fun postDownloadNotification(name: String, location: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotification = name to location
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        val manager = getSystemService(NotificationManager::class.java)
        val channelId = "super_converter_downloads"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Downloads", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 4102, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download complete")
            .setContentText("$name saved in $location")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name saved in $location"))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (_: SecurityException) {
            // The PDF is already saved even if notification permission is denied.
        }
    }

    private fun notifyWeb(callback: String, json: String) {
        runOnUiThread {
            if (::webView.isInitialized) {
                webView.evaluateJavascript(
                    "window.SuperConverterNativeResult && window.SuperConverterNativeResult('" + callback + "', " + json + ");",
                    null
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
