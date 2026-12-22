package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.RicercaErogatoriApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.Candidato;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.OrdinamentoErogatori;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RicercaPratica;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.TrattativaAppuntamento;
import it.unina.picus.richieste.interno.dominio.ProposteRepository;
import it.unina.picus.richieste.api.PraticaCambiataException;
import it.unina.picus.richieste.api.VersioneVista;
import it.unina.picus.richieste.interno.dominio.BloccoRicerca;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi.Comando;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi.ComandiPratica;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Service Layer: i comandi condividono il lock della pratica con le risposte degli erogatori. */
@Service
@Transactional(readOnly = true)
class ServizioCoordinamentoRichieste implements CoordinamentoRichiesteApi {
    private final RichiestaRepository richieste;
    private final ContattiRepository contatti;
    private final ProposteRepository proposte;
    private final RicercaErogatoriApi catalogo;
    private final ProiezioniRichiesta proiezioni;
    private final AvvisiOperativiApi avvisi;
    private final SegnaliRichieste segnali;
    private final TransizioniPratica transizioni;
    private final UtenzeApi utenze;
    private final Clock clock;

    /**
     * Collega il coordinamento alle porte di persistenza e degli altri moduli.
     *
     * @param richieste accesso alle pratiche e al loro lock
     * @param contatti accesso alle richieste di disponibilità
     * @param proposte proposte di appuntamento, per confermare solo lo scambio visto
     * @param catalogo ricerca di erogatori compatibili
     * @param proiezioni sintesi e dettagli mostrati, con i nomi delle misure
     * @param avvisi registrazione degli avvisi operativi e delle notifiche di rifiuto e accordo
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param transizioni salvataggio dei cambi di stato, con lo storico e i segnali
     * @param utenze stato dell'account dell'erogatore assegnato
     * @param clock orologio dei contatti e dello storico dei cambi di stato
     */
    public ServizioCoordinamentoRichieste(RichiestaRepository richieste, ContattiRepository contatti,
            ProposteRepository proposte, RicercaErogatoriApi catalogo, ProiezioniRichiesta proiezioni,
            AvvisiOperativiApi avvisi, SegnaliRichieste segnali, TransizioniPratica transizioni,
            UtenzeApi utenze, Clock clock) {
        this.richieste = richieste;
        this.contatti = contatti;
        this.proposte = proposte;
        this.catalogo = catalogo;
        this.proiezioni = proiezioni;
        this.avvisi = avvisi;
        this.segnali = segnali;
        this.transizioni = transizioni;
        this.utenze = utenze;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public ComandiPratica comandi(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaIdentita(attore);
        var richiesta = richieste.cercaPerId(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        RegoleAccessoRichiesta.verificaConsultazione(attore, richiesta.soggetti());
        var stato = richiesta.statoPratica();
        var ricerca = ricerca(richiesta);
        var consentite = AzioniConsentite.per(attore, richiesta);
        // Le opzioni e i contatti si leggono solo se un comando proposto dipende dalla ricerca.
        List<Comando> azioni = consentite.stream().map(azione -> new Comando(azione, azione == AzioneRichiesta.RIFIUTA
                ? stato.bloccoRifiuto(ricerca).map(BloccoRicerca::suggerimento).orElse(null) : null)).toList();
        String bloccoDistanza = consentite.contains(AzioneRichiesta.INTERPELLA)
                ? ricerca.bloccoInterpelloADistanza().map(BloccoRicerca::suggerimento).orElse(null) : null;
        var tappa = richiesta.tappaRaggiunta();
        return new ComandiPratica(richiesta.stato(), EtichetteStato.di(richiesta.stato()), stato.esito(),
                tappa.isPresent() ? tappa.getAsInt() : null, azioni, bloccoDistanza);
    }

    @Override
    public ContattoDisponibilita consultaContattoBanco(IdentitaAutenticata attore, UUID richiestaId, UUID contattoId) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return contatti.cerca(contattoId).filter(c -> c.richiestaId().equals(richiestaId))
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
    }

    @Override
    @Transactional
    public RichiestaSintesi prendiInCarico(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.PRENDI_IN_CARICO, attore);
        var richiesta = blocca(richiestaId);
        var presa = richiesta.prendiInCarico();
        salva(attore, richiesta, presa);
        return proiezioni.sintesi(presa);
    }

