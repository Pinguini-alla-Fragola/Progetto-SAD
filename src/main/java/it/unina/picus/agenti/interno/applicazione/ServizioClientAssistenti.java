package it.unina.picus.agenti.interno.applicazione;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;

/**
 * Client degli assistenti riconosciuti da PICUS: niente registrazione dinamica, solo client che pubblicano il proprio
 * documento a un indirizzo HTTPS di un dominio ammesso dal Banco. Il documento letto vale dieci minuti; un dominio tolto
 * dall'elenco vale subito, anche per i documenti già letti.
 */
@Service
public class ServizioClientAssistenti {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioClientAssistenti.class);
    private static final Duration VALIDITA_DOCUMENTO = Duration.ofMinutes(10);
    private static final int DOCUMENTI_IN_MEMORIA = 200;

    private final DocumentiClient documenti;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final Clock clock;
    private final Map<String, Letto> letti = new ConcurrentHashMap<>();

    ServizioClientAssistenti(DocumentiClient documenti, ServizioImpostazioniAssistenti impostazioni, Clock clock) {
        this.documenti = documenti;
        this.impostazioni = impostazioni;
        this.clock = clock;
    }

    /**
     * Client con questo identificativo, se è ammesso e il suo documento è valido.
     *
     * @param clientId identificativo indicato dal client: l'indirizzo del suo documento
     * @return il client; vuoto se il dominio non è ammesso o il documento non vale
     */
    public Optional<DocumentoClient> client(String clientId) {
        URI indirizzo = indirizzo(clientId);
        DominiAmmessi ammessi = impostazioni.dominiAmmessi();
        if (indirizzo == null || !ammessi.contains(indirizzo)) {
            return Optional.empty();
        }
        Instant adesso = clock.instant();
        Letto letto = letti.get(clientId);
        if (letto != null && adesso.isBefore(letto.letto().plus(VALIDITA_DOCUMENTO))) {
            return Optional.of(letto.documento());
        }
        try {
            DocumentoClient documento = documenti.leggi(indirizzo, ammessi);
            if (letti.size() >= DOCUMENTI_IN_MEMORIA) {
                letti.clear();
            }
            letti.put(clientId, new Letto(adesso, documento));
            return Optional.of(documento);
        } catch (DocumentoClientNonValidoException e) {
            LOG.warn("Client {} non accettato: {}", indirizzo.getHost(), e.getMessage());
            return Optional.empty();
        }
    }

    private static URI indirizzo(String clientId) {
        if (clientId == null || clientId.length() > 2048) {
            return null;
        }
        try {
            URI uri = new URI(clientId);
            return DominiAmmessi.indirizzoDocumento(uri) ? uri : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private record Letto(Instant letto, DocumentoClient documento) {}
}
