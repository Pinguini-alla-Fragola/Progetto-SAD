package it.unina.picus.app;

import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebView;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;
import com.getcapacitor.BridgeActivity;

/**
 * Apre PICUS nella WebView di Capacitor e aggiunge quello che il sito da solo non può fare:
 * passkey, download dei file, tasto Indietro, avviso di una nuova versione dell'app, salvataggio dei cookie quando
 * l'app va in secondo piano e notifiche sul telefono ({@link NotifichePicus}).
 */
public class MainActivity extends BridgeActivity {

    private ControlloVersione controlloVersione;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(NotifichePicus.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        if (getBridge() == null) {
            return;
        }
        WebView webView = getBridge().getWebView();
        abilitaPasskey(webView);
        webView.setDownloadListener(new Scaricamenti(this));
        getOnBackPressedDispatcher().addCallback(this, new IndietroNellaPagina(webView));
        String aggiornamenti = getBridge().getConfig()
                .getPluginConfiguration("AggiornamentiPicus")
                .getString("indirizzo");
        controlloVersione = new ControlloVersione(this, aggiornamenti);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (controlloVersione != null) {
            controlloVersione.controllaSeServe();
        }
    }

    /**
     * La WebView scrive i cookie sul disco solo ogni tanto: se l'app viene chiusa subito dopo l'accesso, il cookie di
     * «Resta connesso su questo dispositivo» andrebbe perso. Si salvano ogni volta che l'app passa in secondo piano.
     */
    @Override
    public void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    public void onDestroy() {
        if (controlloVersione != null) {
            controlloVersione.chiudi();
        }
        super.onDestroy();
    }

    /** Le passkey passano dal Gestore credenziali di Android, legato al sito da assetlinks.json. */
    private static void abilitaPasskey(WebView webView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
            WebSettingsCompat.setWebAuthenticationSupport(
                    webView.getSettings(), WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP);
        }
    }

    /** Indietro torna alla pagina precedente; dalla prima pagina chiude l'app come al solito. */
    private final class IndietroNellaPagina extends OnBackPressedCallback {

        private final WebView webView;

        IndietroNellaPagina(WebView webView) {
            super(true);
            this.webView = webView;
        }

        @Override
        public void handleOnBackPressed() {
            if (webView.canGoBack()) {
                webView.goBack();
                return;
            }
            setEnabled(false);
            getOnBackPressedDispatcher().onBackPressed();
            setEnabled(true);
        }
    }
}