    @Override
    public List<Candidato> cercaErogatoriOrdinati(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        var richiesta = richieste.cercaPerId(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        richiesta.verificaCandidatiConsultabili();
        var opzioni = ricerca(richiesta).compatibili();
        Instant adesso = clock.instant();
        return OrdinamentoErogatori.ordina(opzioni, richieste.carichi(adesso), adesso);
    }

    @Override
    @Transactional
    public ContattoDisponibilita interpellaErogatore(IdentitaAutenticata attore, UUID richiestaId,
            UUID erogatoreId, AmbitoContatto ambito) {
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.INTERPELLA, attore);
        if (erogatoreId == null || ambito == null) {
            throw new DatiRichiestaNonValidiException(Map.of("contatto", "Erogatore e ambito obbligatori"));
        }
        var richiesta = blocca(richiestaId);
        richiesta.verificaInterpello(erogatoreId, ambito, ricerca(richiesta));
        // La ricerca non blocca nulla: l'operatore può aver tolto nel frattempo il comune che lo rendeva compatibile.
        // Come all'assegnazione, l'opzione si ricontrolla sotto lock, dopo quello della pratica.
        if (!catalogo.bloccaCompatibilita(richiesta.misuraId(), richiesta.comuneCodice(), erogatoreId,
                TraduzioneCatalogo.ambito(ambito))) {
            throw new ConflittoRichiestaException("L'erogatore non è più abilitato per questa opzione");
        }
        String nomeMisura = proiezioni.sintesi(richiesta).nomeMisura();
        var contatto = contatti.registra(richiestaId, erogatoreId, ambito, nomeMisura, clock.instant());
        avvisi.avvisaDisponibilita(richiestaId, contatto.id(), erogatoreId);
        segnali.contatto(contatto);
        return contatto;
    }

    @Override
    @Transactional
    public RichiestaSintesi assegnaErogatore(IdentitaAutenticata attore, UUID contattoId) {
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.ASSEGNA, attore);
        var richiestaId = contatti.cercaRiferimento(contattoId).map(ContattiRepository.Riferimento::richiestaId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var richiesta = blocca(richiestaId);
        var contatto = contatti.cerca(contattoId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var assegnata = richiesta.assegna(contatto, ricerca(richiesta));
        // Come all'interpello, l'opzione si ricontrolla sotto lock, dopo quello della pratica.
        if (!catalogo.bloccaCompatibilita(richiesta.misuraId(), richiesta.comuneCodice(),
                contatto.erogatoreId(), TraduzioneCatalogo.ambito(contatto.ambito()))) {
            throw new ConflittoRichiestaException("L'erogatore non è più abilitato per questa opzione");
        }
        salva(attore, richiesta, assegnata);
        return proiezioni.sintesi(assegnata);
    }

    /**
     * Conferma l'accordo secondo l'ambito di assegnazione. Il lock della pratica
     * serializza i comandi e consente di salvare stato e accordo insieme.
     *
     * <p>Ricontrolla sotto lock che l'account dell'erogatore assegnato sia ancora attivo: una revoca
     * avvenuta dopo l'assegnazione impedisce la conferma (#67). Misura disattivata, offerta ritirata
     * o sede cambiata non la impediscono: la continuazione di queste pratiche resta a Q-20. La conferma è
     * notificata alla OPT richiedente e all'erogatore nella stessa transazione (#383).
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta in programmazione
     * @param accordo dettagli concordati per la modalità assegnata
     * @return dettaglio della richiesta confermata
     * @throws SecurityException se l'attore non è il Banco
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws DatiRichiestaNonValidiException se i dettagli sono invalidi o la modalità è incompatibile
     * @throws ConflittoRichiestaException se stato o assegnazione impediscono la conferma,
     *         la misura non consente più l'erogazione a distanza o l'erogatore è stato revocato
     * @see CoordinamentoRichiesteApi#confermaAccordo
     */
    @Override
    @Transactional
    public RichiestaDettaglio confermaAccordo(IdentitaAutenticata attore, UUID richiestaId,
            DettagliAccordo accordo) {
        return confermaAccordo(attore, richiestaId, accordo, VersioneVista.QUALSIASI);
    }

    @Override
    @Transactional
    public RichiestaDettaglio confermaAccordo(IdentitaAutenticata attore, UUID richiestaId,
            DettagliAccordo accordo, VersioneVista vista) {
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.CONFERMA, attore);
        var richiesta = blocca(richiestaId);
        richiesta.verificaStatoVisto(vista.stati());
        // Le proposte si leggono sotto il lock della pratica, che ogni proposta e ogni assenso prendono.
        if (vista.revisioneProposte() != null && vista.revisioneProposte()
                != new TrattativaAppuntamento(richiestaId, proposte.elenco(richiestaId)).revisione()) {
            throw new PraticaCambiataException();
        }
        var confermata = richiesta.conferma(accordo, clock.instant());
        if (confermata.accordo() instanceof AccordoADistanza
                && !catalogo.bloccaAbilitazioneADistanza(confermata.misuraId())) {
            throw new ConflittoRichiestaException("L'abilitazione della misura impedisce la conferma a distanza");
        }
        if (!utenze.bloccaAccountAttivo(confermata.erogatoreId())) {
            throw new ConflittoRichiestaException("L'erogatore assegnato non è più disponibile");
        }
        var confermataIl = salva(attore, richiesta, confermata);
        var dettaglio = proiezioni.dettaglio(attore, confermata, confermataIl);
        avvisi.avvisaAccordo(riferimento(confermata, dettaglio.richiesta().nomeMisura())
                .conAppuntamento(dataOra(confermata.accordo())), confermata.titolareId(), confermata.erogatoreId());
        return dettaglio;
    }

