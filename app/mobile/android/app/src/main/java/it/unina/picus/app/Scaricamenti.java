package it.unina.picus.app;

import android.Manifest;
import android.app.DownloadManager;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
 * accesso alla memoria: l'app lo chiede al primo download e intanto tiene il file in attesa,
 * anche se Android ricrea l'attività mentre la richiesta del permesso è aperta.
 */
final class Scaricamenti implements DownloadListener {

    /** Chiave dello stato salvato dell'attività che conserva il file in attesa. */
    private static final String IN_ATTESA = "scaricamento_in_attesa";
    private static final String URL = "url";
    private static final String USER_AGENT = "userAgent";
    private static final String DISPOSIZIONE = "contentDisposition";
    private static final String TIPO = "mimetype";

    private final ComponentActivity attivita;
    private final ActivityResultLauncher<String> permessoMemoria;
    private Bundle inAttesa;

    /**
     * Va creato in onCreate, dopo super.onCreate: lì si registra il permesso e si recupera
     * il file in attesa, prima che Android consegni la risposta all'attività ricreata.
     */
    Scaricamenti(ComponentActivity attivita) {
        this.attivita = attivita;
        this.permessoMemoria = attivita.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), this::rispostaPermesso);
        Bundle salvato = attivita.getSavedStateRegistry().consumeRestoredStateForKey(IN_ATTESA);
        inAttesa = salvato != null && salvato.containsKey(URL) ? salvato : null;
        attivita.getSavedStateRegistry().registerSavedStateProvider(IN_ATTESA,
                () -> inAttesa != null ? inAttesa : new Bundle());
    }

    @Override
    public void onDownloadStart(String url, String userAgent, String contentDisposition,
            String mimetype, long contentLength) {
        if (!"https".equalsIgnoreCase(Uri.parse(url).getScheme())) {
            avvisa(R.string.scaricamento_non_disponibile);
            return;
        }
        Bundle scaricamento = new Bundle();
        scaricamento.putString(URL, url);
        scaricamento.putString(USER_AGENT, userAgent);
        scaricamento.putString(DISPOSIZIONE, contentDisposition);
        scaricamento.putString(TIPO, mimetype);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && ContextCompat.checkSelfPermission(attivita, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            inAttesa = scaricamento;
            permessoMemoria.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            return;
        }
        accoda(scaricamento);
    }

    private void rispostaPermesso(boolean concesso) {
        Bundle scaricamento = inAttesa;
        inAttesa = null;
        if (!concesso) {
            avvisa(R.string.scaricamento_senza_permesso);
        } else if (scaricamento == null) {
            // Il file in attesa non c'è più: si chiede di toccarlo di nuovo invece di perderlo in silenzio.
            avvisa(R.string.scaricamento_riprova);
        } else {
            accoda(scaricamento);
        }
    }

    /** La richiesta si prepara solo adesso, con i cookie della sessione di questo momento. */
    private void accoda(Bundle scaricamento) {
        String url = scaricamento.getString(URL);
        Uri indirizzo = Uri.parse(url);
        String nome = NomeFile.da(scaricamento.getString(DISPOSIZIONE), indirizzo.getLastPathSegment());
        DownloadManager.Request richiesta = new DownloadManager.Request(indirizzo)
                .setTitle(nome)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        String tipo = scaricamento.getString(TIPO);
        if (tipo != null && !tipo.trim().isEmpty()) {
            richiesta.setMimeType(tipo);
        }
        String cookie = CookieManager.getInstance().getCookie(url);
        if (cookie != null) {
            richiesta.addRequestHeader("Cookie", cookie);
        }
        String userAgent = scaricamento.getString(USER_AGENT);
        if (userAgent != null) {
            richiesta.addRequestHeader("User-Agent", userAgent);
        }
        DownloadManager gestore = attivita.getSystemService(DownloadManager.class);
        if (gestore == null || !impostaDestinazione(richiesta, nome)) {
            avvisa(R.string.scaricamento_non_disponibile);
            return;
        }
        gestore.enqueue(richiesta);
        Toast.makeText(attivita, attivita.getString(R.string.scaricamento_avviato, nome),
                Toast.LENGTH_SHORT).show();
    }

    private void avvisa(int messaggio) {
        Toast.makeText(attivita, messaggio, Toast.LENGTH_LONG).show();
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
