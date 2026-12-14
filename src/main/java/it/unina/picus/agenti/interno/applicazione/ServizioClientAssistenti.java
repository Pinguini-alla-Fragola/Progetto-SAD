package it.unina.picus.agenti.interno.applicazione;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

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
    private final CacheLimitata<Letto> validi = new CacheLimitata<>(DOCUMENTI_IN_MEMORIA);
    private final CacheLimitata<Letto> rifiutati = new CacheLimitata<>(DOCUMENTI_IN_MEMORIA);
    private final ConcurrentHashMap<String, CompletableFuture<Optional<DocumentoClient>>> inCorso =
            new ConcurrentHashMap<>();
    private final Semaphore posti = new Semaphore(16);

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
        var lettura = new CompletableFuture<Optional<DocumentoClient>>();
        var avviata = inCorso.putIfAbsent(clientId, lettura);
        if (avviata != null) {
            return avviata.join();
        }
        try {
            var esito = consulta(indirizzo, ammessi);
            lettura.complete(esito);
            return esito;
        } finally {
            lettura.complete(Optional.empty());
            inCorso.remove(clientId, lettura);
        }
    }

    /**
     * Registra per il Banco il tentativo di collegare un assistente da un dominio non ammesso. Il nome si legge dal
     * documento del client solo per il primo tentativo in sospeso da quel dominio, con le stesse protezioni dei
     * documenti ammessi; se non si legge resta il dominio.
     *
     * @param attore account che ha provato a collegarlo
     * @param clientId indirizzo del documento del client
     * @return {@code false} se l'indirizzo non è quello di un documento
     */
    public boolean registraTentativo(IdentitaAutenticata attore, String clientId) {
        URI indirizzo = indirizzo(clientId);
        if (indirizzo == null) {
            return false;
        }
        String host;
        try {
            host = DominiAmmessi.normalizza(indirizzo.getHost());
        } catch (IllegalArgumentException e) {
            return false;
        }
        String nome = null;
        if (!impostazioni.tentativoInSospeso(host) && posti.tryAcquire()) {
            try {
                nome = documenti.leggi(indirizzo, new DominiAmmessi(Set.of(host))).nome();
            } catch (RuntimeException e) {
                LOG.info("Documento del client non ammesso {} non letto", host);
            } finally {
                posti.release();
            }
        }
        impostazioni.registraTentativo(attore, host, nome);
        return true;
    }

    /** Un percorso inesistente non può espellere un documento valido dalla cache. */
    private Optional<DocumentoClient> consulta(URI indirizzo, DominiAmmessi ammessi) {
        String id = indirizzo.toString();
        Instant adesso = clock.instant();
        Letto valido = validi.get(id);
        if (valido != null && adesso.isBefore(valido.scadenza())) {
            return valido.documento();
        }
        Letto errore = rifiutati.get(id);
        if ((errore != null && adesso.isBefore(errore.scadenza())) || !posti.tryAcquire()) {
            return Optional.empty();
        }
        try {
            var documento = Optional.of(documenti.leggi(indirizzo, ammessi));
            validi.put(id, new Letto(adesso.plus(VALIDITA_DOCUMENTO), documento));
            return documento;
        } catch (DocumentoClientNonValidoException e) {
            rifiutati.put(id, new Letto(adesso.plus(Duration.ofMinutes(2)), Optional.empty()));
            LOG.warn("Client {} non accettato: {}", indirizzo.getHost(), e.getMessage());
            return Optional.empty();
        } finally {
            posti.release();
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

    private record Letto(Instant scadenza, Optional<DocumentoClient> documento) {}
}
