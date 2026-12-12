package it.unina.picus.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;
import androidx.appcompat.app.AlertDialog;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Controlla, all'avvio e poi al massimo ogni sei ore, se nella release «app-ultima» c'è un APK più
 * recente. Se c'è, propone di scaricarlo dal browser: l'app non installa nulla da sola.
 */
final class ControlloVersione {

    private static final String ETICHETTA = "PicusVersione";
    private static final long INTERVALLO_MS = 6 * 60 * 60 * 1000L;
    private static final long RINVIO_MS = 24 * 60 * 60 * 1000L;
    private static final int TEMPO_MASSIMO_MS = 10_000;
    private static final int DIMENSIONE_MASSIMA = 64 * 1024;
    private static final String PREFERENZE = "aggiornamenti";
    private static final String RINVIATA = "versioneRinviata";
    private static final String RINVIATA_IL = "rinviataIl";

    private final Activity attivita;
    private final String base;
    private final ExecutorService esecutore = Executors.newSingleThreadExecutor();
    private long ultimoControllo = -INTERVALLO_MS;
    private boolean inCorso;

    ControlloVersione(Activity attivita, String base) {
        this.attivita = attivita;
        this.base = base == null ? "" : base.trim().replaceAll("/+$", "");
    }

    void controllaSeServe() {
        long adesso = SystemClock.elapsedRealtime();
        if (base.isEmpty() || inCorso || adesso - ultimoControllo < INTERVALLO_MS) {
            return;
        }
        inCorso = true;
        ultimoControllo = adesso;
        esecutore.execute(() -> {
            Disponibile disponibile = cerca();
            attivita.runOnUiThread(() -> {
                inCorso = false;
                if (disponibile != null) {
                    proponi(disponibile);
                }
            });
        });
    }

    void chiudi() {
        esecutore.shutdownNow();
    }

    private Disponibile cerca() {
        try {
            JSONObject descrizione = new JSONObject(leggi(base + "/versione.json"));
            String versione = descrizione.getString("versione");
            String file = descrizione.getJSONObject("file").optString("android", "");
            if (file.isEmpty() || !Versioni.piuRecente(versione, installata())) {
                return null;
            }
            return new Disponibile(versione, base + "/" + Uri.encode(file));
        } catch (IOException | JSONException | PackageManager.NameNotFoundException e) {
            // Senza rete o senza release si riprova al prossimo controllo.
            Log.i(ETICHETTA, "Controllo della versione non riuscito: " + e.getMessage());
            return null;
        }
    }

    private String installata() throws PackageManager.NameNotFoundException {
        return attivita.getPackageManager()
                .getPackageInfo(attivita.getPackageName(), 0)
                .versionName;
    }

    private static String leggi(String indirizzo) throws IOException {
        HttpURLConnection connessione = (HttpURLConnection) new URL(indirizzo).openConnection();
        connessione.setConnectTimeout(TEMPO_MASSIMO_MS);
        connessione.setReadTimeout(TEMPO_MASSIMO_MS);
        connessione.setUseCaches(false);
        try {
            if (connessione.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("risposta " + connessione.getResponseCode());
            }
            try (InputStream corpo = connessione.getInputStream()) {
                ByteArrayOutputStream letto = new ByteArrayOutputStream();
                byte[] blocco = new byte[4096];
                int n;
                while ((n = corpo.read(blocco)) != -1) {
                    if (letto.size() + n > DIMENSIONE_MASSIMA) {
                        throw new IOException("versione.json troppo grande");
                    }
                    letto.write(blocco, 0, n);
                }
                return letto.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            connessione.disconnect();
        }
    }

    private void proponi(Disponibile disponibile) {
        if (attivita.isFinishing() || attivita.isDestroyed() || rinviata(disponibile.versione())) {
            return;
        }
        new AlertDialog.Builder(attivita)
                .setTitle(R.string.nuova_versione_titolo)
                .setMessage(attivita.getString(R.string.nuova_versione_testo, disponibile.versione()))
                .setPositiveButton(R.string.nuova_versione_scarica, (dialogo, quale) -> apri(disponibile.indirizzo()))
                .setNegativeButton(R.string.nuova_versione_dopo, (dialogo, quale) -> rinvia(disponibile.versione()))
                .show();
    }

    private void apri(String indirizzo) {
        try {
            attivita.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(indirizzo)));
        } catch (ActivityNotFoundException e) {
            Log.w(ETICHETTA, "Nessun browser per scaricare l'aggiornamento");
        }
    }

    private boolean rinviata(String versione) {
        SharedPreferences preferenze = attivita.getSharedPreferences(PREFERENZE, Context.MODE_PRIVATE);
        return versione.equals(preferenze.getString(RINVIATA, null))
                && System.currentTimeMillis() - preferenze.getLong(RINVIATA_IL, 0) < RINVIO_MS;
    }

    private void rinvia(String versione) {
        attivita.getSharedPreferences(PREFERENZE, Context.MODE_PRIVATE)
                .edit()
                .putString(RINVIATA, versione)
                .putLong(RINVIATA_IL, System.currentTimeMillis())
                .apply();
    }

    private static final class Disponibile {

        private final String versione;
        private final String indirizzo;

        Disponibile(String versione, String indirizzo) {
            this.versione = versione;
            this.indirizzo = indirizzo;
        }

        String versione() {
            return versione;
        }

        String indirizzo() {
            return indirizzo;
        }
    }
}
