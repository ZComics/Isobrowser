package com.zcomics.isobrowser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var tvVpnStatus: TextView
    private lateinit var btnSyncVpn: Button
    private lateinit var btnScanScript: Button
    private lateinit var spinnerProfile: Spinner
    private lateinit var etUrl: EditText
    private lateinit var btnGo: Button
    private lateinit var webContainer: FrameLayout

    private var currentWebView: WebView? = null
    private var currentProfile = "Profile_01"

    private var vpnIp = "Detecting..."
    private var vpnCountry = "US"
    private var vpnCity = "New York"
    private var vpnTimezone = "America/New_York"
    private var vpnLocale = "en-US"
    private var vpnLat = 40.7128
    private var vpnLon = -74.0060

    private val localeMap = mapOf(
        "US" to "en-US", "GB" to "en-GB", "SG" to "en-SG", "JP" to "ja-JP",
        "KR" to "ko-KR", "DE" to "de-DE", "FR" to "fr-FR", "TH" to "th-TH",
        "VN" to "vi-VN", "ID" to "id-ID", "MY" to "ms-MY", "IN" to "en-IN",
        "AU" to "en-AU", "CA" to "en-CA", "HK" to "zh-HK", "TW" to "zh-TW"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvVpnStatus = findViewById(R.id.tvVpnStatus)
        btnSyncVpn = findViewById(R.id.btnSyncVpn)
        btnScanScript = findViewById(R.id.btnScanScript)
        spinnerProfile = findViewById(R.id.spinnerProfile)
        etUrl = findViewById(R.id.etUrl)
        btnGo = findViewById(R.id.btnGo)
        webContainer = findViewById(R.id.webContainer)

        setupProfiles()
        syncVpnLocationAndTime()

        btnSyncVpn.setOnClickListener { syncVpnLocationAndTime() }
        btnScanScript.setOnClickListener { scanCurrentPageAndShowScript() }
        btnGo.setOnClickListener { loadUrlFromInput() }

        etUrl.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                loadUrlFromInput()
                true
            } else false
        }
    }

    private fun setupProfiles() {
        val profiles = (1..20).map { String.format("Profile_%02d", it) }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, profiles)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerProfile.adapter = adapter

        spinnerProfile.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                switchProfile(profiles[position])
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun switchProfile(profileName: String) {
        currentProfile = profileName
        val lastUrl = currentWebView?.url ?: etUrl.text.toString().ifBlank { "https://browserleaks.com/ip" }

        webContainer.removeAllViews()
        currentWebView?.destroy()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix(profileName)
            } catch (_: Exception) {}
        }

        val wv = WebView(this)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.122 Mobile Safari/537.36"
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank()) etUrl.setText(url)
                injectVpnSpoofJs(view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectVpnSpoofJs(view)
                CookieManager.getInstance().flush()
            }
        }

        webContainer.addView(wv)
        currentWebView = wv
        wv.loadUrl(lastUrl)
    }

    private fun loadUrlFromInput() {
        var url = etUrl.text.toString().trim()
        if (url.isEmpty()) return
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        etUrl.setText(url)
        currentWebView?.loadUrl(url)
    }

    private fun syncVpnLocationAndTime() {
        tvVpnStatus.text = "VPN: Detecting IP & Timezone..."
        thread {
            try {
                val conn = URL("https://ipwho.is/").openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)

                if (json.optBoolean("success", false)) {
                    vpnIp = json.optString("ip", "Unknown")
                    vpnCountry = json.optString("country_code", "US")
                    vpnCity = json.optString("city", "")
                    val tzObj = json.optJSONObject("timezone")
                    vpnTimezone = tzObj?.optString("id", "UTC") ?: "UTC"
                    vpnLocale = localeMap[vpnCountry] ?: "en-$vpnCountry"
                    vpnLat = json.optDouble("latitude", 40.7128)
                    vpnLon = json.optDouble("longitude", -74.0060)

                    val sdf = SimpleDateFormat("HH:mm", Locale.US)
                    sdf.timeZone = TimeZone.getTimeZone(vpnTimezone)
                    val localTime = sdf.format(Date())

                    runOnUiThread {
                        tvVpnStatus.text = "[$vpnCountry] $vpnTimezone • $localTime ($vpnIp)"
                        injectVpnSpoofJs(currentWebView)
                        Toast.makeText(this, "Synced: $vpnCountry ($vpnTimezone)", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvVpnStatus.text = "VPN Sync Failed (Check Network)"
                }
            }
        }
    }

    private fun injectVpnSpoofJs(webView: WebView?) {
        val js = "(() => {" +
            "const TZ = '$vpnTimezone';" +
            "const LOC = '$vpnLocale';" +
            "const COORDS = { latitude: $vpnLat, longitude: $vpnLon, accuracy: 25 };" +
            "const orig = Intl.DateTimeFormat.prototype.resolvedOptions;" +
            "Intl.DateTimeFormat.prototype.resolvedOptions = function(...a) {" +
            "  const r = orig.apply(this, a); r.timeZone = TZ; r.locale = LOC; return r;" +
            "};" +
            "try {" +
            "  Object.defineProperty(navigator, 'language', { get: () => LOC });" +
            "  Object.defineProperty(navigator, 'languages', { get: () => [LOC, 'en'] });" +
            "} catch(e) {}" +
            "if (navigator.geolocation) {" +
            "  navigator.geolocation.getCurrentPosition = (cb) => cb({ coords: COORDS, timestamp: Date.now() });" +
            "}" +
            "})();"
        webView?.evaluateJavascript(js, null)
    }

    private fun scanCurrentPageAndShowScript() {
        val wv = currentWebView ?: return
        val scanJs = "(() => {" +
            "const keys = ['claim','check','verify','connect','start','task','quest','sign','join','submit','follow','like','repost'];" +
            "const out = [];" +
            "document.querySelectorAll('button, a, [role=button], input[type=submit]').forEach((el, i) => {" +
            "  const txt = (el.innerText || el.textContent || el.value || '').replace(/\\s+/g, ' ').trim();" +
            "  const id = el.id || '';" +
            "  const low = (txt + ' ' + id).toLowerCase();" +
            "  if ((keys.some(k => low.includes(k)) || el.tagName === 'BUTTON') && (txt || id)) {" +
            "    const sel = id ? '#' + CSS.escape(id) : el.tagName.toLowerCase() + ':nth-of-type(' + (i + 1) + ')';" +
            "    out.push({ text: txt || '(button)', selector: sel });" +
            "  }" +
            "});" +
            "return JSON.stringify(out.slice(0, 25));" +
            "})();"

        wv.evaluateJavascript(scanJs) { rawResult ->
            try {
                val unescaped = JSONTokenerCompat.decodeString(rawResult)
                val arr = JSONArray(unescaped)
                val currentUrl = wv.url ?: "https://example.com"

                val finalScript = buildString {
                    appendLine("// Auto-Generated Script for: $currentUrl")
                    appendLine("// VPN Timezone: $vpnTimezone | Locale: $vpnLocale")
                    appendLine("(async () => {")
                    appendLine("  const sleep = ms => new Promise(r => setTimeout(r, ms));")
                    appendLine("  const targets = $arr;")
                    appendLine("  for (const t of targets) {")
                    appendLine("    const el = document.querySelector(t.selector) || [...document.querySelectorAll('button,a')].find(x => (x.innerText||'').toLowerCase().includes(t.text.toLowerCase()));")
                    appendLine("    if (el) { el.scrollIntoView({behavior:'smooth',block:'center'}); await sleep(800+Math.random()*900); el.click(); await sleep(1500+Math.random()*1500); }")
                    appendLine("  }")
                    appendLine("})();")
                }

                AlertDialog.Builder(this)
                    .setTitle("Scan Result (${arr.length} Actions Found)")
                    .setMessage(finalScript)
                    .setPositiveButton("Copy Script") { _, _ ->
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("AutoScript", finalScript))
                        Toast.makeText(this, "Script Copied!", Toast.LENGTH_SHORT).show()
                    }
                    .setNeutralButton("Run Now") { _, _ ->
                        wv.evaluateJavascript(finalScript, null)
                        Toast.makeText(this, "Running Script...", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Close", null)
                    .show()
            } catch (e: Exception) {
                Toast.makeText(this, "Scan Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentWebView?.canGoBack() == true) {
            currentWebView?.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

object JSONTokenerCompat {
    fun decodeString(raw: String?): String {
        if (raw == null || raw == "null") return "[]"
        var s = raw.trim()
        if (s.startsWith(""") && s.endsWith(""")) {
            s = s.substring(1, s.length - 1)
                .replace("\"", """)
                .replace("\\", "\")
        }
        return s
    }
}
