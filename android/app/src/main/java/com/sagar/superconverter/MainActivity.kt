package com.sagar.superconverter

import android.content.ContentValues
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import android.app.DownloadManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import java.io.FileInputStream
import java.io.InputStream
import android.view.ViewGroup
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.FrameLayout
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.MobileAds

class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var appRoot: LinearLayout
    private lateinit var adContainer: FrameLayout
    private var bannerAdView: AdView? = null
    private var adsSdkReady = false
    private var bannerAdLoaded = false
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
    private var updateDownloadId: Long = -1L
    private var pendingUpdateUri: Uri? = null
    private var updateInstallRequested = false
    private var updateReceiver: BroadcastReceiver? = null
    private val scannerLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) {
            scannerStarting = false
            notifyWeb("scanCancelled", "{}")
            return@registerForActivityResult
        }
        try {
            val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pages = scan?.pages.orEmpty()
            // Keep the scanner locked until every page has reached WebView. Serial
            // delivery avoids queuing several large base64 images at once.
            webView.evaluateJavascript(
                "(function(){var p=document.getElementById('panel-jpgpdf');return p&&!p.classList.contains('hidden')?'jpgpdf':'scan';})()"
            ) { panelValue ->
                val activePanel = panelValue?.trim('"') ?: "scan"
                pendingScanPdfUri = null
                val totalPages = pages.size
                if (totalPages <= 0) {
                    scannerStarting = false
                    notifyWeb("scanFailed", JSONObject.quote("The scanner returned no page images. Please try scanning again."))
                    return@evaluateJavascript
                }
                fun deliverPage(index: Int) {
                    if (index >= totalPages) {
                        val payload = JSONObject()
                            .put("name", "Scanned pages ready")
                            .put("uri", "")
                            .put("location", "Not saved yet")
                            .put("pages", totalPages)
                            .put("importedPages", totalPages)
                            .put("targetPanel", activePanel)
                        notifyWeb("scanCompleted", payload.toString())
                        scannerStarting = false
                        return
                    }
                    Thread {
                        try {
                            val preview = pageImageDataUrl(pages[index].imageUri)
                            val pagePayload = JSONObject()
                                .put("index", index + 1)
                                .put("total", totalPages)
                                .put("dataUrl", preview)
                            runOnUiThread {
                                if (!::webView.isInitialized || isFinishing) {
                                    scannerStarting = false
                                    return@runOnUiThread
                                }
                                webView.evaluateJavascript(
                                    "window.SuperConverterNativeResult && window.SuperConverterNativeResult('scanPage', ${pagePayload});"
                                ) {
                                    deliverPage(index + 1)
                                }
                            }
                        } catch (pageError: Exception) {
                            android.util.Log.e("SuperConverter", "Could not render scanned page ${index + 1}", pageError)
                            runOnUiThread {
                                scannerStarting = false
                                notifyWeb("scanFailed", JSONObject.quote(pageError.message ?: "Unable to import scanned page."))
                            }
                        }
                    }.start()
                }
                deliverPage(0)
            }
        } catch (error: Exception) {
            scannerStarting = false
            android.util.Log.e("SuperConverter", "Document scanner result processing failed", error)
            notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Unable to finish scan."))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != updateDownloadId) return
                val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                val query = DownloadManager.Query().setFilterById(id)
                manager.query(query)?.use { cursor ->
                    if (!cursor.moveToFirst()) {
                        notifyWeb("appUpdateError", JSONObject.quote("The update download could not be verified."))
                        return
                    }
                    val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val status = if (statusIndex >= 0) cursor.getInt(statusIndex) else -1
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        pendingUpdateUri = manager.getUriForDownloadedFile(id)
                        if (pendingUpdateUri != null) notifyWeb("appUpdateDownloaded", JSONObject.quote("APK downloaded"))
                        else notifyWeb("appUpdateError", JSONObject.quote("Downloaded APK could not be opened."))
                    } else {
                        val reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                        val reason = if (reasonIndex >= 0) cursor.getInt(reasonIndex) else 0
                        notifyWeb("appUpdateError", JSONObject.quote("Download failed (code $reason). Please retry."))
                    }
                }
            }
        }
        val updateFilter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(updateReceiver, updateFilter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(updateReceiver, updateFilter)
        }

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
                val requested = request.url
                val requestedPath = requested.path.orEmpty()
                // Keep the GitHub Pages origin for Google Identity while serving
                // same-origin vendor URLs from APK assets (including Web Workers/WASM).
                if (requested.host == "sagar7869.github.io" &&
                    requestedPath.startsWith("/super-converter-sagar/vendor/")
                ) {
                    val assetPath = requestedPath.substringAfter("/super-converter-sagar/")
                    val localUrl = android.net.Uri.parse("https://appassets.androidplatform.net/assets/$assetPath")
                    return assetLoader.shouldInterceptRequest(localUrl)
                }
                return assetLoader.shouldInterceptRequest(requested)
                    ?: super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return !(url.startsWith("https://sagar7869.github.io/super-converter-sagar/") ||
                    url.startsWith("https://appassets.androidplatform.net/assets/"))
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (::adContainer.isInitialized && !url.startsWith(appUrl)) {
                    adContainer.visibility = android.view.View.GONE
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (url.startsWith(appUrl)) {
                    runOnUiThread { if (::adContainer.isInitialized) adContainer.visibility = if (bannerAdLoaded) android.view.View.VISIBLE else android.view.View.GONE }
                    // The APK loads the exact nextgen-platform UI bundled with this build.
                    // Only add the native PDF Editor shortcut here; Smart Scan callbacks
                    // and its review/save controls are implemented by that bundled page.
                    view.evaluateJavascript(
                        """
                        (function(){
                          if(!document.getElementById('tab-pdfeditor-native')){
                            var grid=document.querySelector('.tool-grid');
                            if(grid){
                              var button=document.createElement('button');
                              button.id='tab-pdfeditor-native';
                              button.className='tool-card';
                              button.type='button';
                              button.textContent='✏️ Edit PDF';
                              button.addEventListener('click',function(){
                                location.href='https://appassets.androidplatform.net/assets/pdf-editor.html';
                              });
                              grid.appendChild(button);
                            }
                          }
                          document.documentElement.classList.add('android-native-shell');
                          if(!document.getElementById('android-stable-ui-style')){
                            var style=document.createElement('style');
                            style.id='android-stable-ui-style';
                            style.textContent='html,body{background-color:#0b1120!important;transition:none!important} .tool-card,.panel,.options-panel,.extra-drop,.smart-scan-actions button,.save-box,.output-modal-box{animation:none!important;transition:box-shadow .18s ease,border-color .18s ease!important} .drop-zone:before,.extra-drop:before{animation:none!important;opacity:0!important}';
                            document.head.appendChild(style);
                          }
                        })();
                        """.trimIndent(),
                        null
                    )
                    val installedInfo = packageManager.getPackageInfo(packageName, 0)
                    val installedVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        installedInfo.longVersionCode
                    } else {
                        @Suppress("DEPRECATION")
                        installedInfo.versionCode.toLong()
                    }
                    val installedVersionName = JSONObject.quote(installedInfo.versionName ?: "unknown")
                    view.evaluateJavascript(
                        "window.__SC_NATIVE_APP_VERSION={versionCode:$installedVersionCode,versionName:$installedVersionName};window.__SC_CHECK_UPDATES&&window.__SC_CHECK_UPDATES();",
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
                if (isMainFrame && (sourceOrigin.host == "sagar7869.github.io" || sourceOrigin.host == "appassets.androidplatform.net")) {
                    when {
                        message.data == "launchScanner" -> runOnUiThread { startDocumentScanner() }
                        message.data?.startsWith("downloadAppUpdate|") == true -> {
                            val parts = message.data.orEmpty().split("|", limit = 3)
                            if (parts.size == 3) runOnUiThread { startAppUpdate(parts[1], parts[2]) }
                            else notifyWeb("appUpdateError", JSONObject.quote("Invalid update download request."))
                        }
                        message.data == "installAppUpdate" -> runOnUiThread { installPendingAppUpdate() }
                        message.data?.startsWith("saveScannedPdf:") == true -> {
                            val requestedName = message.data.orEmpty().removePrefix("saveScannedPdf:")
                            runOnUiThread { savePendingScannedPdf(requestedName) }
                        }
                        message.data?.startsWith("saveGeneratedPdf:") == true -> {
                            val payload = message.data.orEmpty().removePrefix("saveGeneratedPdf:")
                            val separator = payload.indexOf('|')
                            if (separator > 0 && separator < payload.lastIndex) {
                                val requestedName = payload.substring(0, separator)
                                val encodedPdf = payload.substring(separator + 1)
                                runOnUiThread { saveGeneratedPdf(encodedPdf, requestedName) }
                            } else {
                                notifyWeb("scanFailed", JSONObject.quote("Could not read the generated PDF data. Please try saving again."))
                            }
                        }
                    }
                }
            }
        }
        appRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        webView.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        adContainer = FrameLayout(this).apply {
            visibility = android.view.View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setBackgroundColor(Color.rgb(11, 17, 32))
            minimumHeight = (50 * resources.displayMetrics.density).toInt()
        }
        appRoot.addView(webView)
        appRoot.addView(adContainer)
        setContentView(appRoot)
        Thread {
            try {
                MobileAds.initialize(this) {
                    runOnUiThread {
                        adsSdkReady = true
                        loadHomeBannerAd()
                    }
                }
            } catch (error: Exception) {
                android.util.Log.w("SuperConverterAds", "Mobile Ads SDK initialization failed", error)
            }
        }.start()
        val bundledHtml = assets.open("index.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        webView.loadDataWithBaseURL(appUrl, bundledHtml, "text/html", "UTF-8", null)
    }

    private fun loadHomeBannerAd() {
        if (!adsSdkReady || !::adContainer.isInitialized || bannerAdView != null || isFinishing) return
        try {
            val adView = AdView(this)
            adView.adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
            val widthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt().coerceAtLeast(1)
            adView.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, widthDp))
            adView.adListener = object : com.google.android.gms.ads.AdListener() {
                override fun onAdFailedToLoad(error: com.google.android.gms.ads.LoadAdError) {
                    android.util.Log.w("SuperConverterAds", "Banner failed to load: ${error.code} ${error.message}")
                    adContainer.visibility = android.view.View.GONE
                }
                override fun onAdLoaded() {
                    bannerAdLoaded = true
                    if (::adContainer.isInitialized && webView.url?.startsWith(appUrl) == true) {
                        adContainer.visibility = android.view.View.VISIBLE
                    }
                }
            }
            bannerAdView = adView
            adContainer.removeAllViews()
            adContainer.addView(adView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ))
            adView.loadAd(AdRequest.Builder().build())
        } catch (error: Exception) {
            android.util.Log.w("SuperConverterAds", "Could not create banner ad", error)
            adContainer.visibility = android.view.View.GONE
        }
    }

    private fun startAppUpdate(url: String, filename: String) {
        try {
            val parsed = Uri.parse(url)
            if (parsed.scheme != "https" || parsed.host !in setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")) {
                error("Update URL is not an approved secure GitHub download.")
            }
            val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100).ifBlank { "Super-Converter-update.apk" }
            val request = DownloadManager.Request(parsed)
                .setTitle("Super Converter update")
                .setDescription("Downloading the app update")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, safeName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            updateDownloadId = manager.enqueue(request)
            pendingUpdateUri = null
            notifyWeb("appUpdateDownloadStarted", JSONObject.quote("Download started"))
        } catch (error: Exception) {
            notifyWeb("appUpdateError", JSONObject.quote(error.message ?: "Could not start the update download."))
        }
    }

    private fun installPendingAppUpdate() {
        val uri = pendingUpdateUri
        if (uri == null) {
            notifyWeb("appUpdateError", JSONObject.quote("Download the update first."))
            return
        }
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            updateInstallRequested = true
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (error: Exception) {
                notifyWeb("appUpdateError", JSONObject.quote("Allow app installs from this source in Android Settings, then tap Install Update again."))
            }
            return
        }
        try {
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
            updateInstallRequested = false
        } catch (error: Exception) {
            notifyWeb("appUpdateError", JSONObject.quote(error.message ?: "Android could not open the installer."))
        }
    }

    override fun onResume() {
        super.onResume()
        if (updateInstallRequested && pendingUpdateUri != null &&
            (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls())
        ) {
            installPendingAppUpdate()
        }
    }

    private fun startDocumentScanner() {
        if (scannerStarting) return
        scannerStarting = true
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            // JPEG-only output avoids the Google Play services PDF+JPEG
            // dual-export path; the app builds the final PDF locally from reviewed pages.
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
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

    private fun readBounded(input: InputStream, maxBytes: Int = 32 * 1024 * 1024): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) {
                error("Scanner preview image is too large to decode safely; the PDF preview will be used instead.")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    // Return a memory-bounded JPEG preview to the web app so it can render page
    // thumbnails and let the user re-create/export a PDF from the scanned pages.
    private fun pageImageDataUrl(uri: android.net.Uri): String {
        // Read the provider-backed scanner URI once. Some ML Kit content providers
        // do not reliably support opening the same temporary URI twice.
        val imageBytes = try {
            contentResolver.openInputStream(uri)?.use { readBounded(it) }
                ?: contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    FileInputStream(descriptor.fileDescriptor).use { readBounded(it) }
                }
                ?: error("Scanner image URI returned no readable data.")
        } catch (streamError: Exception) {
            try {
                contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    FileInputStream(descriptor.fileDescriptor).use { readBounded(it) }
                } ?: throw streamError
            } catch (descriptorError: Exception) {
                throw IllegalStateException(
                    "Scanner image could not be opened within the safe preview limit.",
                    descriptorError
                )
            }
        }
        if (imageBytes.isEmpty()) error("Scanner returned an empty page image.")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            error("Scanner page image is not a readable image.")
        }
        val maxSide = 1800
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
        val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, options)
            ?: error("Could not decode scanned page image.")
        val scaled = try {
            if (maxOf(bitmap.width, bitmap.height) > maxSide) {
                val factor = maxSide.toFloat() / maxOf(bitmap.width, bitmap.height)
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * factor).toInt().coerceAtLeast(1),
                    (bitmap.height * factor).toInt().coerceAtLeast(1), true).also {
                    if (it !== bitmap) bitmap.recycle()
                }
            } else bitmap
        } catch (error: Exception) {
            bitmap.recycle()
            throw error
        }
        val output = ByteArrayOutputStream()
        try {
            scaled.compress(Bitmap.CompressFormat.JPEG, 86, output)
        } finally {
            scaled.recycle()
        }
        return "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }

    // Render a review thumbnail from the scanner PDF if ML Kit did not return
    // JPEG page URIs. This keeps the review/Save workflow available on all devices.
    private fun pdfPageImageDataUrl(pdfUri: android.net.Uri, pageIndex: Int): String {
        val descriptor = contentResolver.openFileDescriptor(pdfUri, "r")
            ?: error("Could not open the scanned PDF for preview.")
        descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) error("Scanned PDF page is unavailable.")
                val page = renderer.openPage(pageIndex)
                try {
                    val targetWidth = 1400
                    val ratio = targetWidth.toFloat() / page.width.toFloat()
                    val targetHeight = (page.height * ratio).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val output = ByteArrayOutputStream()
                    try {
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 86, output)
                    } finally {
                        bitmap.recycle()
                    }
                    return "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                } finally {
                    page.close()
                }
            }
        }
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

    private fun savePdfBytesToDownloads(pdfBytes: ByteArray, requestedName: String): SavedPdf {
        val cleanBase = requestedName.trim().replace(Regex("[\\\\/:*?\\\"<>|]"), "_")
            .removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Scanned_Document" }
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
                contentResolver.openOutputStream(destination)?.use { output -> output.write(pdfBytes) }
                    ?: error("Could not write the generated PDF.")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(destination, values, null, null)
                return SavedPdf(name, destination.toString(), "Downloads / Super Converter")
            } catch (error: Exception) {
                contentResolver.delete(destination, null, null)
                throw error
            }
        }
        val folder = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Super Converter")
        if (!folder.exists() && !folder.mkdirs()) error("Could not create the app download folder.")
        val file = File(folder, name)
        FileOutputStream(file).use { output -> output.write(pdfBytes) }
        return SavedPdf(name, android.net.Uri.fromFile(file).toString(), "App storage / Downloads / Super Converter")
    }

    private fun saveGeneratedPdf(encodedPdf: String, requestedName: String) {
        try {
            val pdfBytes = Base64.decode(encodedPdf, Base64.DEFAULT)
            if (pdfBytes.isEmpty() || pdfBytes.size < 5 ||
                pdfBytes[0] != '%'.code.toByte() || pdfBytes[1] != 'P'.code.toByte() ||
                pdfBytes[2] != 'D'.code.toByte() || pdfBytes[3] != 'F'.code.toByte()
            ) error("Generated PDF data is invalid. Please retry.")
            val saved = savePdfBytesToDownloads(pdfBytes, requestedName)
            val payload = JSONObject()
                .put("name", saved.name)
                .put("uri", saved.uri)
                .put("location", saved.location)
            notifyWeb("scanSaved", payload.toString())
            registerSystemDownload(saved.name, saved.location, saved.uri)
        } catch (error: Exception) {
            notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Could not save the generated PDF."))
        }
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
            registerSystemDownload(saved.name, saved.location, saved.uri)
        } catch (error: Exception) {
            notifyWeb("scanFailed", JSONObject.quote(error.message ?: "Could not save the scanned PDF."))
        }
    }

    /**
     * Registers a locally generated PDF with Android's system Downloads provider.
     * This deprecated public API is the supported entry point for adding an
     * already-completed local file and requesting the system-owned notification.
     */
    @Suppress("DEPRECATION")
    private fun registerSystemDownload(name: String, location: String, savedUri: String) {
        try {
            val filePath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = android.net.Uri.parse(savedUri)
                val columns = arrayOf(
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
                var resolved: String? = null
                contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val dataIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                        val displayIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                        val relativeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                        if (dataIndex >= 0 && !cursor.isNull(dataIndex)) {
                            resolved = cursor.getString(dataIndex)
                        } else if (displayIndex >= 0 && relativeIndex >= 0) {
                            val relative = cursor.getString(relativeIndex).orEmpty()
                            val display = cursor.getString(displayIndex).orEmpty()
                            if (display.isNotBlank()) {
                                resolved = File(
                                    Environment.getExternalStorageDirectory(),
                                    relative.trimStart('/') + display
                                ).absolutePath
                            }
                        }
                    }
                }
                resolved ?: File(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Super Converter"),
                    name
                ).absolutePath
            } else {
                android.net.Uri.parse(savedUri).path ?: error("Saved PDF path is unavailable.")
            }
            val file = File(filePath)
            if (!file.exists() || !file.isFile || file.length() <= 0L) {
                error("PDF was saved, but Android Downloads could not verify the file.")
            }
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.addCompletedDownload(
                name,
                "Saved in $location",
                true,
                "application/pdf",
                file.absolutePath,
                file.length(),
                true
            )
            if (downloadId <= 0L) error("Android Downloads did not accept the completed PDF.")
            android.util.Log.i("SuperConverter", "Registered completed PDF in Android Downloads: id=$downloadId")
        } catch (error: Exception) {
            android.util.Log.e("SuperConverter", "Could not register PDF with Android Downloads", error)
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

    override fun onDestroy() {
        // Release the WebView and outstanding callbacks with the Activity. WebView
        // owns native/browser resources that otherwise survive an Activity teardown.
        try {
            filePathCallback?.onReceiveValue(null)
        } catch (_: Exception) {
        } finally {
            filePathCallback = null
        }
        pendingScanPdfUri = null
        scannerStarting = false
        try { updateReceiver?.let { unregisterReceiver(it) } } catch (_: Exception) { }
        updateReceiver = null
        bannerAdView?.destroy()
        bannerAdView = null
        if (::webView.isInitialized) {
            try {
                webView.stopLoading()
                webView.webChromeClient = null
                webView.webViewClient = WebViewClient()
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.removeAllViews()
                webView.destroy()
            } catch (error: Exception) {
                android.util.Log.w("SuperConverter", "WebView cleanup failed", error)
            }
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
