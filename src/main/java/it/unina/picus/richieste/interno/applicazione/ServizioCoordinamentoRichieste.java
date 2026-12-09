package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.RicercaErogatoriApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.Candidato;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.OrdinamentoErogatori;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Service Layer: i comandi condividono il lock della pratica con le risposte degli erogatori. */
@Service
@Transactional(readOnly = true)
public class ServizioCoordinamentoRichieste implements CoordinamentoRichiesteApi {
    private final RichiestaRepository richieste;
    private final ContattiRepository contatti;
    private final RicercaErogatoriApi catalogo;
    private final ProiezioniRichiesta proiezioni;
    private final AvvisiOperativiApi avvisi;
    private final SegnaliRichieste segnali;
    private final UtenzeApi utenze;
    private final Clock clock;

    /**
     * Collega il coordinamento alle porte di persistenza e degli altri moduli.
     *
     * @param richieste accesso alle pratiche e al loro lock
     * @param contatti accesso alle richieste di disponibilità
     * @param catalogo ricerca di erogatori compatibili
     * @param misure nomi delle misure riportati nelle risposte e nei contatti
     * @param avvisi registrazione degli avvisi operativi e delle notifiche di rifiuto e accordo
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param utenze stato dell'account dell'erogatore assegnato
     * @param clock orologio dei contatti e dello storico dei cambi di stato
     */
    public ServizioCoordinamentoRichieste(RichiestaRepository richieste, ContattiRepository contatti,
            RicercaErogatoriApi catalogo, ConsultazioneCatalogoApi misure, AvvisiOperativiApi avvisi,
            SegnaliRichieste segnali, UtenzeApi utenze, Clock clock) {
        this.richieste = richieste;
        this.contatti = contatti;
        this.catalogo = catalogo;
        this.proiezioni = new ProiezioniRichiesta(misure);
        this.avvisi = avvisi;
        this.segnali = segnali;
        this.utenze = utenze;
        this.clock = clock;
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
        salva(attore, richiesta.stato(), presa);
        return proiezioni.sintesi(presa);
    }

    @Override
    public List<Candidato> cercaErogatoriOrdinati(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        var richiesta = richieste.cercaPerId(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        richiesta.verificaCandidatiConsultabili();
        return OrdinamentoErogatori.ordina(compatibili(richiesta, contatti.storico(richiestaId)),
                richieste.carichiConfermati(clock.instant()));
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
        richiesta.verificaPresaInCarico();
        verificaAssenzaContattiInAttesa(richiestaId);
        var storico = contatti.storico(richiestaId);
        verificaNonRitirato(storico, erogatoreId);
        var opzioni = compatibili(richiesta, storico);
        if (opzioni.stream().noneMatch(o -> o.accountId().equals(erogatoreId) && o.ambito() == ambito)) {
            throw new DatiRichiestaNonValidiException(Map.of("contatto", "Erogatore non compatibile con la richiesta"));
        }
        if (ambito == AmbitoContatto.CENTRO_PICUS_A_DISTANZA) {
            verificaEsaurimentoLocale(storico, opzioni);
        }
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
        richiesta.verificaPresaInCarico();
        var contatto = contatti.cerca(contattoId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        if (contatto.esito() != EsitoContatto.DISPONIBILE) {
            throw new ConflittoRichiestaException("Il contatto non attesta disponibilità");
        }
        var storico = contatti.storico(richiestaId);
        var ultimo = ultimiContatti(storico).get(new Opzione(contatto.erogatoreId(), contatto.ambito()));
        if (ultimo == null || !ultimo.id().equals(contattoId)) {
            throw new ConflittoRichiestaException("La risposta è stata superata da un contatto successivo");
        }
        verificaNonRitirato(storico, contatto.erogatoreId());
        verificaAssenzaContattiInAttesa(richiestaId);
        if (contatto.erogatoreId().equals(richiesta.titolareId())) {
            throw new ConflittoRichiestaException("La OPT titolare non può erogare la propria richiesta");
        }
        if (!catalogo.bloccaCompatibilita(richiesta.misuraId(), richiesta.comuneCodice(),
                contatto.erogatoreId(), TraduzioneCatalogo.ambito(contatto.ambito()))) {
            throw new ConflittoRichiestaException("L'erogatore non è più abilitato per questa opzione");
        }
        var assegnata = richiesta.assegna(contatto.erogatoreId(), contatto.ambito());
        salva(attore, richiesta.stato(), assegnata);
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
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.CONFERMA, attore);
        var richiesta = blocca(richiestaId);
        var confermata = richiesta.conferma(accordo, clock.instant());
        if (confermata.accordo() instanceof AccordoADistanza
                && !catalogo.bloccaAbilitazioneADistanza(confermata.misuraId())) {
            throw new ConflittoRichiestaException("L'abilitazione della misura impedisce la conferma a distanza");
        }
        if (!utenze.bloccaAccountAttivo(confermata.erogatoreId())) {
            throw new ConflittoRichiestaException("L'erogatore assegnato non è più disponibile");
        }
        var confermataIl = salva(attore, richiesta.stato(), confermata);
        var dettaglio = proiezioni.dettaglio(attore, confermata, confermataIl);
        avvisi.avvisaAccordo(riferimento(confermata, dettaglio.richiesta().nomeMisura()), confermata.titolareId(),
                confermata.erogatoreId());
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
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.RIFIUTA, attore);
        var richiesta = blocca(richiestaId);
        var rifiutata = richiesta.rifiuta();
        verificaAssenzaContattiInAttesa(richiestaId);
        if (richiesta.statoPratica().rifiutoRichiedeOpzioniEsaurite()) {
            verificaOpzioniEsaurite(richiesta, contatti.storico(richiestaId));
        }
        salva(attore, richiesta.stato(), rifiutata);
        var sintesi = proiezioni.sintesi(rifiutata);
        avvisi.avvisaRifiuto(riferimento(rifiutata, sintesi.nomeMisura()), rifiutata.titolareId());
        return sintesi;
    }

