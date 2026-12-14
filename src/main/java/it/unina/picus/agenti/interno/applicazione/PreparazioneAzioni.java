package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.ModalitaConferma;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.comunicazioni.api.NotificheAssistentiApi;
import it.unina.picus.comunicazioni.api.NotificheAssistentiApi.AzioneDaNotificare;

/**
 * Preparazione delle azioni per gli strumenti degli assistenti: salva l'azione in attesa di conferma, sceglie dove la
 * persona la conferma e, se la conferma è in PICUS, le manda la notifica «Da confermare». Non cambia nient'altro. Un account ha al più {@value #MASSIMO_IN_ATTESA} azioni in attesa, così un assistente che
 * insiste non riempie la pagina dell'utente.
 */
@Service
public class PreparazioneAzioni {

    /** Azioni in attesa di conferma per account. */
    public static final int MASSIMO_IN_ATTESA = 20;

    private final ArchivioAzioni archivio;
    private final ArchivioAssistenti assistenti;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final NotificheAssistentiApi notifiche;
    private final Clock clock;

    PreparazioneAzioni(ArchivioAzioni archivio, ArchivioAssistenti assistenti,
            ServizioImpostazioniAssistenti impostazioni, NotificheAssistentiApi notifiche, Clock clock) {
        this.archivio = archivio;
        this.assistenti = assistenti;
        this.impostazioni = impostazioni;
        this.notifiche = notifiche;
        this.clock = clock;
    }

    /**
     * Dove si conferma un'azione di questo tipo per questa chiamata: le notifiche lette partono subito; la proposta di
     * appuntamento si completa sempre in PICUS; le altre si confermano nella chat se il client lo sa fare e il Banco
     * non ha scelto «Sempre in PICUS».
     *
     * @param chiamata chi chiama
     * @param tipo azione
     * @return modo della conferma
     */
    public ModoConferma modo(ChiamataAssistente chiamata, TipoAzione tipo) {
        if (tipo.immediata()) {
            return ModoConferma.SUBITO;
        }
        if (tipo.daCompletare() || !chiamata.confermaInChat()
                || impostazioni.modalitaConferma() == ModalitaConferma.PICUS) {
            return ModoConferma.PICUS;
        }
        return ModoConferma.CHAT;
    }

    /**
     * Salva un'azione in attesa della conferma dell'account della chiamata.
     * La verifica della quota e il salvataggio avvengono sotto lo stesso blocco transazionale.
     * Le scadenze si valutano dopo l'eventuale attesa del blocco.
     *
     * @param chiamata chi chiama
     * @param tipo azione
     * @param parametri identificativi, codici e istanti dell'azione
     * @param riepilogo cosa farà l'azione, senza dati degli assistiti, per la notifica
     * @return l'azione salvata, con la scadenza, e dove si conferma
     * @throws StrumentoNonEseguibileException se l'account ha già troppe azioni in attesa
     */
    @Transactional
    public Preparata prepara(ChiamataAssistente chiamata, TipoAzione tipo, Map<String, String> parametri,
            String riepilogo) {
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
        ModoConferma modo = modo(chiamata, tipo);
        if (modo == ModoConferma.PICUS) {
            notifiche.notificaAzione(new AzioneDaNotificare(azione.id(), accountId, tipo.strumento(), tipo.etichetta(),
                    riepilogo, nomeAssistente(chiamata.collegamento()), azione.scadeIl(), tipo.daCompletare(),
                    adesso));
        }
        return new Preparata(azione, modo);
    }

    /**
     * @param collegamentoId collegamento
     * @return nome con cui l'assistente si è presentato al collegamento
     */
    public String nomeAssistente(String collegamentoId) {
        return assistenti.collegamento(collegamentoId).map(Collegamento::clientNome).orElse("Assistente");
    }

    /**
     * Azione appena preparata.
     *
     * @param azione azione salvata
     * @param modo dove la persona la conferma
     */
    public record Preparata(AzionePreparata azione, ModoConferma modo) {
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
