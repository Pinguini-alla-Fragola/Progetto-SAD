package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta.Soggetti;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service Layer per registrare l'annullamento e consegnare gli avvisi nella stessa transazione. */
@Service
public class ServizioAnnullamentoRichieste {
    private final RichiestaRepository richieste;
    private final ProiezioniRichiesta proiezioni;
    private final UtenzeApi utenze;
    private final AvvisiAnnullamentoApi avvisi;
    private final TransizioniPratica transizioni;
    private final ServizioRitiroContatti ritiro;
    private final Clock clock;

    /**
     * Collega il comando alle porte usate per leggere, aggiornare e notificare la richiesta.
     *
     * @param richieste accesso alla richiesta sotto lock
     * @param misure nomi delle misure riportati nella risposta e negli avvisi
     * @param utenze risoluzione dell'account di coordinamento del Banco
     * @param avvisi scrittura degli avvisi operativi
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param ritiro ritiro dei contatti rimasti in attesa
     * @param clock orologio dello storico dei cambi di stato
     */
    public ServizioAnnullamentoRichieste(RichiestaRepository richieste, ConsultazioneCatalogoApi misure,
                                         UtenzeApi utenze, AvvisiAnnullamentoApi avvisi, SegnaliRichieste segnali,
                                         ServizioRitiroContatti ritiro, Clock clock) {
        this.richieste = richieste;
        this.proiezioni = new ProiezioniRichiesta(misure);
        this.utenze = utenze;
        this.avvisi = avvisi;
        this.transizioni = new TransizioniPratica(richieste, segnali);
        this.ritiro = ritiro;
        this.clock = clock;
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
        RegoleAccessoRichiesta.richiedi(AzioneRichiesta.ANNULLA, attore, richiesta.soggetti());
    }

    /**
     * Annulla la richiesta dopo aver verificato i permessi sulla pratica bloccata.
     * Il lock è condiviso con l'interpello, l'assegnazione e la risposta. I contatti ancora in attesa
     * vengono ritirati con un avviso all'erogatore; dopo l'annullamento questi comandi ricevono un
     * conflitto di stato e lo storico dei contatti resta consultabile. Gli altri soggetti della pratica ricevono
     * l'avviso di annullamento, chi annulla no.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param motivo motivo facoltativo da Creata, ignorato in caso di ripetizione autorizzata
     * @return sintesi della richiesta Annullata
     * @throws SecurityException se l'attore non ha il permesso di annullare la richiesta
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws DatiRichiestaNonValidiException se il motivo richiesto manca o non è valido
     */
    @Transactional
    public RichiestaSintesi annullaRichiesta(IdentitaAutenticata attore, UUID richiestaId, String motivo) {
        return annullaRichiesta(attore, richiestaId, motivo, null);
    }

    /**
     * Annulla la richiesta solo se è ancora nello stato visto da chi annulla: il motivo e chi viene avvisato dipendono
     * dallo stato di partenza. La ripetizione su una pratica già Annullata resta idempotente.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param motivo motivo facoltativo da Creata, ignorato in caso di ripetizione autorizzata
     * @param statiVisti stati in cui chi annulla ammette il comando; vuoto se nessuno, {@code null} se il client non
     *                   pone precondizioni
     * @return sintesi della richiesta Annullata
     * @throws ConflittoRichiestaException se la pratica è cambiata dopo la lettura, senza essere già Annullata
     * @see #annullaRichiesta(IdentitaAutenticata, UUID, String)
     */
    @Transactional
    public RichiestaSintesi annullaRichiesta(IdentitaAutenticata attore, UUID richiestaId, String motivo,
            Set<StatoRichiesta> statiVisti) {
        var richiesta = richieste.cercaPerAggiornamento(richiestaId)
            .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var soggetti = richiesta.soggetti();
        RegoleAccessoRichiesta.richiedi(AzioneRichiesta.ANNULLA, attore, soggetti);
        // La ripetizione dopo un annullamento riuscito risponde con l'esito, qualunque stato avesse visto.
        if (richiesta.stato() != StatoRichiesta.ANNULLATA) {
            richiesta.verificaStatoVisto(statiVisti);
        }

        var annullata = richiesta.annulla(motivo);
        // La ripetizione su una pratica già Annullata non cambia lo stato: nessun aggiornamento né avviso.
        if (transizioni.applica(richiesta, annullata, OrigineTransizione.comando(attore, clock.instant())).isEmpty()) {
            return proiezioni.sintesi(richiesta);
        }
        ritiro.ritiraContattiInAttesa(richiestaId);
        var sintesi = proiezioni.sintesi(annullata);
        avvisi.avvisaAnnullamento(RiferimentiAnnullamento.di(annullata, sintesi.nomeMisura()),
                destinatari(soggetti, attore));
        return sintesi;
    }

    /**
     * Chi annulla non riceve l'avviso del proprio annullamento (#383): gli altri sono gli account del Banco, se non è
     * il Banco ad annullare, la OPT titolare e l'eventuale erogatore assegnato.
     *
     * @return account da avvisare
     */
    private Set<UUID> destinatari(Soggetti soggetti, IdentitaAutenticata attore) {
        Set<UUID> destinatari = new HashSet<>();
        if (attore.ruolo() != RuoloUtente.BANCO) {
            utenze.elencoAccountAttivi(RuoloUtente.BANCO).forEach(banco -> destinatari.add(banco.id()));
        }
        destinatari.add(soggetti.titolareId());
        if (soggetti.erogatoreId() != null) {
            destinatari.add(soggetti.erogatoreId());
        }
        destinatari.remove(attore.accountId());
        return destinatari;
    }
}
