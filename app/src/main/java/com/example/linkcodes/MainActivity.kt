package com.example.linkcodes

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

private const val DOWFORGE_DOWNLOAD_DIRECTORY = "dowforge"

private fun ensureDowforgeDownloadDirectory() {
    val directory = java.io.File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        DOWFORGE_DOWNLOAD_DIRECTORY
    )
    if (!directory.exists()) directory.mkdirs()
}

class MainActivity : Activity() {
    private val projectUrl = "https://klvlttfbdriohiilxsgq.supabase.co"
    private val r2UploadApiBase = "https://dowforge-r2-upload.dowforge.workers.dev"
    // Clave anon JWT pública proporcionada por el usuario; nunca usar aquí una service_role.
    private val anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imtsdmx0dGZiZHJpb2hpaWx4c2dxIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY5NTMyNjMsImV4cCI6MjExMjUyOTI2M30.6uR2Ewby6pYg30HNBsZFpFpJjk5D2weTvqWHCb1bWAM"
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var urlInput: EditText
    private lateinit var codeInput: EditText
    private lateinit var codeBar: LinearLayout
    private lateinit var homeContent: LinearLayout
    private lateinit var createContent: LinearLayout
    private lateinit var homeScroll: ScrollView
    private lateinit var browserPanel: LinearLayout
    private lateinit var browserStatus: TextView
    private lateinit var brandTitle: TextView
    private lateinit var consent: CheckBox
    private lateinit var status: TextView
    private lateinit var createStatus: TextView
    private lateinit var saveButton: TextView
    private lateinit var resultCard: LinearLayout
    private var busy = false
    private var creatingCode = false
    private var showingPage = false
    private var inlineBrowser: WebView? = null
    private lateinit var browserAddress: EditText
    private lateinit var browserPageTitle: TextView
    private lateinit var browserPageProgress: ProgressBar
    private data class PendingInlineDownload(val url: String, val userAgent: String, val contentDisposition: String?, val mimeType: String?)
    private data class InlineDownload(
        val id: Long,
        val filename: String,
        val mimeType: String?,
        val url: String,
        val userAgent: String,
        val disposition: String?,
        val retriedFromStart: Boolean = false
    )
    private data class DirectInlineDownload(
        val filename: String,
        val mimeType: String?,
        @Volatile var cancelled: Boolean = false,
        @Volatile var connection: HttpURLConnection? = null,
        @Volatile var pendingUri: Uri? = null
    )
    private data class DownloadedApk(val id: Long, val filename: String, val uri: Uri, val size: Long)
    private data class R2UploadTicket(val uploadUrl: String, val downloadUrl: String, val objectKey: String)
    private var pendingR2UploadToken: String? = null
    private var r2UploadDialog: AlertDialog? = null
    private var r2UploadProgress: ProgressBar? = null
    private var r2UploadStatus: TextView? = null
    private var pendingInlineDownload: PendingInlineDownload? = null
    private var activeInlineDownload: InlineDownload? = null
    @Volatile private var activeDirectInlineDownload: DirectInlineDownload? = null
    private val directDownloadExecutor = Executors.newSingleThreadExecutor()
    private var pendingApkInstallUri: Uri? = null
    private var inlineDownloadDialog: AlertDialog? = null
    private var inlineDownloadText: TextView? = null
    private var inlineDownloadProgress: ProgressBar? = null
    private val inlineDownloadHandler = Handler(Looper.getMainLooper())
    private val inlineDownloadPoll = object : Runnable {
        override fun run() { pollInlineDownload() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = PRIMARY
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        buildScreen()
        if (isAndroidTv()) codeInput.post { codeInput.requestFocus() }
        openDeepLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.data != null) openDeepLink(intent) else setCreateMode(false)
    }

    override fun onResume() {
        super.onResume()
        val uri = pendingApkInstallUri
        if (uri != null && android.os.Build.VERSION.SDK_INT >= 26 && packageManager.canRequestPackageInstalls()) {
            pendingApkInstallUri = null
            launchApkInstaller(uri)
        }
    }

    private fun openDeepLink(intent: Intent) {
        val uri = intent.data ?: return
        if (uri.scheme == "enlacescodigo" && uri.host == "codigo") {
            val code = uri.pathSegments.firstOrNull().orEmpty()
            if (code.isNotBlank()) lookupCode(code)
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        setContentView(root)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(7), dp(12), dp(12))
            background = android.graphics.drawable.ColorDrawable(PRIMARY)
        }
        val brandRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        brandRow.addView(TextView(this).apply {
            text = "☰"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener { showHomeMenu(this) }
        }, LinearLayout.LayoutParams(dp(38), dp(40)))
        brandTitle = label("DOWFORGE", 21, Color.WHITE, true).apply { setPadding(dp(5), 0, 0, 0); letterSpacing = 0.06f }
        brandRow.addView(brandTitle,
            LinearLayout.LayoutParams(0, dp(40), 1f))
        brandRow.addView(label("⋮", 24, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener { showHomeMenu(this) }
        }, LinearLayout.LayoutParams(dp(34), dp(40)))
        header.addView(brandRow)

        codeBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(4), 0)
            background = rounded(Color.WHITE, 10)
        }
        codeInput = EditText(this).apply {
            hint = "Introduce el código"
            textSize = 16f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(7), 0, dp(5), 0)
            background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            setTextColor(INK)
            setHintTextColor(0xFF8A8A8A.toInt())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (s.toString().length > 7) setText(s.toString().take(7))
                }
                override fun afterTextChanged(s: Editable?) {}
            })
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) { lookupCode(text.toString().trim()); true } else false
            }
        }
        codeBar.addView(codeInput, LinearLayout.LayoutParams(0, dp(44), 1f))
        codeBar.addView(TextView(this).apply {
            text = "×"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(0xFF9A4A22.toInt())
            setOnClickListener { codeInput.setText("") }
        }, LinearLayout.LayoutParams(dp(32), dp(44)))
        codeBar.addView(TextView(this).apply {
            text = "⌕"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(ACCENT)
            setOnClickListener { lookupCode(codeInput.text.toString().trim()) }
        }, LinearLayout.LayoutParams(dp(35), dp(44)))
        header.addView(codeBar, matchWrap().apply { topMargin = dp(3) })
        root.addView(header)

        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val topInset = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
                header.setPadding(dp(12), topInset + dp(5), dp(12), dp(10))
                insets
            }
        }

        homeScroll = ScrollView(this).apply { setBackgroundColor(BG) }
        val homeStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(28))
        }
        homeScroll.addView(homeStack)
        root.addView(homeScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        browserPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            visibility = android.view.View.GONE
        }
        root.addView(browserPanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        homeContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(15), dp(18), 0)
        }
        homeStack.addView(homeContent)
        homeContent.addView(label("Busca un enlace por código", 21, INK, true))
        homeContent.addView(label("Escribe los 7 dígitos y toca la lupa para abrir la página aquí.", 14, MUTED, false).apply {
            setPadding(0, dp(4), 0, dp(14))
        })
        status = label("Ingresa un código para abrir solo ese enlace.", 13, MUTED, false).apply {
            setPadding(dp(2), dp(5), dp(2), 0)
        }
        homeContent.addView(status)

        val savePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(15), dp(15), dp(13))
            background = rounded(PRIMARY, 17)
        }
        savePanel.addView(label("GUARDAR ENLACE", 12, Color.WHITE, true).apply { letterSpacing = 0.06f })
        urlInput = EditText(this).apply {
            hint = "Pega aquí la URL"
            textSize = 15f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(15), 0, dp(12), 0)
            background = rounded(Color.WHITE, 11)
            setHintTextColor(0xFF888888.toInt())
            setTextColor(INK)
        }
        savePanel.addView(urlInput, matchWrap().apply { height = dp(50); topMargin = dp(12) })
        consent = CheckBox(this).apply {
            text = "Entiendo que cualquiera con el código podrá abrirlo"
            textSize = 12f
            setTextColor(Color.WHITE)
            buttonTintList = ColorStateList.valueOf(Color.WHITE)
            setPadding(0, dp(4), 0, dp(2))
        }
        savePanel.addView(consent, matchWrap().apply { topMargin = dp(4) })
        saveButton = TextView(this).apply {
            text = "Guardar y generar código"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = rounded(DARK, 11)
            setOnClickListener { saveUrl() }
        }
        savePanel.addView(saveButton, matchWrap().apply { height = dp(49); topMargin = dp(7) })
        savePanel.addView(label("Los enlaces no aparecen en una lista pública dentro de la app.", 11, 0xFFFFF3E8.toInt(), false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(9), 0, 0)
        })
        resultCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = android.view.View.GONE
        }
        createContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), 0)
            visibility = android.view.View.GONE
        }
        createContent.addView(label("Crear un nuevo código", 21, INK, true))
        createContent.addView(label("Guarda una URL y comparte el código con quien quieras.", 14, MUTED, false).apply {
            setPadding(0, dp(4), 0, dp(14))
        })
        createStatus = label("", 13, MUTED, false).apply { setPadding(dp(2), 0, dp(2), dp(8)) }
        createContent.addView(createStatus)
        createContent.addView(savePanel)
        createContent.addView(resultCard)
        homeStack.addView(createContent)
        enableRemoteFocus(root)
    }

    private fun enableRemoteFocus(view: android.view.View) {
        if (!isAndroidTv()) return
        val canSelectWithRemote = view.isClickable || view is EditText || view is CheckBox || view is WebView
        if (canSelectWithRemote) {
            view.isFocusable = true
            view.setOnFocusChangeListener { focusedView, hasFocus ->
                focusedView.foreground = if (hasFocus) GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(3), Color.rgb(0, 191, 255))
                    cornerRadius = dp(10).toFloat()
                } else null
            }
        }
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) enableRemoteFocus(view.getChildAt(index))
        }
    }

    private fun isAndroidTv() = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    private fun showHomeMenu(anchor: android.view.View) {
        android.widget.PopupMenu(this, anchor).apply {
            if (showingPage) {
                menu.add("Volver al buscador").setOnMenuItemClickListener { hideInlineBrowser(); true }
                menu.add("Crear nuevo código").setOnMenuItemClickListener { hideInlineBrowser(); setCreateMode(true); true }
            } else {
                menu.add(if (creatingCode) "Buscar enlace por código" else "Crear nuevo código")
                    .setOnMenuItemClickListener { setCreateMode(!creatingCode); true }
            }
            menu.add("APKs descargadas").setOnMenuItemClickListener {
                if (showingPage) hideInlineBrowser()
                showDownloadedApks()
                true
            }
            menu.add("Subir APK a la nube").setOnMenuItemClickListener {
                if (showingPage) hideInlineBrowser()
                promptForR2UploadToken()
                true
            }
        }.show()
    }

    private fun promptForR2UploadToken() {
        val input = EditText(this).apply {
            hint = "Clave privada de carga"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Subir APK a R2")
            .setMessage("Ingresa la clave de carga configurada en Cloudflare.")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Elegir APK") { _, _ ->
                val token = input.text.toString().trim()
                if (token.isBlank()) {
                    Toast.makeText(this, "Escribe la clave de carga.", Toast.LENGTH_SHORT).show()
                } else {
                    pendingR2UploadToken = token
                    pickApkForUpload()
                }
            }
            .show()
    }

    private fun pickApkForUpload() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(picker, REQUEST_R2_APK_PICK)
        } catch (_: Exception) {
            pendingR2UploadToken = null
            Toast.makeText(this, "No se pudo abrir el selector de archivos.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_R2_APK_PICK) return
        val uri = if (resultCode == RESULT_OK) data?.data else null
        val token = pendingR2UploadToken
        pendingR2UploadToken = null
        if (uri == null || token.isNullOrBlank()) return
        uploadApkToR2(uri, token)
    }

    private fun uploadApkToR2(uri: Uri, token: String) {
        if (r2UploadApiBase.contains("YOUR-SUBDOMAIN")) {
            Toast.makeText(this, "Falta configurar la dirección del Cloudflare Worker.", Toast.LENGTH_LONG).show()
            return
        }
        val metadata = readApkMetadata(uri)
        if (metadata == null || !metadata.first.endsWith(".apk", ignoreCase = true)) {
            AlertDialog.Builder(this).setTitle("Archivo no válido")
                .setMessage("Selecciona un archivo con extensión .apk.")
                .setPositiveButton("Cerrar", null).show()
            return
        }
        val (filename, size) = metadata
        if (size <= 0L || size > MAX_R2_APK_SIZE) {
            AlertDialog.Builder(this).setTitle("Tamaño no compatible")
                .setMessage("El APK debe pesar más de 0 y menos de 500 MB.")
                .setPositiveButton("Cerrar", null).show()
            return
        }
        showR2UploadProgress(filename)
        worker.execute {
            var ticket: R2UploadTicket? = null
            var fileUploaded = false
            try {
                val mimeType = "application/vnd.android.package-archive"
                ticket = requestR2UploadTicket(filename, size, mimeType, token)
                uploadContentUriToR2(uri, ticket.uploadUrl, mimeType, size)
                fileUploaded = true
                runOnUiThread {
                    r2UploadStatus?.text = "Archivo subido. Guardando el código en Supabase…"
                    r2UploadProgress?.isIndeterminate = true
                }
                val code = insertUploadedLink(ticket.downloadUrl)
                runOnUiThread {
                    r2UploadDialog?.dismiss()
                    clearR2UploadProgress()
                    setCreateMode(true)
                    showCode(code)
                    createStatus.text = "APK subida a R2 y guardada en Supabase."
                    Toast.makeText(this, "APK subida correctamente.", Toast.LENGTH_LONG).show()
                }
            } catch (error: Throwable) {
                if (fileUploaded && ticket != null) deleteR2Object(ticket.objectKey, token)
                val message = error.message.orEmpty().take(220)
                runOnUiThread {
                    r2UploadDialog?.dismiss()
                    clearR2UploadProgress()
                    AlertDialog.Builder(this).setTitle("No se pudo subir el APK")
                        .setMessage(message.ifBlank { "Revisa la conexión y la configuración de Cloudflare." })
                        .setPositiveButton("Cerrar", null).show()
                }
            }
        }
    }

    private fun readApkMetadata(uri: Uri): Pair<String, Long>? {
        return try {
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "dowforge.apk"
            var size = -1L
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameColumn = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sizeColumn = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (nameColumn >= 0) name = cursor.getString(nameColumn) ?: name
                    if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn)
                }
            }
            if (size <= 0L) size = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            name to size
        } catch (_: Exception) { null }
    }

    private fun showR2UploadProgress(filename: String) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), dp(14))
        }
        r2UploadStatus = TextView(this).apply {
            text = "Preparando $filename…"
            textSize = 14f
            setTextColor(INK)
        }
        r2UploadProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
            progressTintList = ColorStateList.valueOf(ACCENT)
        }
        content.addView(r2UploadStatus)
        content.addView(r2UploadProgress, matchWrap().apply { topMargin = dp(13); height = dp(8) })
        r2UploadDialog = AlertDialog.Builder(this).setTitle("Subiendo a Cloudflare R2")
            .setView(content).setCancelable(false).create()
        r2UploadDialog?.show()
    }

    private fun clearR2UploadProgress() {
        r2UploadDialog = null
        r2UploadProgress = null
        r2UploadStatus = null
    }

    private fun requestR2UploadTicket(filename: String, size: Long, mimeType: String, token: String): R2UploadTicket {
        val connection = (URL("$r2UploadApiBase/upload-url").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        val body = JSONObject().put("filename", filename).put("size", size).put("contentType", mimeType).toString()
        connection.outputStream.bufferedWriter().use { it.write(body) }
        val statusCode = connection.responseCode
        val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (statusCode !in 200..299) throw IllegalStateException("Cloudflare HTTP $statusCode: ${response.take(180)}")
        val json = JSONObject(response)
        return R2UploadTicket(json.getString("uploadUrl"), json.getString("downloadUrl"), json.getString("objectKey"))
    }

    private fun uploadContentUriToR2(uri: Uri, uploadUrl: String, mimeType: String, size: Long) {
        val connection = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = 30000
            readTimeout = 120000
            doOutput = true
            setFixedLengthStreamingMode(size)
            setRequestProperty("Content-Type", mimeType)
        }
        val input = contentResolver.openInputStream(uri) ?: throw IllegalStateException("No se pudo leer el APK seleccionado.")
        var sent = 0L
        var lastPercent = -1
        input.use { source ->
            connection.outputStream.use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    sent += count
                    val percent = ((sent * 100L) / size).toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        val uploaded = sent
                        runOnUiThread {
                            r2UploadProgress?.isIndeterminate = false
                            r2UploadProgress?.progress = percent
                            r2UploadStatus?.text = "Subiendo APK: $percent% (${inlineSize(uploaded)} / ${inlineSize(size)})"
                        }
                    }
                }
            }
        }
        val statusCode = connection.responseCode
        val response = (if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (statusCode !in 200..299) throw IllegalStateException("R2 rechazó la carga (HTTP $statusCode): ${response.take(180)}")
    }

    private fun insertUploadedLink(url: String): String {
        repeat(5) {
            val code = randomCode()
            val connection = (URL("$projectUrl/rest/v1/saved_links").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer $anonKey")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Prefer", "return=minimal")
            }
            val body = JSONArray().put(JSONObject().put("code", code).put("url", url)).toString()
            connection.outputStream.bufferedWriter().use { it.write(body) }
            val statusCode = connection.responseCode
            val response = (if (statusCode in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()
            if (statusCode in 200..299) return code
            if (statusCode != 409) throw IllegalStateException("Supabase HTTP $statusCode: ${response.take(180)}")
        }
        throw IllegalStateException("No se pudo generar un código único.")
    }

    private fun deleteR2Object(objectKey: String, token: String) {
        try {
            val connection = (URL("$r2UploadApiBase/object/${java.net.URLEncoder.encode(objectKey, "UTF-8")}").openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Authorization", "Bearer $token")
            }
            connection.responseCode
            connection.disconnect()
        } catch (_: Exception) { }
    }

    private fun showDownloadedApks() {
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val downloadedApks = mutableListOf<DownloadedApk>()
        val cursor = manager.query(DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL))
        cursor?.use { rows ->
            while (rows.moveToNext()) {
                val filename = rows.getString(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)).orEmpty()
                val mimeColumn = rows.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                val mimeType = if (mimeColumn >= 0) rows.getString(mimeColumn).orEmpty() else ""
                val isApk = filename.endsWith(".apk", ignoreCase = true) ||
                    mimeType.equals("application/vnd.android.package-archive", ignoreCase = true)
                if (!isApk) continue
                val id = rows.getLong(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                val uri = manager.getUriForDownloadedFile(id) ?: continue
                val sizeColumn = rows.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val size = if (sizeColumn >= 0) rows.getLong(sizeColumn).coerceAtLeast(0) else 0L
                downloadedApks.add(DownloadedApk(id, filename, uri, size))
            }
        }

        if (downloadedApks.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("APKs descargadas")
                .setMessage("Todavía no hay archivos APK descargados en DOWFORGE.")
                .setPositiveButton("Cerrar", null)
                .show()
            return
        }

        val labels = downloadedApks.map { apk ->
            if (apk.size > 0) "${apk.filename}\n${inlineSize(apk.size)}" else apk.filename
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("APKs descargadas · ${downloadedApks.size}")
            .setItems(labels) { _, index -> showDownloadedApkActions(downloadedApks[index]) }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun showDownloadedApkActions(apk: DownloadedApk) {
        AlertDialog.Builder(this)
            .setTitle(apk.filename)
            .setMessage("Guardada en Descargas/dowforge")
            .setPositiveButton("Instalar") { _, _ -> installInlineApk(apk.uri) }
            .setNeutralButton("Eliminar") { _, _ ->
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(apk.id)
                Toast.makeText(this, "APK eliminada.", Toast.LENGTH_SHORT).show()
                showDownloadedApks()
            }
            .setNegativeButton("Volver", null)
            .show()
    }

    private fun setCreateMode(enabled: Boolean) {
        if (enabled) hideInlineBrowser()
        creatingCode = enabled
        codeBar.visibility = if (enabled) android.view.View.GONE else android.view.View.VISIBLE
        homeContent.visibility = if (enabled) android.view.View.GONE else android.view.View.VISIBLE
        createContent.visibility = if (enabled) android.view.View.VISIBLE else android.view.View.GONE
        homeScroll.visibility = android.view.View.VISIBLE
        brandTitle.text = if (enabled) "Crear código" else "DOWFORGE"
        if (enabled) {
            createStatus.text = ""
            urlInput.requestFocus()
        } else {
            codeInput.requestFocus()
        }
    }

    private fun saveUrl() {
        if (busy) return
        val raw = urlInput.text.toString().trim()
        val normalized = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "https://$raw"
        if (!android.util.Patterns.WEB_URL.matcher(normalized).matches()) {
            setStatus("Escribe una URL válida, como https://ejemplo.com", true)
            urlInput.requestFocus()
            return
        }
        if (!consent.isChecked) {
            setStatus("Confirma que aceptas compartir el enlace con quien tenga el código.", true)
            return
        }
        hideKeyboard(urlInput)
        setBusy(true)
        setStatus("Guardando enlace…", false)
        saveWithCode(normalized, 0)
    }

    private fun saveWithCode(url: String, attempt: Int) {
        val code = randomCode()
        val payload = JSONArray().put(JSONObject().put("code", code).put("url", url)).toString()
        apiCall("POST", "saved_links", payload).whenComplete { _, error -> runOnUiThread {
            if (error == null) {
                setBusy(false)
                urlInput.setText("")
                consent.isChecked = false
                showCode(code)
                setStatus("Enlace guardado. Para verlo, ingresa el código en la app.", false)
            } else if (errorText(error).contains("409") && attempt < 3) {
                saveWithCode(url, attempt + 1)
            } else {
                setBusy(false)
                setStatus(formatError(error), true)
            }
        } }
    }

    private fun showCode(code: String) {
        resultCard.removeAllViews()
        resultCard.visibility = android.view.View.VISIBLE
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(13))
            background = rounded(Color.WHITE, 13, LINE)
        }
        panel.addView(label("CÓDIGO GENERADO", 11, MUTED, true).apply { gravity = Gravity.CENTER })
        panel.addView(label(code, 31, INK, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.16f
            setPadding(0, dp(2), 0, dp(7))
        })
        panel.addView(TextView(this).apply {
            text = "Copiar código"
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(Color.WHITE)
            background = rounded(PRIMARY, 9)
            setOnClickListener { copyCode(code) }
        }, matchWrap().apply { height = dp(42) })
        val shortUrl = "https://dowforge.netlify.app/dowforge/$code"
        panel.addView(label("ENLACE CORTO DOWFORGE", 11, MUTED, true).apply {
            setPadding(0, dp(12), 0, dp(3))
        })
        panel.addView(TextView(this).apply {
            text = shortUrl
            textSize = 12f
            setTextColor(INK)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(0xFFF2F5F9.toInt(), 8)
            setTextIsSelectable(true)
        }, matchWrap())
        panel.addView(TextView(this).apply {
            text = "Copiar enlace corto"
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(Color.WHITE)
            background = rounded(DARK, 9)
            setOnClickListener {
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Enlace corto DOWFORGE", shortUrl))
                android.widget.Toast.makeText(this@MainActivity, "Enlace corto copiado", android.widget.Toast.LENGTH_SHORT).show()
            }
        }, matchWrap().apply { height = dp(42); topMargin = dp(7) })
        resultCard.addView(panel, matchWrap().apply { bottomMargin = dp(13) })
    }

    private fun lookupCode(code: String) {
        if (!code.matches(Regex("[0-9]{7}"))) {
            setStatus("Escribe el código numérico de 7 dígitos.", true)
            return
        }
        hideKeyboard(codeInput)
        setStatus("Buscando el código…", false)
        apiCall("POST", "rpc/find_saved_link", JSONObject().put("p_code", code).toString())
            .whenComplete { body, error -> runOnUiThread {
                if (error != null) {
                    setStatus(formatError(error), true)
                    return@runOnUiThread
                }
                try {
                    val rows = JSONArray(body)
                    if (rows.length() == 0) {
                        setStatus("No encontramos ese código. Revísalo e inténtalo de nuevo.", true)
                        return@runOnUiThread
                    }
                    val destination = rows.getJSONObject(0).getString("url")
                    setStatus("Código encontrado. Abriendo aquí…", false)
                    showInlinePage(destination)
                } catch (_: Exception) {
                    setStatus("Supabase devolvió una respuesta no válida. Revisa el SQL instalado.", true)
                }
            } }
    }

    private fun showInlinePage(url: String) {
        if (inlineBrowser == null) buildInlineBrowser()
        showingPage = true
        creatingCode = false
        homeScroll.visibility = android.view.View.GONE
        browserPanel.visibility = android.view.View.VISIBLE
        brandTitle.text = "DOWFORGE"
        browserStatus.text = "Cargando página…"
        inlineBrowser?.loadUrl(url)
    }

    private fun hideInlineBrowser() {
        showingPage = false
        browserPanel.visibility = android.view.View.GONE
        homeScroll.visibility = android.view.View.VISIBLE
        homeContent.visibility = android.view.View.VISIBLE
        createContent.visibility = android.view.View.GONE
        codeBar.visibility = android.view.View.VISIBLE
        creatingCode = false
        brandTitle.text = "DOWFORGE"
    }

    private fun buildInlineBrowser() {
        browserPanel.removeAllViews()
        val addressRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(PRIMARY)
                cornerRadius = dp(11).toFloat()
            }
        }
        addressRow.addView(TextView(this).apply {
            text = "‹"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (inlineBrowser?.canGoBack() == true) inlineBrowser?.goBack() else hideInlineBrowser()
            }
        }, LinearLayout.LayoutParams(dp(34), dp(42)))
        browserAddress = EditText(this).apply {
            hint = "Dirección de la página"
            setSingleLine(true)
            textSize = 13f
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(10), 0, dp(8), 0)
            background = rounded(Color.WHITE, 8)
            setTextColor(INK)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) { loadInlineAddress(); true } else false
            }
        }
        addressRow.addView(browserAddress, LinearLayout.LayoutParams(0, dp(40), 1f))
        addressRow.addView(TextView(this).apply {
            text = "↻"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(ACCENT)
            setOnClickListener { inlineBrowser?.reload() }
        }, LinearLayout.LayoutParams(dp(36), dp(42)))
        browserPanel.addView(addressRow, matchWrap().apply {
            setMargins(dp(8), dp(7), dp(8), dp(3))
        })

        browserStatus = TextView(this).apply {
            textSize = 12f
            setTextColor(MUTED)
            setPadding(dp(12), dp(2), dp(12), dp(2))
        }
        browserPanel.addView(browserStatus)

        browserPageTitle = TextView(this).apply {
            textSize = 12f
            setTextColor(MUTED)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(12), dp(2), dp(12), dp(3))
        }
        browserPanel.addView(browserPageTitle)
        browserPageProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFDCEAF5.toInt())
        }
        browserPanel.addView(browserPageProgress, matchWrap().apply { height = dp(2) })

        inlineBrowser = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "http" || uri.scheme == "https") return false
                    return try { startActivity(Intent(Intent.ACTION_VIEW, uri)); true } catch (_: Exception) { true }
                }
                override fun onPageStarted(view: WebView, pageUrl: String, favicon: android.graphics.Bitmap?) {
                    browserAddress.setText(pageUrl)
                    browserPageTitle.text = "Cargando página…"
                }
                override fun onPageFinished(view: WebView, pageUrl: String) {
                    browserAddress.setText(pageUrl)
                    browserPageTitle.text = view.title?.takeIf { it.isNotBlank() } ?: pageUrl
                    if (isAndroidTv()) {
                        view.evaluateJavascript(
                            """(function(){var id='dowforge-tv-focus';var s=document.getElementById(id);if(!s){s=document.createElement('style');s.id=id;(document.head||document.documentElement).appendChild(s);}s.textContent='a:focus,button:focus,input:focus,select:focus,textarea:focus,[tabindex]:focus{outline:4px solid #00BFFF!important;outline-offset:3px!important;box-shadow:0 0 0 5px rgba(0,191,255,.35)!important;} :focus{scroll-margin:24px!important;}';})();""",
                            null
                        )
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    browserPageProgress.progress = newProgress
                    browserPageProgress.visibility = if (newProgress >= 100) android.view.View.GONE else android.view.View.VISIBLE
                }
                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (!title.isNullOrBlank()) browserPageTitle.text = title
                }
            }
            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                beginInlineDownload(downloadUrl, userAgent, contentDisposition, mimeType)
            }
        }
        browserPanel.addView(inlineBrowser, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        enableRemoteFocus(browserPanel)
    }

    private fun loadInlineAddress() {
        var target = browserAddress.text.toString().trim()
        if (target.isNotBlank() && !target.startsWith("http://") && !target.startsWith("https://")) target = "https://$target"
        if (target.isNotBlank() && android.util.Patterns.WEB_URL.matcher(target).matches()) inlineBrowser?.loadUrl(target)
    }

    private fun beginInlineDownload(url: String, userAgent: String, disposition: String?, mimeType: String?) {
        if (activeInlineDownload != null || activeDirectInlineDownload != null) {
            Toast.makeText(this, "Espera a que termine la descarga actual.", Toast.LENGTH_LONG).show()
            return
        }
        if (android.os.Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingInlineDownload = PendingInlineDownload(url, userAgent, disposition, mimeType)
            requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), INLINE_DOWNLOAD_PERMISSION)
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            startDirectInlineDownload(url, userAgent, disposition, mimeType)
        } else {
            enqueueInlineDownload(url, userAgent, disposition, mimeType)
        }
    }

    private fun startDirectInlineDownload(url: String, userAgent: String, disposition: String?, mimeType: String?) {
        val parsed = Uri.parse(url)
        if (parsed.scheme != "https" && parsed.scheme != "http") {
            Toast.makeText(this, "Este tipo de descarga no es compatible.", Toast.LENGTH_LONG).show()
            return
        }
        val filename = URLUtil.guessFileName(url, disposition, mimeType)
            .replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "descarga" }
        val job = DirectInlineDownload(filename, mimeType)
        val referer = browserAddress.text.toString().takeIf { it.isNotBlank() }
        activeDirectInlineDownload = job
        showInlineDownloadProgress()
        inlineDownloadText?.text = "Conectando con el servidor…"
        directDownloadExecutor.execute {
            var outputUri: Uri? = null
            try {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    if (userAgent.isNotBlank()) setRequestProperty("User-Agent", userAgent)
                    android.webkit.CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
                    referer?.let { setRequestProperty("Referer", it) }
                }
                job.connection = connection
                connection.connect()
                val response = connection.responseCode
                if (response !in 200..299) throw java.io.IOException("El servidor respondió HTTP $response")

                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream")
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWFORGE_DOWNLOAD_DIRECTORY")
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
                }
                outputUri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw java.io.IOException("Android no pudo crear el archivo en Descargas/dowforge")
                job.pendingUri = outputUri
                val total = connection.contentLengthLong
                contentResolver.openOutputStream(outputUri, "w").use { output ->
                    if (output == null) throw java.io.IOException("Android no pudo abrir el archivo de destino")
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        while (true) {
                            if (job.cancelled) throw InterruptedException("Descarga cancelada")
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            val current = downloaded
                            runOnUiThread {
                                if (activeDirectInlineDownload === job) {
                                    if (total > 0) {
                                        inlineDownloadProgress?.isIndeterminate = false
                                        inlineDownloadProgress?.progress = ((current * 100L) / total).toInt().coerceIn(0, 100)
                                        inlineDownloadText?.text = "Progreso de descarga: ${inlineSize(current)} / ${inlineSize(total)}"
                                    } else {
                                        inlineDownloadText?.text = "Descargando: ${inlineSize(current)}"
                                    }
                                }
                            }
                        }
                    }
                }
                android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                }.also { contentResolver.update(outputUri, it, null, null) }
                job.pendingUri = null
                runOnUiThread {
                    if (activeDirectInlineDownload === job) {
                        activeDirectInlineDownload = null
                        inlineDownloadDialog?.dismiss()
                        clearInlineProgressDialog()
                        val isApk = filename.endsWith(".apk", true) || mimeType.equals("application/vnd.android.package-archive", true)
                        if (isApk) {
                            Toast.makeText(this, "APK descargada. Abriendo el instalador…", Toast.LENGTH_LONG).show()
                            installInlineApk(outputUri!!)
                        } else {
                            AlertDialog.Builder(this).setTitle("Descarga completa")
                                .setMessage("Archivo guardado en Descargas/$DOWFORGE_DOWNLOAD_DIRECTORY/$filename")
                                .setPositiveButton("Aceptar", null).show()
                        }
                    }
                }
            } catch (e: Exception) {
                outputUri?.let { runCatching { contentResolver.delete(it, null, null) } }
                runOnUiThread {
                    if (activeDirectInlineDownload === job) {
                        activeDirectInlineDownload = null
                        inlineDownloadDialog?.dismiss()
                        clearInlineProgressDialog()
                        if (!job.cancelled) showInlineDownloadError("No se pudo descargar el archivo: ${e.message.orEmpty()}")
                    }
                }
            } finally {
                job.connection?.disconnect()
                job.connection = null
            }
        }
    }

    private fun enqueueInlineDownload(
        url: String,
        userAgent: String,
        disposition: String?,
        mimeType: String?,
        retriedFromStart: Boolean = false
    ) {
        try {
            val uri = Uri.parse(url)
            if (uri.scheme != "https" && uri.scheme != "http") {
                Toast.makeText(this, "Este tipo de descarga no es compatible.", Toast.LENGTH_LONG).show()
                return
            }
            var filename = URLUtil.guessFileName(url, disposition, mimeType)
                .replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "descarga" }
            if (retriedFromStart) {
                val dot = filename.lastIndexOf('.')
                filename = if (dot > 0) "${filename.substring(0, dot)}_reintento${filename.substring(dot)}"
                else "${filename}_reintento"
            }
            ensureDowforgeDownloadDirectory()
            val request = DownloadManager.Request(uri).apply {
                setTitle(filename)
                setDescription("Descargando desde DOWFORGE")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$DOWFORGE_DOWNLOAD_DIRECTORY/$filename")
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                if (userAgent.isNotBlank()) addRequestHeader("User-Agent", userAgent)
                android.webkit.CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                browserAddress.text.toString().takeIf { it.isNotBlank() }?.let { addRequestHeader("Referer", it) }
            }
            val id = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            activeInlineDownload = InlineDownload(id, filename, mimeType, url, userAgent, disposition, retriedFromStart)
            showInlineDownloadProgress()
            inlineDownloadHandler.postDelayed(inlineDownloadPoll, 350)
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo iniciar la descarga: ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showInlineDownloadProgress() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), dp(8)) }
        inlineDownloadText = TextView(this).apply {
            text = "Preparando descarga…"
            textSize = 14f
            setTextColor(0xFF2D2D30.toInt())
            setPadding(0, dp(5), 0, dp(11))
        }
        inlineDownloadProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
            progressTintList = ColorStateList.valueOf(ACCENT)
        }
        content.addView(inlineDownloadText)
        content.addView(inlineDownloadProgress, matchWrap().apply { height = dp(8) })
        inlineDownloadDialog = AlertDialog.Builder(this).setTitle("Estado").setView(content)
            .setNegativeButton("Cancelar") { _, _ -> cancelInlineDownload() }.setCancelable(false).create()
        inlineDownloadDialog?.show()
    }

    private fun pollInlineDownload() {
        val job = activeInlineDownload ?: return
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val cursor = manager.query(DownloadManager.Query().setFilterById(job.id))
        if (cursor == null) { inlineDownloadHandler.postDelayed(inlineDownloadPoll, 500); return }
        cursor.use {
            if (!it.moveToFirst()) { inlineDownloadHandler.postDelayed(inlineDownloadPoll, 500); return }
            val state = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val downloaded = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            when (state) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val fileUri = manager.getUriForDownloadedFile(job.id)
                    activeInlineDownload = null
                    inlineDownloadDialog?.dismiss()
                    clearInlineProgressDialog()
                    if (fileUri != null) showInlineDownloadComplete(job, fileUri)
                    else showInlineDownloadError("No se pudo abrir el archivo descargado.")
                }
                DownloadManager.STATUS_FAILED -> {
                    val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    activeInlineDownload = null
                    inlineDownloadDialog?.dismiss()
                    clearInlineProgressDialog()
                    if (reason == DownloadManager.ERROR_CANNOT_RESUME && !job.retriedFromStart) {
                        AlertDialog.Builder(this)
                            .setTitle("Descarga interrumpida")
                            .setMessage("Android no pudo reanudar la descarga. ¿Quieres volver a descargar el archivo desde el principio?")
                            .setNegativeButton("Ahora no") { _, _ -> manager.remove(job.id) }
                            .setPositiveButton("Reintentar") { _, _ ->
                                manager.remove(job.id)
                                enqueueInlineDownload(job.url, job.userAgent, job.disposition, job.mimeType, retriedFromStart = true)
                            }
                            .setOnCancelListener { manager.remove(job.id) }
                            .show()
                    } else {
                        showInlineDownloadError(inlineDownloadFailure(reason))
                    }
                }
                else -> {
                    if (total > 0) {
                        inlineDownloadProgress?.isIndeterminate = false
                        inlineDownloadProgress?.progress = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        inlineDownloadText?.text = "Progreso de descarga: ${inlineSize(downloaded)} / ${inlineSize(total)}"
                    } else {
                        inlineDownloadText?.text = "Descargando: ${inlineSize(downloaded)}"
                    }
                    inlineDownloadHandler.postDelayed(inlineDownloadPoll, 400)
                }
            }
        }
    }

    private fun showInlineDownloadComplete(job: InlineDownload, fileUri: Uri) {
        val path = java.io.File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "$DOWFORGE_DOWNLOAD_DIRECTORY${java.io.File.separator}${job.filename}"
        ).absolutePath
        val isApk = job.filename.endsWith(".apk", true) || job.mimeType.equals("application/vnd.android.package-archive", true)
        if (isApk) {
            Toast.makeText(this, "APK descargada. Abriendo el instalador…", Toast.LENGTH_LONG).show()
            installInlineApk(fileUri)
            return
        }
        val dialog = AlertDialog.Builder(this).setTitle("Estado")
            .setMessage("Archivo descargado correctamente en:\n\n$path")
        dialog.setPositiveButton("Eliminar") { _, _ -> (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(job.id) }
            .setNegativeButton("Listo", null)
        dialog.show()
    }

    private fun installInlineApk(uri: Uri) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            pendingApkInstallUri = uri
            AlertDialog.Builder(this).setTitle("Permitir instalación")
                .setMessage("Android debe permitir que DOWFORGE instale este APK. Activa “Permitir desde esta fuente” y vuelve a la app.")
                .setNegativeButton("Cancelar") { _, _ -> pendingApkInstallUri = null }
                .setPositiveButton("Abrir ajustes") { _, _ -> startActivity(Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                )) }.show()
            return
        }
        launchApkInstaller(uri)
    }

    private fun launchApkInstaller(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Android no pudo abrir el instalador: ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
        }
    }

    private fun cancelInlineDownload() {
        inlineDownloadHandler.removeCallbacks(inlineDownloadPoll)
        activeInlineDownload?.let { (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(it.id) }
        activeInlineDownload = null
        activeDirectInlineDownload?.let { job ->
            job.cancelled = true
            job.connection?.disconnect()
            job.pendingUri?.let { uri -> runCatching { contentResolver.delete(uri, null, null) } }
        }
        activeDirectInlineDownload = null
        clearInlineProgressDialog()
        Toast.makeText(this, "Descarga cancelada.", Toast.LENGTH_SHORT).show()
    }

    private fun clearInlineProgressDialog() {
        inlineDownloadDialog = null
        inlineDownloadText = null
        inlineDownloadProgress = null
    }

    private fun showInlineDownloadError(message: String) {
        AlertDialog.Builder(this).setTitle("Descarga fallida").setMessage(message)
            .setPositiveButton("Cerrar", null).show()
    }

    private fun inlineDownloadFailure(reason: Int) = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "No hay espacio suficiente en el dispositivo."
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "No se encontró el almacenamiento del dispositivo."
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "Ya existe un archivo con ese nombre en Descargas."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "El servidor redirigió demasiadas veces la descarga."
        else -> "Android no pudo descargar el archivo (código $reason)."
    }

    private fun inlineSize(bytes: Long): String = if (bytes >= 1024L * 1024L)
        String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
    else String.format(java.util.Locale.getDefault(), "%.0f KB", bytes / 1024.0)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != INLINE_DOWNLOAD_PERMISSION) return
        val pending = pendingInlineDownload
        pendingInlineDownload = null
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED && pending != null) {
            enqueueInlineDownload(pending.url, pending.userAgent, pending.contentDisposition, pending.mimeType)
        } else Toast.makeText(this, "Se necesita permiso para guardar el archivo en Descargas.", Toast.LENGTH_LONG).show()
    }

    private fun apiCall(method: String, path: String, body: String): CompletableFuture<String> =
        CompletableFuture.supplyAsync({
            val conn = (URL("$projectUrl/rest/v1/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer $anonKey")
                setRequestProperty("Content-Type", "application/json")
                if (method == "POST") doOutput = true
            }
            if (method == "POST") conn.outputStream.bufferedWriter().use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) throw IllegalStateException("HTTP $code: $response")
            response
        }, worker)

    private fun formatError(error: Throwable): String {
        val message = errorText(error)
        return when {
            message.contains("42501") || message.contains("permission denied", true) -> "Falta instalar el SQL actualizado en Supabase para habilitar la búsqueda por código."
            message.contains("PGRST202") || message.contains("find_saved_link") -> "No se encontró la función de búsqueda. Ejecuta el SQL actualizado en Supabase."
            message.contains("UnknownHostException", true) || message.contains("Unable to resolve host", true) -> "Sin conexión a internet. Revisa tu red e inténtalo de nuevo."
            message.contains("HTTP 401") || message.contains("HTTP 403") -> "Supabase rechazó la clave anon configurada en la app."
            message.contains("HTTP 404") -> "No se encontró la tabla o función de búsqueda en Supabase. Ejecuta el SQL actualizado."
            message.contains("HTTP 409") -> "No se pudo generar un código único. Inténtalo otra vez."
            else -> "No se pudo conectar con Supabase. ${message.take(160)}"
        }
    }

    private fun errorText(error: Throwable): String = error.cause?.message ?: error.message.orEmpty()
    private fun setBusy(value: Boolean) {
        busy = value
        saveButton.text = if (value) "Guardando…" else "Guardar y generar código"
        saveButton.isEnabled = !value
        saveButton.alpha = if (value) 0.72f else 1f
    }
    private fun setStatus(message: String, error: Boolean) {
        val target = when {
            showingPage && ::browserStatus.isInitialized -> browserStatus
            creatingCode && ::createStatus.isInitialized -> createStatus
            else -> status
        }
        target.text = message
        target.setTextColor(if (error) RED else MUTED)
    }

    override fun onBackPressed() {
        when {
            showingPage && inlineBrowser?.canGoBack() == true -> inlineBrowser?.goBack()
            showingPage -> hideInlineBrowser()
            creatingCode -> setCreateMode(false)
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        inlineDownloadHandler.removeCallbacks(inlineDownloadPoll)
        activeDirectInlineDownload?.let { it.cancelled = true; it.connection?.disconnect() }
        inlineBrowser?.destroy()
        super.onDestroy()
    }
    private fun copyCode(code: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Código", code))
        Toast.makeText(this, "Código copiado", Toast.LENGTH_SHORT).show()
    }
    private fun hideKeyboard(view: EditText) {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(view.windowToken, 0)
    }
    private fun randomCode() = (1..7).map { ('0'..'9').random() }.joinToString("")
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun matchWrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun label(value: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    companion object {
        private val PRIMARY = Color.rgb(7, 23, 48)
        private val ACCENT = Color.rgb(0, 177, 239)
        private val DARK = Color.rgb(8, 42, 78)
        private val BG = Color.rgb(243, 248, 253)
        private val INK = Color.rgb(8, 28, 54)
        private val MUTED = Color.rgb(94, 113, 135)
        private val RED = Color.rgb(172, 52, 43)
        private val LINE = Color.rgb(215, 228, 241)
        private const val INLINE_DOWNLOAD_PERMISSION = 713
        private const val REQUEST_R2_APK_PICK = 714
        private const val MAX_R2_APK_SIZE = 500L * 1024L * 1024L
    }
}

class BrowserActivity : Activity() {
    private lateinit var browser: WebView
    private lateinit var address: EditText
    private lateinit var pageTitle: TextView
    private lateinit var progress: ProgressBar
    private data class PendingDownload(val url: String, val userAgent: String, val contentDisposition: String?, val mimeType: String?)
    private data class DownloadJob(val id: Long, val filename: String, val mimeType: String?)
    private var pendingDownload: PendingDownload? = null
    private var currentDownload: DownloadJob? = null
    private var downloadDialog: AlertDialog? = null
    private var downloadProgressLabel: TextView? = null
    private var downloadProgressBar: ProgressBar? = null
    private var pendingInstallUri: Uri? = null
    private val downloadHandler = Handler(Looper.getMainLooper())
    private val downloadPoll = object : Runnable {
        override fun run() { pollDownload() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        buildBrowser()
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (url.startsWith("https://") || url.startsWith("http://")) load(url)
        else finish()
    }

    override fun onResume() {
        super.onResume()
        val uri = pendingInstallUri
        if (uri != null && android.os.Build.VERSION.SDK_INT >= 26 && packageManager.canRequestPackageInstalls()) {
            pendingInstallUri = null
            launchPackageInstaller(uri)
        }
    }

    private fun buildBrowser() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(9))
            background = android.graphics.drawable.ColorDrawable(PRIMARY)
        }
        val brand = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        brand.addView(TextView(this).apply {
            text = "‹"
            textSize = 32f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener { if (browser.canGoBack()) browser.goBack() else finish() }
        }, LinearLayout.LayoutParams(dp(40), dp(42)))
        brand.addView(TextView(this).apply {
            text = "DOWFORGE"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        brand.addView(TextView(this).apply {
            text = "⌂"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener {
                startActivity(Intent(this@BrowserActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }, LinearLayout.LayoutParams(dp(38), dp(42)))
        brand.addView(TextView(this).apply {
            text = "↻"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener { browser.reload() }
        }, LinearLayout.LayoutParams(dp(38), dp(42)))
        header.addView(brand)

        val addressBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(3), 0)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(10).toFloat()
            }
        }
        address = EditText(this).apply {
            hint = "Dirección web"
            textSize = 13f
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(11), 0, dp(8), 0)
            background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            setTextColor(INK)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) { loadAddress(); true } else false
            }
        }
        addressBar.addView(address, LinearLayout.LayoutParams(0, dp(43), 1f))
        addressBar.addView(TextView(this).apply {
            text = "➜"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(ACCENT)
            setOnClickListener { loadAddress() }
        }, LinearLayout.LayoutParams(dp(35), dp(43)))
        header.addView(addressBar)
        root.addView(header)
        pageTitle = TextView(this).apply {
            textSize = 12f
            setTextColor(MUTED)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(12), dp(3), dp(12), dp(4))
        }
        root.addView(pageTitle)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFF4E1D4.toInt())
        }
        root.addView(progress, matchWrap().apply { height = dp(2) })
        browser = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "http" || uri.scheme == "https") return false
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                        true
                    } catch (_: Exception) { true }
                }
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    address.setText(url)
                    pageTitle.text = "Cargando página…"
                }
                override fun onPageFinished(view: WebView, url: String) {
                    address.setText(url)
                    if (view.title.isNullOrBlank()) pageTitle.text = url else pageTitle.text = view.title
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    this@BrowserActivity.progress.progress = newProgress
                    this@BrowserActivity.progress.visibility = if (newProgress >= 100) android.view.View.GONE else android.view.View.VISIBLE
                }
                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (!title.isNullOrBlank()) pageTitle.text = title
                }
            }
            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                startDownload(downloadUrl, userAgent, contentDisposition, mimeType)
            }
        }
        root.addView(browser, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun load(url: String) {
        address.setText(url)
        browser.loadUrl(url)
    }
    private fun loadAddress() {
        var target = address.text.toString().trim()
        if (target.isNotBlank() && !target.startsWith("http://") && !target.startsWith("https://")) target = "https://$target"
        if (target.isNotBlank() && android.util.Patterns.WEB_URL.matcher(target).matches()) load(target)
    }
    private fun startDownload(downloadUrl: String, userAgent: String, contentDisposition: String?, mimeType: String?) {
        try {
            if (currentDownload != null) {
                Toast.makeText(this, "Espera a que termine la descarga actual.", Toast.LENGTH_LONG).show()
                return
            }
            val uri = Uri.parse(downloadUrl)
            if (uri.scheme != "https" && uri.scheme != "http") {
                Toast.makeText(this, "Este tipo de descarga no es compatible.", Toast.LENGTH_LONG).show()
                return
            }
            if (android.os.Build.VERSION.SDK_INT < 29 &&
                checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                pendingDownload = PendingDownload(downloadUrl, userAgent, contentDisposition, mimeType)
                requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_DOWNLOAD_PERMISSION)
                return
            }
            val filename = URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .ifBlank { "descarga" }
            ensureDowforgeDownloadDirectory()
            val request = DownloadManager.Request(uri).apply {
                setTitle(filename)
                setDescription("Descargando desde DOWFORGE")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$DOWFORGE_DOWNLOAD_DIRECTORY/$filename")
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                if (userAgent.isNotBlank()) addRequestHeader("User-Agent", userAgent)
                android.webkit.CookieManager.getInstance().getCookie(downloadUrl)?.let {
                    addRequestHeader("Cookie", it)
                }
                address.text.toString().takeIf { it.isNotBlank() }?.let {
                    addRequestHeader("Referer", it)
                }
            }
            val id = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            currentDownload = DownloadJob(id, filename, mimeType)
            showDownloadProgress()
            downloadHandler.postDelayed(downloadPoll, 350)
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo iniciar la descarga: ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showDownloadProgress() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(8))
        }
        downloadProgressLabel = TextView(this).apply {
            text = "Preparando descarga…"
            textSize = 14f
            setTextColor(Color.rgb(45, 45, 48))
            setPadding(0, dp(5), 0, dp(11))
        }
        downloadProgressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
            progressTintList = ColorStateList.valueOf(ACCENT)
        }
        content.addView(downloadProgressLabel)
        content.addView(downloadProgressBar, matchWrap().apply { height = dp(8) })
        downloadDialog = AlertDialog.Builder(this)
            .setTitle("Estado")
            .setView(content)
            .setNegativeButton("Cancelar") { _, _ -> cancelDownload() }
            .setCancelable(false)
            .create()
        downloadDialog?.show()
    }

    private fun pollDownload() {
        val job = currentDownload ?: return
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val cursor = manager.query(DownloadManager.Query().setFilterById(job.id))
        if (cursor == null) {
            downloadHandler.postDelayed(downloadPoll, 500)
            return
        }
        cursor.use {
            if (!it.moveToFirst()) {
                downloadHandler.postDelayed(downloadPoll, 500)
                return
            }
            val state = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val downloaded = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            when (state) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val fileUri = manager.getUriForDownloadedFile(job.id)
                    currentDownload = null
                    downloadDialog?.dismiss()
                    downloadDialog = null
                    downloadProgressLabel = null
                    downloadProgressBar = null
                    if (fileUri != null) showDownloadComplete(job, fileUri)
                    else showDownloadFailure("No se pudo abrir el archivo descargado.")
                }
                DownloadManager.STATUS_FAILED -> {
                    val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    currentDownload = null
                    downloadDialog?.dismiss()
                    downloadDialog = null
                    downloadProgressLabel = null
                    downloadProgressBar = null
                    showDownloadFailure(downloadFailureReason(reason))
                }
                else -> {
                    updateDownloadProgress(downloaded, total, state)
                    downloadHandler.postDelayed(downloadPoll, 400)
                }
            }
        }
    }

    private fun updateDownloadProgress(downloaded: Long, total: Long, state: Int) {
        val bar = downloadProgressBar ?: return
        if (total > 0) {
            bar.isIndeterminate = false
            bar.progress = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
            downloadProgressLabel?.text = "Progreso de descarga: ${formatSize(downloaded)} / ${formatSize(total)}"
        } else {
            bar.isIndeterminate = true
            downloadProgressLabel?.text = when (state) {
                DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> "Preparando descarga…"
                else -> "Descargando: ${formatSize(downloaded)}"
            }
        }
    }

    private fun showDownloadComplete(job: DownloadJob, fileUri: Uri) {
        val filePath = java.io.File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "$DOWFORGE_DOWNLOAD_DIRECTORY${java.io.File.separator}${job.filename}"
        ).absolutePath
        val isApk = job.filename.endsWith(".apk", ignoreCase = true) ||
            job.mimeType.equals("application/vnd.android.package-archive", ignoreCase = true)
        if (isApk) {
            Toast.makeText(this, "APK descargada. Abriendo el instalador…", Toast.LENGTH_LONG).show()
            installApk(fileUri)
            return
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Estado")
            .setMessage("Archivo descargado correctamente en:\n\n$filePath")
        dialog.setPositiveButton("Eliminar") { _, _ ->
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(job.id)
            Toast.makeText(this, "Archivo eliminado.", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("Listo", null)
        dialog.show()
    }

    private fun installApk(uri: Uri) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            pendingInstallUri = uri
            AlertDialog.Builder(this)
                .setTitle("Permitir instalación")
                .setMessage("Android debe permitir que DOWFORGE instale este APK. Activa “Permitir desde esta fuente” y vuelve a la app.")
                .setNegativeButton("Cancelar") { _, _ -> pendingInstallUri = null }
                .setPositiveButton("Abrir ajustes") { _, _ ->
                    startActivity(Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    ))
                }
                .show()
            return
        }
        launchPackageInstaller(uri)
    }

    private fun launchPackageInstaller(uri: Uri) {
        try {
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
        } catch (e: Exception) {
            Toast.makeText(this, "Android no pudo abrir el instalador: ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
        }
    }

    private fun cancelDownload() {
        downloadHandler.removeCallbacks(downloadPoll)
        currentDownload?.let { (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(it.id) }
        currentDownload = null
        downloadProgressLabel = null
        downloadProgressBar = null
        downloadDialog = null
        Toast.makeText(this, "Descarga cancelada.", Toast.LENGTH_SHORT).show()
    }

    private fun showDownloadFailure(message: String) {
        AlertDialog.Builder(this).setTitle("Descarga fallida").setMessage(message)
            .setPositiveButton("Cerrar", null).show()
    }

    private fun downloadFailureReason(reason: Int) = when (reason) {
        DownloadManager.ERROR_CANNOT_RESUME -> "El servidor interrumpió una descarga que no se pudo reanudar."
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "No se encontró el almacenamiento para guardar el archivo."
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "Ya existe un archivo con ese nombre en Descargas."
        DownloadManager.ERROR_FILE_ERROR -> "Android no pudo escribir el archivo."
        DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "El servidor no pudo entregar el archivo."
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "No hay espacio suficiente en el dispositivo."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "El servidor redirigió demasiadas veces la descarga."
        else -> "Android canceló la descarga (código $reason)."
    }

    private fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1) String.format(java.util.Locale.getDefault(), "%.1f MB", mb)
        else String.format(java.util.Locale.getDefault(), "%.0f KB", bytes / 1024.0)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_DOWNLOAD_PERMISSION) return
        val pending = pendingDownload
        pendingDownload = null
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED && pending != null) {
            startDownload(pending.url, pending.userAgent, pending.contentDisposition, pending.mimeType)
        } else {
            Toast.makeText(this, "Se necesita permiso para guardar el archivo en Descargas.", Toast.LENGTH_LONG).show()
        }
    }
    override fun onBackPressed() {
        if (::browser.isInitialized && browser.canGoBack()) browser.goBack() else super.onBackPressed()
    }
    override fun onDestroy() {
        downloadHandler.removeCallbacks(downloadPoll)
        if (::browser.isInitialized) browser.destroy()
        super.onDestroy()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun matchWrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    companion object { const val EXTRA_URL = "extra_url"; private const val REQUEST_DOWNLOAD_PERMISSION = 712; private val INK = Color.rgb(8, 28, 54); private val MUTED = Color.rgb(94, 113, 135); private val PRIMARY = Color.rgb(7, 23, 48); private val ACCENT = Color.rgb(0, 177, 239) }
}
