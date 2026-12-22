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
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonLeggibileException;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Client degli assistenti riconosciuti da PICUS: niente registrazione dinamica, solo client che pubblicano il proprio
 * documento a un indirizzo HTTPS di un dominio ammesso dal Banco, o il cui documento PICUS custodisce
 * ({@link DocumentiCustoditi}). Il documento letto vale dieci minuti; se poi il suo sito non risponde vale l'ultima
 * copia, per un giorno al massimo, così un collegamento già aperto non si ferma. Un documento che non rispetta più le
 * regole non ha questa tolleranza. Un dominio tolto dall'elenco vale subito, anche per i documenti già letti e per
 * quelli custoditi.
 */
@Service
public class ServizioClientAssistenti {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioClientAssistenti.class);
    private static final Duration VALIDITA_DOCUMENTO = Duration.ofMinutes(10);
    /** Dopo una lettura non riuscita non si riprova prima di questo tempo. */
    private static final Duration RIPOSO = Duration.ofMinutes(2);
    /** Per quanto tempo, dopo la scadenza, l'ultima copia vale se il documento non si riesce a leggere. */
    private static final Duration TOLLERANZA = Duration.ofDays(1);
    private static final int DOCUMENTI_IN_MEMORIA = 200;

    private final DocumentiClient documenti;
    private final DocumentiCustoditi custoditi;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final Clock clock;
    private final CacheLimitata<Letto> validi = new CacheLimitata<>(DOCUMENTI_IN_MEMORIA);
    private final CacheLimitata<Letto> rifiutati = new CacheLimitata<>(DOCUMENTI_IN_MEMORIA);
    private final ConcurrentHashMap<String, CompletableFuture<Optional<DocumentoClient>>> inCorso =
            new ConcurrentHashMap<>();
    private final Semaphore posti = new Semaphore(16);

    ServizioClientAssistenti(DocumentiClient documenti, DocumentiCustoditi custoditi,
            ServizioImpostazioniAssistenti impostazioni, Clock clock) {
        this.documenti = documenti;
        this.custoditi = custoditi;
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
        Optional<DocumentoClient> custodito = custoditi.documento(indirizzo);
        if (custodito.isPresent()) {
            return custodito;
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
     * Registra per il Banco il tentativo di collegare un assistente da un dominio non ammesso. Il nome viene dal
     * documento custodito, se c'è; altrimenti si legge dal documento del client solo per il primo tentativo in sospeso
     * da quel dominio, con le stesse protezioni dei documenti ammessi; se non si legge resta il dominio.
     * Oltre il limite di tentativi in sospeso dell'account non si legge e non si registra nulla.
     *
     * @param attore account che ha provato a collegarlo
     * @param clientId indirizzo del documento del client
     * @return se il Banco ha il tentativo da decidere, o perché non ce l'ha
     */
    public EsitoTentativo registraTentativo(IdentitaAutenticata attore, String clientId) {
        URI indirizzo = indirizzo(clientId);
        if (indirizzo == null) {
            return EsitoTentativo.INDIRIZZO_NON_VALIDO;
        }
        String host;
        try {
            host = DominiAmmessi.normalizza(indirizzo.getHost());
        } catch (IllegalArgumentException e) {
            return EsitoTentativo.INDIRIZZO_NON_VALIDO;
        }
        if (impostazioni.troppiTentativi(attore, host)) {
            return EsitoTentativo.LIMITE_RAGGIUNTO;
        }
        String nome = custoditi.documento(indirizzo).map(DocumentoClient::nome)
                .orElseGet(() -> nomeLetto(indirizzo, host));
        return impostazioni.registraTentativo(attore, host, nome);
    }

    /** Nome dal documento pubblicato, solo al primo tentativo in sospeso dal dominio; {@code null} se non si legge. */
    private String nomeLetto(URI indirizzo, String host) {
        if (impostazioni.tentativoInSospeso(host) || !posti.tryAcquire()) {
            return null;
        }
        try {
            return documenti.leggi(indirizzo, new DominiAmmessi(Set.of(host))).nome();
        } catch (RuntimeException e) {
            LOG.info("Documento del client non ammesso {} non letto", host);
            return null;
        } finally {
            posti.release();
        }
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
        if (errore != null && adesso.isBefore(errore.scadenza())) {
            return errore.documento();
        }
        if (!posti.tryAcquire()) {
            return ultimaCopia(valido, adesso);
        }
        try {
            var documento = Optional.of(documenti.leggi(indirizzo, ammessi));
            validi.put(id, new Letto(adesso.plus(VALIDITA_DOCUMENTO), documento));
            return documento;
        } catch (DocumentoClientNonLeggibileException e) {
            Optional<DocumentoClient> copia = ultimaCopia(valido, adesso);
            rifiutati.put(id, new Letto(adesso.plus(RIPOSO), copia));
            LOG.warn("Documento del client {} non letto: {}{}", indirizzo.getHost(), e.getMessage(),
                    copia.isPresent() ? "; vale l'ultima copia" : "");
            return copia;
        } catch (DocumentoClientNonValidoException e) {
            validi.remove(id);
            rifiutati.put(id, new Letto(adesso.plus(RIPOSO), Optional.empty()));
            LOG.warn("Client {} non accettato: {}", indirizzo.getHost(), e.getMessage());
            return Optional.empty();
        } finally {
            posti.release();
        }
    }

    private static Optional<DocumentoClient> ultimaCopia(Letto valido, Instant adesso) {
        return valido != null && adesso.isBefore(valido.scadenza().plus(TOLLERANZA)) ? valido.documento()
                : Optional.empty();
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
