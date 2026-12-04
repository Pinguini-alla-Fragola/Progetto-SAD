package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta.Soggetti;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import java.util.HashSet;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service Layer per registrare l'annullamento e consegnare gli avvisi nella stessa transazione. */
@Service
public class ServizioAnnullamentoRichieste {
    /** Motivo registrato automaticamente quando il Banco revoca l'utenza dell'erogatore assegnato (#67). */
    public static final String MOTIVO_REVOCA_EROGATORE = ServizioAnnullamentoRevocaErogatore.MOTIVO_REVOCA_EROGATORE;

    private final RichiestaRepository richieste;
    private final InvioRichiesteApi consultazione;
    private final UtenzeApi utenze;
    private final AvvisiAnnullamentoApi avvisi;

    /**
     * Collega il comando alle porte usate per leggere, aggiornare e notificare la richiesta.
     *
     * @param richieste accesso alla richiesta sotto lock
     * @param consultazione proiezione della richiesta per l'account autorizzato
     * @param utenze risoluzione dell'account di coordinamento del Banco
     * @param avvisi scrittura degli avvisi operativi
     */
    public ServizioAnnullamentoRichieste(RichiestaRepository richieste, InvioRichiesteApi consultazione,
                                         UtenzeApi utenze, AvvisiAnnullamentoApi avvisi) {
        this.richieste = richieste;
        this.consultazione = consultazione;
        this.utenze = utenze;
        this.avvisi = avvisi;
    }

    /**
     * Controlla l'accesso prima che il controller legga il corpo del comando.
     * Il comando ripete il controllo sulla richiesta bloccata prima di modificarla.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     */
    @Transactional(readOnly = true)
    public void verificaAccesso(IdentitaAutenticata attore, UUID richiestaId) {
        var richiesta = richieste.cercaPerId(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        RegoleAccessoRichiesta.verificaAnnullamento(attore, new Soggetti(richiesta.titolareId(), richiesta.erogatoreId()));
    }

    /**
     * Dice alla vista se l'attore autenticato è autorizzato ad annullare la richiesta
     * secondo le regole di dominio.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @return {@code true} se l'attore ha titolo per eseguire l'annullamento
     */
    @Transactional(readOnly = true)
    public boolean puoAnnullare(IdentitaAutenticata attore, UUID richiestaId) {
        return richieste.cercaPerId(richiestaId)
                .map(richiesta -> {
                    try {
                        RegoleAccessoRichiesta.verificaAnnullamento(
                                attore, new Soggetti(richiesta.titolareId(), richiesta.erogatoreId()));
                        return true;
                    } catch (SecurityException ex) {
                        return false;
                    }
                })
                .orElse(false);
    }

    /**
     * Dice se dallo stato indicato è obbligatorio fornire un motivo di annullamento.
     *
     * @param stato stato corrente della richiesta
     * @return {@code false} in Creata o Annullata, {@code true} negli altri stati
     */
    public boolean motivoObbligatorio(StatoRichiesta stato) {
        return StatiPratica.di(stato).motivoAnnullamentoObbligatorio();
    }

    /**
     * Indica fin dove era arrivata la pratica annullata, per la barra di avanzamento della vista.
     *
     * @param statoPrimaAnnullamento stato registrato all'annullamento, {@code null} se assente
     * @return tappa raggiunta; vuota se lo stato manca o non ha una tappa, come Rifiutata
     */
    public OptionalInt tappaRaggiunta(StatoRichiesta statoPrimaAnnullamento) {
        return statoPrimaAnnullamento == null ? OptionalInt.empty()
                : StatiPratica.di(statoPrimaAnnullamento).tappa();
    }

    /**
     * Annulla la richiesta dopo aver verificato i permessi sulla pratica bloccata.
     * Il lock è condiviso con l'interpello, l'assegnazione e la risposta. Dopo l'annullamento
     * questi comandi ricevono un conflitto di stato e lo storico dei contatti resta consultabile.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param motivo motivo facoltativo da Creata, ignorato in caso di ripetizione autorizzata
     * @return sintesi della richiesta Annullata
     * @throws SecurityException se l'attore non ha il permesso di annullare la richiesta
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws DatiRichiestaNonValidiException se il motivo richiesto manca o non è valido
     * @see RichiesteApi#annullaRichiesta(IdentitaAutenticata, UUID, String)
     */
    @Transactional
    public RichiestaSintesi annullaRichiesta(IdentitaAutenticata attore, UUID richiestaId, String motivo) {
        var richiesta = richieste.cercaPerAggiornamento(richiestaId)
            .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var soggetti = new Soggetti(richiesta.titolareId(), richiesta.erogatoreId());
        RegoleAccessoRichiesta.verificaAnnullamento(attore, soggetti);

        var annullata = richiesta.annulla(motivo);
        // La ripetizione su una pratica già Annullata non cambia lo stato: nessun aggiornamento né avviso.
        if (annullata.stato() != richiesta.stato()) {
            richieste.aggiorna(annullata);
            var dettaglio = consultazione.consultaRichiesta(attore, richiestaId);
            avvisi.avvisaAnnullamento(new RichiestaAnnullata(
                    richiestaId, dettaglio.richiesta().nomeMisura(), dettaglio.comuneCodice()), destinatari(soggetti));
            return dettaglio.richiesta();
        }
        return consultazione.consultaRichiesta(attore, richiestaId).richiesta();
    }

    /** {@return account del Banco, della OPT titolare e dell'eventuale erogatore assegnato} */
    private Set<UUID> destinatari(Soggetti soggetti) {
        Set<UUID> destinatari = new HashSet<>();
        utenze.elencoAccountAttivi(RuoloUtente.BANCO).forEach(banco -> destinatari.add(banco.id()));
        destinatari.add(soggetti.titolareId());
        if (soggetti.erogatoreId() != null) {
            destinatari.add(soggetti.erogatoreId());
        }
        return destinatari;
    }
}
