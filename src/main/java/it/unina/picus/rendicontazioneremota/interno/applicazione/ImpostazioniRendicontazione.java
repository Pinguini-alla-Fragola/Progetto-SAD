package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configurazione {@code picus.rendicontazione}: quale percorso risponde alle API del monitoraggio, dove sta il
 * servizio, se le scritture sono sospese per il travaso dei dati e i tempi massimi dell'inoltro.
 */
@Component
public class ImpostazioniRendicontazione {

    /** Proprietà dell'interruttore: {@code true} inoltra al servizio, {@code false} (predefinito) resta locale. */
    public static final String PROPRIETA_INOLTRO_REMOTO = "picus.rendicontazione.remota";

    private static final Set<String> SCHEMI = Set.of("http", "https");

    private final boolean remota;
    private final URI servizio;
    private final boolean scrittureSospese;
    private final Duration connessione;
    private final Duration risposta;
    private final Duration esportazione;

    ImpostazioniRendicontazione(@Value("${" + PROPRIETA_INOLTRO_REMOTO + ":false}") boolean remota,
            @Value("${picus.rendicontazione.url:}") String servizio,
            @Value("${picus.rendicontazione.scritture-sospese:false}") boolean scrittureSospese,
            @Value("${picus.rendicontazione.timeout.connessione:PT1S}") Duration connessione,
            @Value("${picus.rendicontazione.timeout.risposta:PT5S}") Duration risposta,
            @Value("${picus.rendicontazione.timeout.esportazione:PT60S}") Duration esportazione) {
        this.remota = remota;
        this.servizio = remota ? indirizzo(servizio) : null;
        this.scrittureSospese = scrittureSospese;
        this.connessione = positiva(connessione, "connessione");
        this.risposta = positiva(risposta, "risposta");
        this.esportazione = positiva(esportazione, "esportazione");
    }

    /** {@return se le API del monitoraggio vanno al servizio} */
    public boolean remota() {
        return remota;
    }

    /** {@return indirizzo base del servizio, senza barra finale; solo con l'interruttore acceso} */
    public URI servizio() {
        return Objects.requireNonNull(servizio, "Rendicontazione locale: nessun servizio configurato");
    }

    /** {@return se invii, rettifiche e regole sono sospesi su entrambi i percorsi} */
    public boolean scrittureSospese() {
        return scrittureSospese;
    }

    /** {@return attesa massima per aprire la connessione con il servizio} */
    public Duration connessione() {
        return connessione;
    }

    /** {@return attesa massima di ogni lettura dal servizio per le API in JSON} */
    public Duration risposta() {
        return risposta;
    }

    /** {@return attesa massima di ogni lettura dal servizio per i file Excel e ZIP} */
    public Duration esportazione() {
        return esportazione;
    }

    private static URI indirizzo(String valore) {
        if (valore == null || valore.isBlank()) {
            throw new IllegalStateException(
                    "PICUS_RENDICONTAZIONE_REMOTA è attivo: imposta PICUS_RENDICONTAZIONE_URL con l'indirizzo del servizio");
        }
        URI uri;
        try {
            uri = URI.create(senzaBarreFinali(valore.strip()));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("PICUS_RENDICONTAZIONE_URL non è un indirizzo valido", e);
        }
        if (uri.getHost() == null || uri.getScheme() == null || !SCHEMI.contains(uri.getScheme())) {
            throw new IllegalStateException("PICUS_RENDICONTAZIONE_URL deve essere un indirizzo http o https");
        }
        return uri;
    }

    private static String senzaBarreFinali(String valore) {
        int fine = valore.length();
        while (fine > 0 && valore.charAt(fine - 1) == '/') {
            fine--;
        }
        return valore.substring(0, fine);
    }

    private static Duration positiva(Duration durata, String nome) {
        if (durata == null || durata.isNegative() || durata.isZero()) {
            throw new IllegalStateException("picus.rendicontazione.timeout." + nome + " deve essere positivo");
        }
        return durata;
    }
}