    private static RiferimentoPratica riferimento(RichiestaDiMisura richiesta, String nomeMisura) {
        return new RiferimentoPratica(richiesta.id(), nomeMisura, richiesta.comuneCodice());
    }

    private void verificaOpzioniEsaurite(RichiestaDiMisura richiesta, List<ContattoDisponibilita> storico) {
        if (haOpzioniNonDeclinate(storico, compatibili(richiesta, storico))) {
            throw new ConflittoRichiestaException("Restano opzioni compatibili da valutare");
        }
    }

    /**
     * Salva la transizione calcolata dalla pratica bloccata, se nel frattempo lo stato non è cambiato,
     * e la registra nello storico a nome dell'attore.
     *
     * @return istante registrato per la transizione
     */
    private Instant salva(IdentitaAutenticata attore, StatoRichiesta statoAtteso, RichiestaDiMisura richiesta) {
        var origine = OrigineTransizione.comando(attore, clock.instant());
        if (!richieste.aggiorna(statoAtteso, richiesta, origine)) {
            throw new ConflittoRichiestaException("La pratica è cambiata nel frattempo");
        }
        segnali.pratica(richiesta);
        return origine.avvenutaIl();
    }

    /**
     * Erogatori compatibili con misura e comune della pratica, esclusi la OPT che l'ha inviata e gli
     * erogatori a cui il Banco ha ritirato un contatto della stessa pratica.
     */
    private List<ErogatoreCandidato> compatibili(RichiestaDiMisura richiesta, List<ContattoDisponibilita> storico) {
        var ritirati = ritirati(storico);
        return catalogo.cercaErogatoriCompatibili(richiesta.misuraId(), richiesta.comuneCodice()).stream()
                .filter(opzione -> !opzione.accountId().equals(richiesta.titolareId()))
                .filter(opzione -> !ritirati.contains(opzione.accountId()))
                .map(TraduzioneCatalogo::erogatore)
                .toList();
    }

    private static Set<UUID> ritirati(List<ContattoDisponibilita> storico) {
        return storico.stream().filter(c -> c.esito() == EsitoContatto.RITIRATO)
                .map(ContattoDisponibilita::erogatoreId).collect(Collectors.toSet());
    }

    private static void verificaNonRitirato(List<ContattoDisponibilita> storico, UUID erogatoreId) {
        if (ritirati(storico).contains(erogatoreId)) {
            throw new ConflittoRichiestaException("Il Banco ha ritirato un contatto con questo erogatore");
        }
    }

    private void verificaEsaurimentoLocale(List<ContattoDisponibilita> storico, List<ErogatoreCandidato> opzioni) {
        var locali = opzioni.stream().filter(o -> o.ambito() != AmbitoContatto.CENTRO_PICUS_A_DISTANZA).toList();
        if (haOpzioniNonDeclinate(storico, locali)) {
            throw new ConflittoRichiestaException("Valutare prima la disponibilità degli erogatori locali");
        }
    }

    private boolean haOpzioniNonDeclinate(List<ContattoDisponibilita> storico, List<ErogatoreCandidato> opzioni) {
        if (opzioni.isEmpty()) {
            return false;
        }
        var ultimi = ultimiContatti(storico);
        return opzioni.stream().anyMatch(opzione -> {
            var ultimo = ultimi.get(new Opzione(opzione.accountId(), opzione.ambito()));
            return ultimo == null || ultimo.esito() != EsitoContatto.NON_DISPONIBILE;
        });
    }

    private static Map<Opzione, ContattoDisponibilita> ultimiContatti(List<ContattoDisponibilita> storico) {
        Map<Opzione, ContattoDisponibilita> ultimi = new HashMap<>();
        storico.forEach(c -> ultimi.put(new Opzione(c.erogatoreId(), c.ambito()), c));
        return ultimi;
    }

    private void verificaAssenzaContattiInAttesa(UUID richiestaId) {
        if (contatti.inAttesa(richiestaId)) {
            throw new ConflittoRichiestaException("Un contatto è ancora in attesa di risposta");
        }
    }

    private RichiestaDiMisura blocca(UUID richiestaId) {
        return richieste.cercaPerAggiornamento(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
    }

    private record Opzione(UUID accountId, AmbitoContatto ambito) {}
}
