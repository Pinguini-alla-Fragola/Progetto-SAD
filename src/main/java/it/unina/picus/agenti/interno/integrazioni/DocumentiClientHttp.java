package it.unina.picus.agenti.interno.integrazioni;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.DocumentiClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Legge i documenti dei client in HTTPS, con le cautele contro le richieste verso la rete interna: solo domini ammessi
 * dal Banco (controllati di nuovo qui), verifica preliminare degli indirizzi risolti (limiti in ADR-022), nessun reindirizzamento,
 * tempo massimo breve e documento piccolo.
 */
@Component
class DocumentiClientHttp implements DocumentiClient {

    private static final TypeReference<Map<String, Object>> OGGETTO = new TypeReference<>() {
    };

    private final HttpClient http;
    private final Duration attesa;
    private final int dimensioneMassima;
    private final JsonMapper json = JsonMapper.builder().build();

    DocumentiClientHttp(@Value("${picus.agenti.client.attesa:PT3S}") Duration attesa,
            @Value("${picus.agenti.client.dimensione-massima:5120}") int dimensioneMassima) {
        this.attesa = attesa;
        this.dimensioneMassima = dimensioneMassima;
        this.http = HttpClient.newBuilder().connectTimeout(attesa).followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public DocumentoClient leggi(URI clientId, DominiAmmessi ammessi) {
        if (!ammessi.contains(clientId)) {
            throw new DocumentoClientNonValidoException("dominio non ammesso");
        }
        controllaIndirizzi(clientId.getHost());
        byte[] corpo = scarica(clientId);
        try {
            return DocumentoClient.leggi(clientId, json.readValue(corpo, OGGETTO));
        } catch (JacksonException e) {
            throw new DocumentoClientNonValidoException("JSON non leggibile");
        }
    }

    /**
     * Scarica il documento dopo i controlli sul dominio e sugli indirizzi. La stessa scadenza copre
     * intestazioni e corpo, anche se il server continua a inviare piccoli frammenti.
     *
     * @param indirizzo indirizzo già verificato
     * @return corpo JSON entro il limite di byte configurato
     */
    byte[] scarica(URI indirizzo) {
        HttpRequest richiesta = HttpRequest.newBuilder(indirizzo).timeout(attesa)
                .header("Accept", "application/json").GET().build();
        var invio = http.sendAsync(richiesta, HttpResponse.BodyHandlers.limiting(
                HttpResponse.BodyHandlers.ofByteArray(), dimensioneMassima));
        HttpResponse<byte[]> risposta;
        try {
            risposta = invio.get(attesa.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            invio.cancel(true);
            throw new DocumentoClientNonValidoException("documento troppo lento");
        } catch (InterruptedException e) {
            invio.cancel(true);
            Thread.currentThread().interrupt();
            throw new DocumentoClientNonValidoException("lettura interrotta");
        } catch (ExecutionException e) {
            throw new DocumentoClientNonValidoException(e.getCause() instanceof HttpTimeoutException
                    ? "documento troppo lento" : "lettura non riuscita (limite " + dimensioneMassima + " byte)");
        }
        if (risposta.statusCode() != 200) {
            throw new DocumentoClientNonValidoException("risposta " + risposta.statusCode());
        }
        String tipo = risposta.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
        if (!tipo.contains("json")) {
            throw new DocumentoClientNonValidoException("il documento non è JSON");
        }
        return risposta.body();
    }

    /** Rifiuta un host che punta, anche solo in parte, a indirizzi non pubblici. */
    private static void controllaIndirizzi(String host) {
        InetAddress[] indirizzi;
        try {
            indirizzi = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new DocumentoClientNonValidoException("host sconosciuto");
        }
        for (InetAddress indirizzo : indirizzi) {
            if (!pubblico(indirizzo)) {
                throw new DocumentoClientNonValidoException("host con un indirizzo non pubblico");
            }
        }
    }

    static boolean pubblico(InetAddress indirizzo) {
        if (indirizzo.isAnyLocalAddress() || indirizzo.isLoopbackAddress() || indirizzo.isLinkLocalAddress()
                || indirizzo.isSiteLocalAddress() || indirizzo.isMulticastAddress()) {
            return false;
        }
        byte[] b = indirizzo.getAddress();
        if (indirizzo instanceof Inet4Address) {
            int primo = b[0] & 0xff;
            int secondo = b[1] & 0xff;
            // 0/8, 100.64/10 (CGNAT), 192.0.0/24, 198.18/15 (prove), 240/4 (riservati)
            return primo != 0 && !(primo == 100 && secondo >= 64 && secondo <= 127)
                    && !(primo == 192 && secondo == 0 && (b[2] & 0xff) == 0)
                    && !(primo == 198 && (secondo == 18 || secondo == 19)) && primo < 240;
        }
        if (indirizzo instanceof Inet6Address) {
            int primo = b[0] & 0xff;
            // Solo unicast globale 2000::/3. Esclude anche NAT64 e indirizzi compatibili IPv4.
            return (primo & 0xe0) == 0x20;
        }
        return false;
    }
}
