package app.yakala

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Sitenin kendi giriş sayfasını gösterir. Şifre uygulamaya değil doğrudan siteye gider. */
class LoginActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var site: Site
    private var seen = false
    private val poll = object : Runnable {
        override fun run() {
            if (Accounts.signedIn(site) && !seen) {
                // Site kalan çerezlerini de yazsın diye kapanmadan önce kısa bir süre bekle.
                seen = true
                web.postDelayed(this, 2000)
            } else if (seen) {
                CookieManager.getInstance().flush()
                setResult(Activity.RESULT_OK)
                finish()
            } else web.postDelayed(this, 1000)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        site = Site.of(intent.getStringExtra("site")) ?: return finish()
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // Google, "wv" (gömülü tarayıcı) işaretli girişleri reddediyor.
        web.settings.userAgentString = web.settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            // instagram:// gibi uygulama açan adresleri yok say, sayfada kal.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme !in setOf("http", "https")
        }
        setContentView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(web) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            (v.layoutParams as ViewGroup.MarginLayoutParams).setMargins(b.left, b.top, b.right, b.bottom)
            v.requestLayout()
            insets
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (web.canGoBack()) web.goBack() else finish() }
        })
        web.loadUrl(site.url)
        web.postDelayed(poll, 1000)
    }

    override fun onDestroy() {
        if (::web.isInitialized) { web.removeCallbacks(poll); web.destroy() }
        super.onDestroy()
    }
}
