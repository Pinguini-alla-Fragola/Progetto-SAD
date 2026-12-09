package it.unina.picus.app;

import android.app.Activity;
import android.app.DownloadManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.widget.Toast;

/**
 * Scarica gli allegati e i file .ics con il Gestore download di Android, usando la sessione
 * della WebView: senza questo la WebView ignora i link che rispondono con un allegato.
 */
final class Scaricamenti implements DownloadListener {

    private final Activity attivita;

    Scaricamenti(Activity attivita) {
        this.attivita = attivita;
    }

    @Override
    public void onDownloadStart(String url, String userAgent, String contentDisposition,
            String mimetype, long contentLength) {
        Uri indirizzo = Uri.parse(url);
        if (!"https".equalsIgnoreCase(indirizzo.getScheme())) {
            Toast.makeText(attivita, R.string.scaricamento_non_disponibile, Toast.LENGTH_LONG).show();
            return;
        }
        String nome = NomeFile.da(contentDisposition, indirizzo.getLastPathSegment());
        DownloadManager.Request richiesta = new DownloadManager.Request(indirizzo)
                .setTitle(nome)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        if (mimetype != null && !mimetype.trim().isEmpty()) {
            richiesta.setMimeType(mimetype);
        }
        String cookie = CookieManager.getInstance().getCookie(url);
        if (cookie != null) {
            richiesta.addRequestHeader("Cookie", cookie);
        }
        if (userAgent != null) {
            richiesta.addRequestHeader("User-Agent", userAgent);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            richiesta.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nome);
        } else {
            // Prima di Android 10 la cartella Download pubblica chiede un permesso: si usa quella dell'app.
            richiesta.setDestinationInExternalFilesDir(attivita, Environment.DIRECTORY_DOWNLOADS, nome);
        }
        DownloadManager gestore = attivita.getSystemService(DownloadManager.class);
        if (gestore == null) {
            Toast.makeText(attivita, R.string.scaricamento_non_disponibile, Toast.LENGTH_LONG).show();
            return;
        }
        gestore.enqueue(richiesta);
        Toast.makeText(attivita, attivita.getString(R.string.scaricamento_avviato, nome),
                Toast.LENGTH_SHORT).show();
    }
}
