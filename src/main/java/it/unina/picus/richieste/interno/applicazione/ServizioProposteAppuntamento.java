package it.unina.picus.richieste.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.RicercaErogatoriApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi.EventoTrattativa;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.PropostaAppuntamento;
import it.unina.picus.richieste.interno.dominio.ProposteRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.TrattativaAppuntamento;
import it.unina.picus.richieste.interno.dominio.ValidazioneProposta;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Scambio di proposte di appuntamento (#398, #399). Ogni comando blocca la richiesta, così le risposte contemporanee
 * si ordinano e la seconda trova la proposta già cambiata; la notifica all'altra parte si registra nella stessa
 * transazione. Lo stato della richiesta non cambia: la conferma resta il comando del Banco di #52.
 */
@Service
@Transactional(readOnly = true)
class ServizioProposteAppuntamento implements ProposteAppuntamentoApi {
    private final RichiestaRepository richieste;
    private final ProposteRepository proposte;
    private final RicercaErogatoriApi abilitazioni;
    private final ProiezioniRichiesta proiezioni;
    private final AvvisiOperativiApi avvisi;
    private final SegnaliRichieste segnali;
    private final Clock clock;

    /**
     * Collega lo scambio alle porte di persistenza e degli altri moduli.
     *
     * @param richieste accesso alle pratiche e al loro lock
     * @param proposte accesso alle proposte
     * @param abilitazioni abilitazione della misura all'erogazione a distanza
     * @param catalogo nomi delle misure riportati nelle notifiche
     * @param avvisi notifiche all'altra parte
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param clock istante delle proposte e degli assensi
     */
    public ServizioProposteAppuntamento(RichiestaRepository richieste, ProposteRepository proposte,
            RicercaErogatoriApi abilitazioni, ConsultazioneCatalogoApi catalogo, AvvisiOperativiApi avvisi,
            SegnaliRichieste segnali, Clock clock) {
        this.richieste = richieste;
        this.proposte = proposte;
        this.abilitazioni = abilitazioni;
        this.proiezioni = new ProiezioniRichiesta(catalogo);
        this.avvisi = avvisi;
        this.segnali = segnali;
        this.clock = clock;
    }

    @Override
    public Trattativa consulta(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaRuoloTrattativa(attore);
        RichiestaDiMisura richiesta = richieste.cercaPerId(richiestaId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        return consulta(attore, richiesta);
    }

    /**
     * Trattativa di una pratica già letta, vista dalla parte dell'attore: la pagina della richiesta la compone con il
     * resto della pratica nella stessa lettura.
     *
     * @param attore Banco o erogatore assegnato
     * @param richiesta pratica letta
     * @return proposte e comandi che la parte dell'attore può eseguire
     * @throws SecurityException se l'attore non partecipa alla trattativa
     */
    public Trattativa consulta(IdentitaAutenticata attore, RichiestaDiMisura richiesta) {
        RegoleAccessoRichiesta.verificaRuoloTrattativa(attore);
        return vista(richiesta, RegoleAccessoRichiesta.parteNellaTrattativa(attore, richiesta.soggetti()));
    }

    @Override
    @Transactional
    public Trattativa proponi(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta) {
        RegoleAccessoRichiesta.verificaRuoloTrattativa(attore);
        RichiestaDiMisura richiesta = blocca(richiestaId);
        Parte parte = RegoleAccessoRichiesta.parteNellaTrattativa(attore, richiesta.soggetti());
        richiesta.verificaTrattativaAperta();
        Instant ora = clock.instant();
        PropostaAppuntamento.Dati dati = ValidazioneProposta.valida(proposta, modalita(richiesta), ora);
        if (dati.modalita() == Modalita.A_DISTANZA && !abilitazioni.bloccaAbilitazioneADistanza(richiesta.misuraId())) {
            throw new ConflittoRichiestaException("L'abilitazione della misura impedisce l'appuntamento a distanza");
        }
        proposte.sostituisciCorrente(trattativa(richiesta).proponi(parte, attore.accountId(), proposta.revisione(),
                dati, ora));
        avvisaAltraParte(EventoTrattativa.PROPOSTA, richiesta, parte, dati.dataOra());
        return vista(richiesta, parte);
    }

    @Override
    @Transactional
    public Trattativa assenti(IdentitaAutenticata attore, UUID richiestaId, int numero) {
        RegoleAccessoRichiesta.verificaRuoloTrattativa(attore);
        RichiestaDiMisura richiesta = blocca(richiestaId);
        Parte parte = RegoleAccessoRichiesta.parteNellaTrattativa(attore, richiesta.soggetti());
        richiesta.verificaTrattativaAperta();
        trattativa(richiesta).assenti(parte, attore.accountId(), numero, clock.instant()).ifPresent(accettata -> {
            proposte.registraAssenso(accettata);
            avvisaAltraParte(EventoTrattativa.ASSENSO, richiesta, parte, accettata.dati().dataOra());
        });
        return vista(richiesta, parte);
    }

    private RichiestaDiMisura blocca(UUID richiestaId) {
        return richieste.cercaPerAggiornamento(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
    }

    private TrattativaAppuntamento trattativa(RichiestaDiMisura richiesta) {
        return new TrattativaAppuntamento(richiesta.id(), proposte.elenco(richiesta.id()));
    }

    /** La modalità è quella dell'ambito dell'assegnazione, come per la conferma dell'accordo. */
    private static Modalita modalita(RichiestaDiMisura richiesta) {
        return richiesta.accordoADistanza() ? Modalita.A_DISTANZA : Modalita.IN_PRESENZA;
    }

    /**
     * Il Banco notifica l'erogatore assegnato; l'erogatore notifica tutti gli account attivi del Banco. La notifica
     * porta la data proposta o accettata, che l'avviso sul telefono mostra.
     */
    private void avvisaAltraParte(EventoTrattativa evento, RichiestaDiMisura richiesta, Parte parte,
            Instant appuntamento) {
        var pratica = new RiferimentoPratica(richiesta.id(), proiezioni.sintesi(richiesta).nomeMisura(),
                richiesta.comuneCodice(), appuntamento);
        if (parte == Parte.BANCO) {
            avvisi.avvisaTrattativaAllErogatore(evento, pratica, richiesta.erogatoreId());
        } else {
            avvisi.avvisaTrattativaAlBanco(evento, pratica);
        }
        segnali.trattativa(richiesta);
    }

    private Trattativa vista(RichiestaDiMisura richiesta, Parte parte) {
        TrattativaAppuntamento trattativa = trattativa(richiesta);
        boolean aperta = richiesta.trattativaAperta();
        return new Trattativa(richiesta.id(), parte, aperta, aperta ? modalita(richiesta) : null,
                trattativa.revisione(),
                trattativa.dallaPiuRecente().stream().map(ServizioProposteAppuntamento::proposta).toList(),
                trattativa.azioni(parte, aperta));
    }

    private static Proposta proposta(PropostaAppuntamento proposta) {
        var dati = proposta.dati();
        return new Proposta(proposta.numero(), proposta.autore(), dati.modalita(), dati.dataOra(), dati.luogo(),
                dati.preferenze(), proposta.propostaIl(), proposta.stato(), proposta.accettataIl());
    }
}
