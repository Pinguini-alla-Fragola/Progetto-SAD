package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacyRepository;
import it.unina.picus.richieste.interno.dominio.MotivoAnnullamento;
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

/**
 * Service Layer per registrare l'annullamento e consegnare gli avvisi nella stessa transazione. Il motivo dei comandi
 * HTTP arriva già oscurato da {@link AnnullamentoConOscuramento}; i metodi pubblici con il motivo di testo lo
 * registrano come scritto, senza dati identificativi.
 */
@Service
public class ServizioAnnullamentoRichieste {
    private final RichiestaRepository richieste;
    private final ProiezioniRichiesta proiezioni;
    private final UtenzeApi utenze;
    private final AvvisiAnnullamentoApi avvisi;
    private final TransizioniPratica transizioni;
    private final ServizioRitiroContatti ritiro;
    private final ImpostazioniPrivacyRepository impostazioniPrivacy;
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
     * @param impostazioniPrivacy impostazione del Banco, ricontrollata prima di salvare un motivo in chiaro
     * @param clock orologio dello storico dei cambi di stato
     */
    public ServizioAnnullamentoRichieste(RichiestaRepository richieste, ConsultazioneCatalogoApi misure,
                                         UtenzeApi utenze, AvvisiAnnullamentoApi avvisi, SegnaliRichieste segnali,
                                         ServizioRitiroContatti ritiro,
                                         ImpostazioniPrivacyRepository impostazioniPrivacy, Clock clock) {
        this.richieste = richieste;
        this.proiezioni = new ProiezioniRichiesta(misure);
        this.utenze = utenze;
        this.avvisi = avvisi;
        this.transizioni = new TransizioniPratica(richieste, segnali);
        this.ritiro = ritiro;
        this.impostazioniPrivacy = impostazioniPrivacy;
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
     * Controlla l'accesso e dice se un motivo indicato adesso verrebbe registrato: no se la pratica è già Annullata,
     * perché la ripetizione ignora il nuovo motivo. Annullata è uno stato finale, quindi la risposta {@code false}
     * resta vera fino al comando. Una pratica non ancora Annullata deve essere nello stato visto da chi annulla: se è
     * già cambiata il conflitto arriva prima di oscurare il motivo, come farebbe il comando.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param statiVisti stati in cui chi annulla ammette il comando, {@code null} se il client non pone precondizioni
     * @return {@code true} se la pratica non è ancora Annullata
     * @throws SecurityException se l'attore non ha il permesso di annullare la richiesta
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws ConflittoRichiestaException se la pratica è cambiata dopo la lettura, senza essere già Annullata
     */
    @Transactional(readOnly = true)
    boolean registraIlMotivo(IdentitaAutenticata attore, UUID richiestaId, Set<StatoRichiesta> statiVisti) {
        var richiesta = richieste.cercaPerId(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        RegoleAccessoRichiesta.richiedi(AzioneRichiesta.ANNULLA, attore, richiesta.soggetti());
        if (richiesta.stato() == StatoRichiesta.ANNULLATA) {
            return false;
        }
        richiesta.verificaStatoVisto(statiVisti);
        return true;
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
        return annulla(attore, richiestaId, MotivoAnnullamento.scritto(motivo), false, statiVisti);
    }

    /**
     * Annulla la richiesta con un motivo scritto o già oscurato, alle stesse condizioni di
     * {@link #annullaRichiesta(IdentitaAutenticata, UUID, String, Set)}.
     *
     * <p>Un motivo {@code daRicontrollare} si registra in chiaro solo se, subito prima della scrittura, l'oscuramento
     * risulta ancora disattivato. L'impostazione resta bloccata in modo condiviso fino al commit: il Banco che la
     * riattiva aspetta la fine dell'annullamento.</p>
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param motivo motivo da registrare, ignorato in caso di ripetizione autorizzata
     * @param daRicontrollare {@code true} se il motivo si salva in chiaro perché l'oscuramento risultava disattivato
     * @param statiVisti stati in cui chi annulla ammette il comando, {@code null} se il client non pone precondizioni
     * @return sintesi della richiesta Annullata
     * @throws OscuramentoRiattivatoException se il motivo andava salvato in chiaro ma l'oscuramento è stato
     *                                        riattivato: non viene registrato nulla
     */
    @Transactional
    RichiestaSintesi annulla(IdentitaAutenticata attore, UUID richiestaId, MotivoAnnullamento motivo,
            boolean daRicontrollare, Set<StatoRichiesta> statiVisti) {
        var richiesta = richieste.cercaPerAggiornamento(richiestaId)
            .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var soggetti = richiesta.soggetti();
        RegoleAccessoRichiesta.richiedi(AzioneRichiesta.ANNULLA, attore, soggetti);
        // La ripetizione dopo un annullamento riuscito risponde con l'esito, qualunque stato avesse visto.
        if (richiesta.stato() != StatoRichiesta.ANNULLATA) {
            richiesta.verificaStatoVisto(statiVisti);
            if (daRicontrollare && impostazioniPrivacy.bloccaPerRegistrazione().oscuramentoAttivo()) {
                throw new OscuramentoRiattivatoException();
            }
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