    /**
     * Registra il rifiuto dopo aver acquisito il lock della pratica.
     * Durante la ricerca il sistema verifica l'esito più recente di ogni opzione
     * compatibile, compresa quella a distanza. Dopo l'assegnazione il Banco valuta
     * l'esito della trattativa tenuta fuori dal flusso dei contatti. Il rifiuto è notificato alla OPT
     * richiedente nella stessa transazione (#383).
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta da rifiutare
     * @return sintesi della richiesta rifiutata
     * @throws SecurityException se l'attore non è il Banco
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws ConflittoRichiestaException se lo stato è incompatibile, un contatto è in attesa
     *         o, durante la ricerca, resta un'opzione compatibile senza diniego
     * @see CoordinamentoRichiesteApi#rifiutaRichiesta
     */
    @Override
    @Transactional
    public RichiestaSintesi rifiutaRichiesta(IdentitaAutenticata attore, UUID richiestaId) {
        return rifiutaRichiesta(attore, richiestaId, VersioneVista.QUALSIASI);
    }

    @Override
    @Transactional
    public RichiestaSintesi rifiutaRichiesta(IdentitaAutenticata attore, UUID richiestaId, VersioneVista vista) {
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.RIFIUTA, attore);
        var richiesta = blocca(richiestaId);
        richiesta.verificaStatoVisto(vista.stati());
        var rifiutata = richiesta.rifiuta(ricerca(richiesta));
        salva(attore, richiesta, rifiutata);
        var sintesi = proiezioni.sintesi(rifiutata);
        avvisi.avvisaRifiuto(riferimento(rifiutata, sintesi.nomeMisura()), rifiutata.titolareId());
        return sintesi;
    }

    private static RiferimentoPratica riferimento(RichiestaDiMisura richiesta, String nomeMisura) {
        return new RiferimentoPratica(richiesta.id(), nomeMisura, richiesta.comuneCodice());
    }

    /** {@return data e ora concordate, in presenza o a distanza} */
    private static Instant dataOra(DettagliAccordo accordo) {
        return switch (accordo) {
            case AccordoInPresenza inPresenza -> inPresenza.dataOra();
            case AccordoADistanza aDistanza -> aDistanza.dataOra();
        };
    }

    /**
     * Salva la transizione calcolata dalla pratica bloccata e la registra nello storico a nome dell'attore. Ogni
     * comando di coordinamento cambia lo stato.
     *
     * @return istante registrato per la transizione
     */
    private Instant salva(IdentitaAutenticata attore, RichiestaDiMisura prima, RichiestaDiMisura dopo) {
        return transizioni.applica(prima, dopo, OrigineTransizione.comando(attore, clock.instant()))
                .orElseThrow(() -> new IllegalStateException("Il comando non cambia lo stato della pratica"));
    }

    /**
     * Contatti della pratica e opzioni compatibili su cui lo stato decide. Le opzioni sono gli erogatori compatibili
     * con misura e comune della pratica, esclusa la OPT che l'ha inviata; contatti e Catalogo si leggono solo se lo
     * stato ne ha bisogno.
     */
    private RicercaPratica ricerca(RichiestaDiMisura richiesta) {
        return RicercaPratica.daLeggere(() -> contatti.storico(richiesta.id()), () -> catalogo
                .cercaErogatoriCompatibili(richiesta.misuraId(), richiesta.comuneCodice()).stream()
                .filter(opzione -> !opzione.accountId().equals(richiesta.titolareId()))
                .map(TraduzioneCatalogo::erogatore)
                .toList());
    }

    private RichiestaDiMisura blocca(UUID richiestaId) {
        return richieste.cercaPerAggiornamento(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
    }
}
