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
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Proposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacyRepository;
import it.unina.picus.richieste.interno.dominio.PreferenzeProposta;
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
 *
 * <p>Le proposte arrivano da {@link ProposteConOscuramento}, che oscura le preferenze prima di registrarle: per
 * questo il servizio non implementa {@link ProposteAppuntamentoApi} e il comando che registra è visibile solo nel
 * package.</p>
 */
@Service
@Transactional(readOnly = true)
class ServizioProposteAppuntamento {
    private static final String DISTANZA_NON_ABILITATA =
            "L'abilitazione della misura impedisce l'appuntamento a distanza";

    private final RichiestaRepository richieste;
    private final ProposteRepository proposte;
    private final RicercaErogatoriApi abilitazioni;
    private final ConsultazioneCatalogoApi catalogo;
    private final ProiezioniRichiesta proiezioni;
    private final AvvisiOperativiApi avvisi;
    private final SegnaliRichieste segnali;
    private final ImpostazioniPrivacyRepository impostazioniPrivacy;
    private final Clock clock;

    /**
     * Collega lo scambio alle porte di persistenza e degli altri moduli.
     *
     * @param richieste accesso alle pratiche e al loro lock
     * @param proposte accesso alle proposte
     * @param abilitazioni abilitazione della misura all'erogazione a distanza
     * @param catalogo nomi delle misure riportati nelle notifiche e abilitazione a distanza letta senza lock
     * @param proiezioni sintesi e dettagli mostrati, con i nomi delle misure
     * @param avvisi notifiche all'altra parte
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param impostazioniPrivacy impostazione dell'oscuramento, ricontrollata prima di salvare preferenze in chiaro
     * @param clock istante delle proposte e degli assensi
     */
    public ServizioProposteAppuntamento(RichiestaRepository richieste, ProposteRepository proposte,
            RicercaErogatoriApi abilitazioni, ConsultazioneCatalogoApi catalogo, ProiezioniRichiesta proiezioni,
            AvvisiOperativiApi avvisi, SegnaliRichieste segnali,
            ImpostazioniPrivacyRepository impostazioniPrivacy, Clock clock) {
        this.richieste = richieste;
        this.proposte = proposte;
        this.abilitazioni = abilitazioni;
        this.catalogo = catalogo;
        this.proiezioni = proiezioni;
        this.avvisi = avvisi;
        this.segnali = segnali;
        this.impostazioniPrivacy = impostazioniPrivacy;
        this.clock = clock;
    }

    /**
     * @see ProposteAppuntamentoApi#consulta
     */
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

    /**
     * Controlla, senza registrare nulla, che l'attore possa proporre sullo scambio che ha visto e che i campi siano
     * validi, con le preferenze controllate nella sola forma: le preferenze di una proposta non ammessa, anche perché
     * lo scambio è cambiato dopo la lettura, non arrivano all'oscuramento.
     *
     * @param attore identità verificata del Banco o dell'erogatore assegnato
     * @param richiestaId richiesta In programmazione
     * @param proposta dati della proposta e revisione dello scambio vista dall'attore
     * @throws SecurityException se l'attore non è il Banco né l'erogatore assegnato
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws ConflittoRichiestaException se la richiesta non è In programmazione, la misura non è più abilitata a
     *                                     distanza, la prima proposta non viene dal Banco o lo scambio è cambiato
     *                                     dopo la lettura
     * @throws DatiRichiestaNonValidiException se un campo non è valido
     */
    void verificaProposta(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta) {
        RegoleAccessoRichiesta.verificaRuoloTrattativa(attore);
        RichiestaDiMisura richiesta = richieste.cercaPerId(richiestaId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        Parte parte = RegoleAccessoRichiesta.parteNellaTrattativa(attore, richiesta.soggetti());
        richiesta.verificaTrattativaAperta();
        PropostaAppuntamento.Dati dati = ValidazioneProposta.valida(proposta, PreferenzeProposta.daOscurare(
                proposta == null ? null : proposta.preferenze()), modalita(richiesta), clock.instant());
        if (dati.modalita() == Modalita.A_DISTANZA && !abilitataADistanza(richiesta)) {
            throw new ConflittoRichiestaException(DISTANZA_NON_ABILITATA);
        }
        // Una proposta assente è già stata rifiutata dalla validazione.
        trattativa(richiesta).verificaProposta(parte, proposta == null ? 0 : proposta.revisione());
    }

    /** Lettura senza lock dell'abilitazione corrente: la proposta la ricontrolla bloccandola prima di registrare. */
    private boolean abilitataADistanza(RichiestaDiMisura richiesta) {
        return catalogo.cercaMisura(richiesta.misuraId())
                .map(misura -> misura.dati().erogabileADistanza())
                .orElse(false);
    }

    /**
     * Invia una proposta che sostituisce quella corrente e la notifica all'altra parte.
     *
     * @param attore identità verificata del Banco o dell'erogatore assegnato
     * @param richiestaId richiesta In programmazione
     * @param proposta dati della proposta e revisione dello scambio vista dall'attore
     * @param preferenze preferenze da registrare: scritte o già oscurate
     * @param daRicontrollare {@code true} se le preferenze sono in chiaro perché l'oscuramento era disattivato: se
     *                        nel frattempo è stato riattivato, non si registra nulla
     * @return scambio aggiornato
     * @throws OscuramentoRiattivatoException se le preferenze in chiaro andrebbero ora oscurate
     * @see ProposteAppuntamentoApi#proponi
     */
    @Transactional
    Trattativa proponi(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta,
            PreferenzeProposta preferenze, boolean daRicontrollare) {
        RegoleAccessoRichiesta.verificaRuoloTrattativa(attore);
        RichiestaDiMisura richiesta = blocca(richiestaId);
        Parte parte = RegoleAccessoRichiesta.parteNellaTrattativa(attore, richiesta.soggetti());
        richiesta.verificaTrattativaAperta();
        Instant ora = clock.instant();
        PropostaAppuntamento.Dati dati = ValidazioneProposta.valida(proposta, preferenze, modalita(richiesta), ora);
        if (daRicontrollare && impostazioniPrivacy.bloccaPerRegistrazione().oscuramentoAttivo()) {
            throw new OscuramentoRiattivatoException();
        }
        if (dati.modalita() == Modalita.A_DISTANZA && !abilitazioni.bloccaAbilitazioneADistanza(richiesta.misuraId())) {
            throw new ConflittoRichiestaException(DISTANZA_NON_ABILITATA);
        }
        proposte.sostituisciCorrente(trattativa(richiesta).proponi(parte, attore.accountId(), proposta.revisione(),
                dati, ora));
        avvisaAltraParte(EventoTrattativa.PROPOSTA, richiesta, parte, dati.dataOra());
        return vista(richiesta, parte);
    }

    /**
     * @see ProposteAppuntamentoApi#assenti
     */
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
