package it.unina.picus.richieste.interno.applicazione;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.AutoreAnnullamento;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Tutto quello che la pagina di una richiesta mostra, calcolato da una sola lettura della pratica: lo stato, le azioni
 * proposte, le tappe e la trattativa si riferiscono sempre alla stessa versione, anche se la pratica cambia mentre la
 * pagina si compone. Le letture successive (contatti, trattativa, autore dell'annullamento) usano la stessa fotografia
 * del database: con {@code READ COMMITTED} ogni query vedrebbe i commit avvenuti nel frattempo, per esempio i contatti
 * già ritirati da un annullamento accanto allo stato precedente.
 */
@Service
public class ServizioVistaPratica {
    private final RichiestaRepository richieste;
    private final ContattiRepository contatti;
    private final ProposteConOscuramento proposte;
    private final ProiezioniRichiesta proiezioni;

    /**
     * Collega la vista alle letture della pratica, dei contatti e delle proposte.
     *
     * @param richieste lettura delle pratiche
     * @param contatti storico dei contatti, che il Banco vede
     * @param proposte trattativa tra Banco ed erogatore assegnato
     * @param proiezioni sintesi e dettagli mostrati, con i nomi delle misure
     */
    public ServizioVistaPratica(RichiestaRepository richieste, ContattiRepository contatti,
            ProposteConOscuramento proposte, ProiezioniRichiesta proiezioni) {
        this.richieste = richieste;
        this.contatti = contatti;
        this.proposte = proposte;
        this.proiezioni = proiezioni;
    }

    /**
     * Vista della pratica per l'attore, con gli stessi filtri della consultazione.
     *
     * @param attore identità verificata della sessione
     * @param richiestaId identificativo della richiesta
     * @return dati della pagina, tutti dalla stessa lettura
     * @throws SecurityException se l'attore non può consultare la richiesta
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VistaPratica vista(IdentitaAutenticata attore, UUID richiestaId) {
        var pratica = consultabile(attore, richiestaId);
        var stato = pratica.statoPratica();
        var prima = pratica.statoPrimaAnnullamento();
        return new VistaPratica(proiezioni.dettaglio(attore, pratica),
                attore.ruolo() == RuoloUtente.BANCO ? contatti.storico(richiestaId) : List.of(),
                AzioniConsentite.per(attore, pratica), trattativa(attore, pratica),
                tappa(stato.tappa()), prima == null ? null : tappa(StatiPratica.di(prima).tappa()),
                stato.tappa().isPresent() ? null : tappa(pratica.tappaRaggiunta()),
                stato.motivoAnnullamentoObbligatorio(), stato.azioniAmmesse().contains(AzioneRichiesta.PRENDI_IN_CARICO),
                stato.candidatiConsultabili(), pratica.giaAnnullata(), autore(pratica));
    }

    /**
     * Appuntamento confermato e ancora valido, per il file di calendario, con gli stessi filtri della consultazione.
     *
     * @param attore identità verificata della sessione
     * @param richiestaId identificativo della richiesta
     * @return misura e accordo; vuoto prima della conferma e dopo l'annullamento
     * @throws SecurityException se l'attore non può consultare la richiesta
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     */
    @Transactional(readOnly = true)
    public Optional<AppuntamentoConfermato> appuntamentoConfermato(IdentitaAutenticata attore, UUID richiestaId) {
        var pratica = consultabile(attore, richiestaId);
        return pratica.appuntamentoInVigore()
                ? Optional.of(new AppuntamentoConfermato(proiezioni.sintesi(pratica).nomeMisura(), pratica.accordo()))
                : Optional.empty();
    }

    private RichiestaDiMisura consultabile(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaIdentita(attore);
        if (richiestaId == null) {
            throw new DatiRichiestaNonValidiException(Map.of("richiestaId", "Identificativo obbligatorio"));
        }
        RichiestaDiMisura pratica = richieste.cercaPerId(richiestaId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        RegoleAccessoRichiesta.verificaConsultazione(attore, pratica.soggetti());
        return pratica;
    }

    /** Le proposte riguardano solo il Banco e l'erogatore assegnato, finché la trattativa è aperta (#398). */
    private Trattativa trattativa(IdentitaAutenticata attore, RichiestaDiMisura pratica) {
        boolean parte = attore.ruolo() == RuoloUtente.BANCO || attore.accountId().equals(pratica.erogatoreId());
        return parte && pratica.trattativaAperta() ? proposte.consulta(attore, pratica) : null;
    }

    private AutoreAnnullamento autore(RichiestaDiMisura pratica) {
        if (!pratica.giaAnnullata()) {
            return null;
        }
        return richieste.origineIngresso(pratica.id(), pratica.stato())
                .map(origine -> AutoreAnnullamento.di(origine, pratica.soggetti())).orElse(null);
    }

    private static Integer tappa(OptionalInt tappa) {
        return tappa.isPresent() ? tappa.getAsInt() : null;
    }

    /**
     * Appuntamento confermato che vale ancora.
     *
     * @param nomeMisura nome della misura da erogare
     * @param accordo dettagli concordati
     */
    public record AppuntamentoConfermato(String nomeMisura, DettagliAccordo accordo) {}

    /**
     * Pagina di una richiesta.
     *
     * @param dettaglio dati della pratica filtrati per l'attore
     * @param contatti storico dei contatti in ordine di invio; vuoto per chi non è il Banco
     * @param azioni comandi che l'attore può eseguire ora, non modificabile
     * @param trattativa proposte di appuntamento; {@code null} se l'attore non vi partecipa o la trattativa è chiusa
     * @param tappa tappa dello stato corrente; {@code null} per gli stati di chiusura
     * @param tappaAnnullamento tappa dello stato da cui la pratica è stata annullata; {@code null} se non annullata o
     *                          se lo stato precedente non è noto o non ha tappa
     * @param tappaChiusura tappa a cui si è fermata una pratica chiusa senza appuntamento; {@code null} altrimenti
     * @param motivoAnnullamentoObbligatorio se per annullare da questo stato serve un motivo
     * @param inCodaDaPrendere se la pratica aspetta ancora la presa in carico del Banco
     * @param candidatiConsultabili se lo stato mostra al Banco gli erogatori compatibili
     * @param annullata se la pratica è annullata
     * @param autoreAnnullamento chi ha annullato; {@code null} se non annullata o se l'annullamento precede lo storico
     */
    public record VistaPratica(RichiestaDettaglio dettaglio, List<ContattoDisponibilita> contatti,
            Set<AzioneRichiesta> azioni, Trattativa trattativa, Integer tappa, Integer tappaAnnullamento,
            Integer tappaChiusura, boolean motivoAnnullamentoObbligatorio, boolean inCodaDaPrendere,
            boolean candidatiConsultabili, boolean annullata, AutoreAnnullamento autoreAnnullamento) {

        /** Copia immutabile dei contatti; le azioni arrivano già non modificabili e nell'ordine dei comandi. */
        public VistaPratica {
            contatti = List.copyOf(contatti);
        }
    }
}
