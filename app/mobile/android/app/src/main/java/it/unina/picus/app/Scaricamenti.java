package it.unina.picus.app;

import android.Manifest;
import android.app.DownloadManager;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;

/**
 * Scarica gli allegati e i file .ics con il Gestore download di Android, usando la sessione
 * della WebView: senza questo la WebView ignora i link che rispondono con un allegato.
 * I file vanno nella cartella Download. Fino ad Android 9 scriverci richiede il permesso di
 * accesso alla memoria: l'app lo chiede al primo download e intanto tiene il file in attesa.
 */
final class Scaricamenti implements DownloadListener {

    private final ComponentActivity attivita;
    private final ActivityResultLauncher<String> permessoMemoria;
    private DownloadManager.Request inAttesa;
    private String nomeInAttesa;

    /** Va creato in onCreate: il permesso si registra prima che l'attività sia avviata. */
    Scaricamenti(ComponentActivity attivita) {
        this.attivita = attivita;
        this.permessoMemoria = attivita.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), this::rispostaPermesso);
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && ContextCompat.checkSelfPermission(attivita, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            inAttesa = richiesta;
            nomeInAttesa = nome;
            permessoMemoria.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            return;
        }
        accoda(richiesta, nome);
    }

    private void rispostaPermesso(boolean concesso) {
        DownloadManager.Request richiesta = inAttesa;
        String nome = nomeInAttesa;
        inAttesa = null;
        nomeInAttesa = null;
        if (richiesta == null) {
            return;
        }
        if (concesso) {
            accoda(richiesta, nome);
        } else {
            Toast.makeText(attivita, R.string.scaricamento_senza_permesso, Toast.LENGTH_LONG).show();
        }
    }

    private void accoda(DownloadManager.Request richiesta, String nome) {
        DownloadManager gestore = attivita.getSystemService(DownloadManager.class);
        if (gestore == null || !impostaDestinazione(richiesta, nome)) {
            Toast.makeText(attivita, R.string.scaricamento_non_disponibile, Toast.LENGTH_LONG).show();
            return;
        }
        gestore.enqueue(richiesta);
        Toast.makeText(attivita, attivita.getString(R.string.scaricamento_avviato, nome),
                Toast.LENGTH_SHORT).show();
    }

    private static boolean impostaDestinazione(DownloadManager.Request richiesta, String nome) {
        try {
            richiesta.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nome);
        } catch (IllegalStateException e) {
            // La cartella Download non esiste e non si può creare: memoria non disponibile.
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            rendiVisibile(richiesta);
        }
        return true;
    }

    /** Fino ad Android 9 il file compare nelle app dei file solo dopo la scansione dei media. */
    @SuppressWarnings("deprecation")
    private static void rendiVisibile(DownloadManager.Request richiesta) {
        richiesta.allowScanningByMediaScanner();
    }
}
