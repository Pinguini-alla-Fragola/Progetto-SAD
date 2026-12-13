package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.agenti.interno.dominio.TipoAzione;

/**
 * Preparazione delle azioni per gli strumenti degli assistenti: salva l'azione in attesa di conferma e non cambia
 * nient'altro in PICUS. Un account ha al più {@value #MASSIMO_IN_ATTESA} azioni in attesa, così un assistente che
 * insiste non riempie la pagina dell'utente.
 */
@Service
public class PreparazioneAzioni {

    /** Azioni in attesa di conferma per account. */
    public static final int MASSIMO_IN_ATTESA = 20;

    private final ArchivioAzioni archivio;
    private final Clock clock;

    PreparazioneAzioni(ArchivioAzioni archivio, Clock clock) {
        this.archivio = archivio;
        this.clock = clock;
    }

    /**
     * Salva un'azione in attesa della conferma dell'account della chiamata.
     * La verifica della quota e il salvataggio avvengono sotto lo stesso blocco transazionale.
     * Le scadenze si valutano dopo l'eventuale attesa del blocco.
     *
     * @param chiamata chi chiama
     * @param tipo azione
     * @param parametri identificativi, codici e istanti dell'azione
     * @return l'azione salvata, con la scadenza
     * @throws StrumentoNonEseguibileException se l'account ha già troppe azioni in attesa
     */
    @Transactional
    public AzionePreparata prepara(ChiamataAssistente chiamata, TipoAzione tipo, Map<String, String> parametri) {
        UUID accountId = chiamata.identita().accountId();
        archivio.bloccaPreparazione(accountId);
        Instant adesso = clock.instant();
        if (archivio.inAttesaDi(accountId, adesso).size() >= MASSIMO_IN_ATTESA) {
            throw new StrumentoNonEseguibileException("Ci sono già " + MASSIMO_IN_ATTESA + " azioni da confermare: "
                    + "chiedi all'utente di confermarle o annullarle in PICUS prima di prepararne altre.", 429);
        }
        AzionePreparata azione = new AzionePreparata(UUID.randomUUID(), accountId,
                chiamata.identita().ruolo(), chiamata.collegamento(), tipo, parametri, adesso,
                adesso.plus(AzionePreparata.DURATA), StatoAzione.IN_ATTESA, null, null);
        archivio.aggiungi(azione);
        return azione;
    }

    /**
     * Azione preparata dallo stesso assistente per lo stesso account.
     *
     * @param chiamata chi chiama
     * @param id identificativo dell'azione
     * @return l'azione
     * @throws NoSuchElementException se non esiste o l'ha preparata un altro collegamento
     */
    public AzionePreparata propria(ChiamataAssistente chiamata, UUID id) {
        return archivio.azione(id)
                .filter(azione -> azione.accountId().equals(chiamata.identita().accountId())
                        && azione.collegamentoId().equals(chiamata.collegamento()))
                .orElseThrow(NoSuchElementException::new);
    }

    /** {@return l'istante attuale, lo stesso orologio delle scadenze} */
    public Instant adesso() {
        return clock.instant();
    }
}
