package it.unina.picus.agenti.interno.applicazione;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Collegamenti degli assistenti: un consenso di un account a un client. Il server di autorizzazione li crea e ne ruota
 * il token di rinnovo; ogni chiamata dell'assistente controlla che il suo collegamento sia ancora attivo; ogni account
 * vede e scollega i propri. Del token di rinnovo si conserva solo l'impronta.
 */
@Service
public class ServizioCollegamenti {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioCollegamenti.class);
    /** Un collegamento letto da poco vale per le chiamate successive fino a questo tempo. */
    private static final Duration VALIDITA_COPIA = Duration.ofSeconds(2);
    /** L'ultimo uso si aggiorna al più una volta al minuto per collegamento. */
    private static final Duration PASSO_ULTIMO_USO = Duration.ofMinutes(1);

    private final ArchivioAssistenti archivio;
    private final Clock clock;
    private final CacheLimitata<Letto> letti = new CacheLimitata<>(10_000);
    private final CacheLimitata<Instant> usiSegnati = new CacheLimitata<>(10_000);

    ServizioCollegamenti(ArchivioAssistenti archivio, Clock clock) {
        this.archivio = archivio;
        this.clock = clock;
    }

    /**
     * Impronta di un token di rinnovo: la sola forma in cui entra nel database.
     *
     * @param token valore del token
     * @return SHA-256 in esadecimale
     */
    public static String impronta(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 non disponibile", e);
        }
    }

    /**
     * Assistenti collegati dell'account.
     *
     * @param attore identità verificata
     * @return collegamenti attivi, dal più recente
     */
    @Transactional(readOnly = true)
    public List<Collegamento> miei(IdentitaAutenticata attore) {
        Instant adesso = clock.instant();
        return archivio.collegamentiDi(attore.accountId()).stream().filter(c -> c.attivoIl(adesso)).toList();
    }

    /**
     * Scollega un assistente dell'account: il suo token di rinnovo e quelli di accesso già emessi non valgono più.
     *
     * @param attore identità verificata
     * @param id collegamento da chiudere
     * @throws it.unina.picus.shared.AccessoNegatoException se il collegamento non è dell'account
     */
    @Transactional
    public void scollega(IdentitaAutenticata attore, String id) {
        Optional<Collegamento> collegamento = archivio.collegamento(id);
        ControlloAccesso.richiedi(collegamento.map(c -> c.accountId().equals(attore.accountId())).orElse(false),
                "Assistente non collegato a questo account");
        // Nel log l'identificativo salvato, non quello arrivato nel percorso.
        String salvato = collegamento.orElseThrow().id();
        if (archivio.revoca(salvato, clock.instant())) {
            LOG.info("Assistente {} scollegato dall'account {}", salvato, attore.accountId());
        }
        invalidaDopoCommit(id);
    }

    /**
     * Registra un nuovo collegamento, appena l'account ha dato il consenso e il client ha ricevuto i token. Un
     * assistente ha un solo collegamento per account: il nuovo consenso (per esempio quello che aggiunge le azioni)
     * prende il posto dei precedenti dello stesso client, che smettono di valere.
     *
     * @param collegamento collegamento da salvare
     * @param tokenRinnovo valore del primo token di rinnovo, di cui si salva l'impronta
     * @param emessoIl emissione del token di rinnovo
     */
    @Transactional
    public void aggiungi(Collegamento collegamento, String tokenRinnovo, Instant emessoIl) {
        for (String sostituito : archivio.revocaDelClient(collegamento.accountId(), collegamento.clientId(),
                collegamento.creatoIl())) {
            LOG.info("Collegamento {} sostituito da {}", sostituito, collegamento.id());
            invalidaDopoCommit(sostituito);
        }
        archivio.aggiungi(collegamento, impronta(tokenRinnovo), emessoIl);
    }

    /**
     * Sostituisce il token di rinnovo dopo un rinnovo riuscito.
     *
     * @param id collegamento
     * @param improntaAttuale impronta del token appena usato
     * @param nuovoToken token appena emesso
     * @param emessoIl emissione del nuovo token
     * @param scadeIl scadenza del nuovo token
     * @return falso se nel frattempo il collegamento è stato revocato o il token già sostituito
     */
    @Transactional
    public boolean ruota(String id, String improntaAttuale, String nuovoToken, Instant emessoIl, Instant scadeIl) {
        return archivio.ruota(id, improntaAttuale, impronta(nuovoToken), emessoIl, scadeIl);
    }

    /**
     * Accetta solo il token di rinnovo corrente. Il riuso del token immediatamente precedente revoca
     * il collegamento. I token più vecchi sono rifiutati e, senza impronta conservata, non causano revoca.
     *
     * @param tokenRinnovo token presentato
     * @return collegamento attivo; vuoto se il token non vale
     */
    @Transactional
    public Optional<Collegamento> perRinnovo(String tokenRinnovo) {
        String impronta = impronta(tokenRinnovo);
        Instant adesso = clock.instant();
        Optional<Collegamento> trovato = archivio.perRinnovo(impronta);
        if (trovato.isPresent()) {
            return trovato.filter(c -> c.attivoIl(adesso));
        }
        archivio.perRinnovoPrecedente(impronta).ifPresent(id -> {
            if (archivio.revoca(id, adesso)) {
                LOG.warn("Token di rinnovo già sostituito usato di nuovo: collegamento {} chiuso", id);
            }
            invalidaDopoCommit(id);
        });
        return Optional.empty();
    }

    /**
     * Collegamento letto per una chiamata dell'assistente, da una copia di al più due secondi.
     *
     * @param id identificativo del claim {@code cid}
     * @return collegamento attivo; vuoto se revocato, scaduto o sconosciuto
     */
    public Optional<Collegamento> attivo(String id) {
        Instant adesso = clock.instant();
        Letto letto = letti.get(id);
        if (letto == null || !adesso.isBefore(letto.letto().plus(VALIDITA_COPIA))) {
            letto = new Letto(adesso, archivio.collegamento(id));
            letti.put(id, letto);
        }
        return letto.collegamento().filter(c -> c.attivoIl(adesso));
    }

    /**
     * Chiude un collegamento per conto di PICUS, per esempio quando l'account non passa più la verifica.
     *
     * @param id collegamento da chiudere
     * @param motivo motivo per il log, senza dati personali
     */
    @Transactional
    public void revoca(String id, String motivo) {
        if (archivio.revoca(id, clock.instant())) {
            LOG.info("Collegamento {} chiuso: {}", id, motivo);
        }
        invalidaDopoCommit(id);
    }

    /**
     * Segna l'uso del collegamento, al più una volta al minuto: l'account vede quando il suo assistente ha chiamato.
     *
     * @param id collegamento della chiamata
     */
    public void segnaUso(String id) {
        Instant adesso = clock.instant();
        Instant ultimo = usiSegnati.get(id);
        if (ultimo != null && adesso.isBefore(ultimo.plus(PASSO_ULTIMO_USO))) {
            return;
        }
        usiSegnati.put(id, adesso);
        archivio.segnaUso(id, adesso);
    }

    /** Invalida entrambe le copie quando la revoca è visibile alle altre transazioni. */
    private void invalidaDopoCommit(String id) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            dimentica(id);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                dimentica(id);
            }
        });
    }

    private void dimentica(String id) {
        letti.remove(id);
        usiSegnati.remove(id);
    }

    private record Letto(Instant letto, Optional<Collegamento> collegamento) {}
}
