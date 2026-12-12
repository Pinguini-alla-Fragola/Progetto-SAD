package it.unina.picus.rendicontazioneremota.interno.integrazioni;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.RichiestaInoltrata;
import it.unina.picus.rendicontazioneremota.interno.applicazione.RispostaInoltrata;
import it.unina.picus.rendicontazioneremota.interno.applicazione.ServizioRendicontazione;

/**
 * Chiamate HTTP al servizio della rendicontazione con {@link HttpURLConnection}: il tempo massimo vale per ogni
 * lettura dal servizio, intestazioni e corpo, così un servizio che si ferma a metà di un file non tiene occupato un
 * thread di PICUS. I corpi passano in streaming in entrambe le direzioni, senza copie in memoria. Il servizio sta
 * nella rete interna: la connessione è sempre diretta, mai attraverso un proxy della JVM.
 */
@Component
@ConditionalOnProperty(name = ImpostazioniRendicontazione.PROPRIETA_INOLTRO_REMOTO, havingValue = "true")
class ClientServizioRendicontazione implements ServizioRendicontazione {

    private static final String PRONTEZZA = "/actuator/health/readiness";
    private static final Duration ATTESA_PRONTEZZA = Duration.ofSeconds(2);

    private final ImpostazioniRendicontazione impostazioni;

    ClientServizioRendicontazione(ImpostazioniRendicontazione impostazioni) {
        this.impostazioni = impostazioni;
    }

    @Override
    public RispostaInoltrata invia(RichiestaInoltrata richiesta, Duration attesaLettura) throws IOException {
        String indirizzo = impostazioni.servizio() + richiesta.percorso()
                + (richiesta.query() == null || richiesta.query().isEmpty() ? "" : "?" + richiesta.query());
        HttpURLConnection connessione = apri(URI.create(indirizzo), attesaLettura);
        try {
            connessione.setRequestMethod(richiesta.metodo());
            richiesta.intestazioni().forEach((nome, valori) -> valori
                    .forEach(valore -> connessione.addRequestProperty(nome, valore)));
            if (richiesta.corpo() != null && conCorpo(richiesta.metodo())) {
                invia(connessione, richiesta);
            }
            int stato = connessione.getResponseCode();
            return new RispostaInoltrata(stato, intestazioni(connessione), corpo(connessione, stato));
        } catch (IOException | RuntimeException e) {
            connessione.disconnect();
            throw e;
        }
    }

    @Override
    public boolean pronto() {
        try {
            HttpURLConnection connessione = apri(URI.create(impostazioni.servizio() + PRONTEZZA), ATTESA_PRONTEZZA);
            int stato = connessione.getResponseCode();
            try (InputStream corpo = corpo(connessione, stato)) {
                corpo.transferTo(OutputStream.nullOutputStream());
            }
            return stato / 100 == 2;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private HttpURLConnection apri(URI indirizzo, Duration attesaLettura) throws IOException {
        HttpURLConnection connessione = (HttpURLConnection) indirizzo.toURL().openConnection(Proxy.NO_PROXY);
        connessione.setConnectTimeout(Math.toIntExact(impostazioni.connessione().toMillis()));
        connessione.setReadTimeout(Math.toIntExact(attesaLettura.toMillis()));
        connessione.setInstanceFollowRedirects(false);
        connessione.setUseCaches(false);
        return connessione;
    }

    private static boolean conCorpo(String metodo) {
        return "POST".equals(metodo) || "PUT".equals(metodo) || "PATCH".equals(metodo) || "DELETE".equals(metodo);
    }

    private static void invia(HttpURLConnection connessione, RichiestaInoltrata richiesta) throws IOException {
        connessione.setDoOutput(true);
        if (richiesta.lunghezza() >= 0) {
            connessione.setFixedLengthStreamingMode(richiesta.lunghezza());
        } else {
            connessione.setChunkedStreamingMode(0);
        }
        try (OutputStream uscita = connessione.getOutputStream()) {
            richiesta.corpo().transferTo(uscita);
        }
    }

    private static Map<String, List<String>> intestazioni(HttpURLConnection connessione) {
        Map<String, List<String>> intestazioni = new LinkedHashMap<>();
        connessione.getHeaderFields().forEach((nome, valori) -> {
            if (nome != null) {
                intestazioni.put(nome, List.copyOf(valori));
            }
        });
        return intestazioni;
    }

    /** Il corpo degli errori sta nello stream di errore; chiuderlo lascia la connessione al pool della JVM. */
    private static InputStream corpo(HttpURLConnection connessione, int stato) throws IOException {
        InputStream corpo = stato >= 400 ? connessione.getErrorStream() : connessione.getInputStream();
        return corpo == null ? InputStream.nullInputStream() : corpo;
    }
}
