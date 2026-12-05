package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.SelezioneMisureApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste.Corrispondenze;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.ValidazioneInvio;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Casi d'uso della #48, senza comandi di transizione appartenenti al coordinamento: invio idempotente,
 * elenchi e consultazioni. La forma dei dati è controllata da {@link ValidazioneInvio}, la composizione
 * delle risposte da {@link ProiezioniRichiesta}.
 */
@Service
@Transactional(readOnly = true)
public class ServizioInvioRichieste implements InvioRichiesteApi {
    /** Etichette degli stati scritte negli elenchi delle richieste: la ricerca libera trova anche queste. */
    private static final Map<StatoRichiesta, String> ETICHETTE_STATO = Map.of(
            StatoRichiesta.CREATA, "Creata", StatoRichiesta.PRESA_IN_CARICO, "Presa in carico",
            StatoRichiesta.IN_PROGRAMMAZIONE, "In programmazione", StatoRichiesta.CONFERMATA, "Confermata",
            StatoRichiesta.RIFIUTATA, "Rifiutata", StatoRichiesta.ANNULLATA, "Annullata");

    private final RichiestaRepository repository;
    private final ConsultazioneCatalogoApi catalogo;
    private final SelezioneMisureApi selezioneMisure;
    private final NomiAccountApi nomiAccount;
    private final ProiezioniRichiesta proiezioni;
    private final Clock clock;

    /**
     * Crea il caso d'uso di invio e consultazione delle richieste.
     *
     * @param repository persistenza delle richieste
     * @param catalogo consultazione storica e attiva di misure e comuni
     * @param selezioneMisure verifica transazionale sotto lock condiviso della misura selezionata
     * @param nomiAccount ricerca delle OPT per nome nella coda del Banco
     * @param clock sorgente dell'istante di invio
     */
    public ServizioInvioRichieste(
            RichiestaRepository repository,
            ConsultazioneCatalogoApi catalogo,
            SelezioneMisureApi selezioneMisure,
            NomiAccountApi nomiAccount,
            Clock clock) {
        this.repository = repository;
        this.catalogo = catalogo;
        this.selezioneMisure = selezioneMisure;
        this.nomiAccount = nomiAccount;
        this.proiezioni = new ProiezioniRichiesta(catalogo);
        this.clock = clock;
    }

    /**
     * Convalida i riferimenti del nuovo invio, acquisisce un lock condiviso sulla misura fino al
     * termine della transazione tramite {@link SelezioneMisureApi#bloccaMisuraAttiva(long)} e
     * registra la richiesta. Un ritento con la stessa chiave di idempotenza restituisce l'invio
     * originario anche se la misura è stata successivamente disattivata.
     *
     * @param attore identità verificata della OPT richiedente
     * @param dati dati della richiesta da registrare
     * @param riferimentoInvio chiave opzionale di idempotenza
     * @return sintesi della richiesta registrata o recuperata
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è una OPT autorizzata
     * @throws DatiRichiestaNonValidiException se i dati non sono validi o la misura non è attiva
     * @throws ConflittoRichiestaException se la chiave di idempotenza è già associata a dati diversi
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        DatiInvio validati = ValidazioneInvio.normalizza(dati);
        var comuneCatalogo = catalogo.cercaComune(validati.comuneCodice());
        DatiInvio normalizzati = comuneCatalogo.map(comune -> validati.conComune(comune.codice())).orElse(validati);
        var precedente = repository.cercaPerInvio(attore.accountId(), riferimentoInvio);
        if (precedente.isPresent()) {
            return confermaInvio(precedente.get(), normalizzati);
        }

        Map<String, String> errori = new LinkedHashMap<>();
        if (catalogo.cercaMisura(normalizzati.misuraId()).filter(Misura::attiva).isEmpty()) {
            var ritento = recuperaRitentoConcorrente(attore.accountId(), riferimentoInvio, normalizzati);
            if (ritento.isPresent()) {
                return ritento.get();
            }
            errori.put("misuraId", ValidazioneInvio.ERRORE_MISURA);
        }
        if (comuneCatalogo.isEmpty()) {
            errori.put("comuneCodice", ValidazioneInvio.ERRORE_COMUNE);
        }
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }

        if (!selezioneMisure.bloccaMisuraAttiva(normalizzati.misuraId())) {
            return recuperaRitentoConcorrente(attore.accountId(), riferimentoInvio, normalizzati)
                    .orElseThrow(() -> new DatiRichiestaNonValidiException(
                            Map.of("misuraId", ValidazioneInvio.ERRORE_MISURA)));
        }

        var nuova = RichiestaDiMisura.inviata(attore.accountId(), normalizzati, clock.instant(), riferimentoInvio);
        return confermaInvio(repository.registra(nuova), normalizzati);
    }

    private Optional<RichiestaSintesi> recuperaRitentoConcorrente(
            UUID accountId, UUID riferimentoInvio, DatiInvio normalizzati) {
        if (riferimentoInvio == null) {
            return Optional.empty();
        }
        // Un invio concorrente può avere concluso prima della disattivazione o del lock.
        return repository.cercaPerInvio(accountId, riferimentoInvio)
                .map(concorrente -> confermaInvio(concorrente, normalizzati));
    }

    private RichiestaSintesi confermaInvio(RichiestaDiMisura richiesta, DatiInvio dati) {
        if (!richiesta.stessoInvio(dati)) {
            throw new ConflittoRichiestaException("Il riferimento di invio è già associato a dati diversi");
        }
        return proiezioni.sintesi(richiesta);
    }

    @Override
    public Pagina<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore, RicercaRichieste ricerca) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        FiltroRichieste filtro = filtro(ricerca, false);
        if (filtro.senzaRisultati()) {
            return Pagina.vuota(ricerca.pagina());
        }
        UUID titolare = attore.accountId();
        return Pagina.letta(repository.cercaPerTitolare(titolare, filtro, ricerca.pagina()), ricerca.pagina(),
                () -> repository.contaPerTitolare(titolare, filtro)).mapElenco(proiezioni::sintesi);
    }

    @Override
    public Pagina<RichiestaSintesi> codaBanco(IdentitaAutenticata attore, RicercaRichieste ricerca) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return letturaCoda(ricerca).mapElenco(proiezioni::sintesi);
    }

    @Override
    public CodaBanco codaBancoConRiferimenti(IdentitaAutenticata attore, RicercaRichieste ricerca) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return new CodaBanco(letturaCoda(ricerca).mapElenco(proiezioni::vociCoda), repository.contaCodaPerStato());
    }

    private Pagina<RichiestaDiMisura> letturaCoda(RicercaRichieste ricerca) {
        FiltroRichieste filtro = filtro(ricerca, true);
        if (filtro.senzaRisultati()) {
            return Pagina.vuota(ricerca.pagina());
        }
        return Pagina.letta(repository.codaBanco(filtro, ricerca.pagina()), ricerca.pagina(),
                () -> repository.contaCodaBanco(filtro));
    }

    /**
     * Traduce ogni parola cercata negli identificativi che le tabelle delle richieste conoscono: misure e stati per
     * tutti gli elenchi, OPT e comuni solo per la coda del Banco, che li mostra. Dopo una parola senza corrispondenze
     * le altre non servono: l'elenco è comunque vuoto.
     */
    private FiltroRichieste filtro(RicercaRichieste ricerca, boolean coda) {
        List<Corrispondenze> parole = new ArrayList<>();
        for (String parola : RicercaTestuale.termini(ricerca.testo())) {
            Corrispondenze corrispondenze = new Corrispondenze(catalogo.cercaMisurePerNome(parola),
                    coda ? nomiAccount.cercaPerNome(parola, RuoloUtente.OPT) : Set.of(),
                    coda ? catalogo.cercaComuniPerNome(parola) : Set.of(), statiPerEtichetta(parola));
            parole.add(corrispondenze);
            if (corrispondenze.nessuna()) {
                break;
            }
        }
        return new FiltroRichieste(ricerca.stato(), parole, ricerca.piuRecentiPrima());
    }

    /** Stati la cui etichetta, scritta nella riga dell'elenco, contiene la parola cercata. */
    private static Set<StatoRichiesta> statiPerEtichetta(String parola) {
        return ETICHETTE_STATO.entrySet().stream()
                .filter(voce -> RicercaTestuale.contieneParola(voce.getValue(), parola))
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public RichiestaDettaglio consultaRichiesta(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaIdentita(attore);
        if (richiestaId == null) {
            throw new DatiRichiestaNonValidiException(Map.of("richiestaId", "Identificativo obbligatorio"));
        }
        var richiesta = repository.cercaPerId(richiestaId)
                .orElseThrow(() -> new RisorsaRichiesteNonTrovataException());
        RegoleAccessoRichiesta.verificaConsultazione(attore, richiesta.soggetti());
        return proiezioni.dettaglio(attore, richiesta, esiti(List.of(richiesta)).get(richiestaId));
    }

    @Override
    public List<RichiestaDettaglio> consultaRichieste(IdentitaAutenticata attore, Collection<UUID> richiestaIds) {
        RegoleAccessoRichiesta.verificaIdentita(attore);
        List<UUID> ordinati = ConsultazioneInBlocco.identificativi(richiestaIds,
                "Troppe richieste in una sola consultazione");
        if (ordinati.isEmpty()) {
            return List.of();
        }
        List<RichiestaDiMisura> consultabili = ConsultazioneInBlocco.nellOrdine(ordinati,
                repository.cercaPerIds(ordinati), RichiestaDiMisura::id,
                r -> RegoleAccessoRichiesta.puoConsultare(attore, r.soggetti()));
        return proiezioni.dettagli(attore, consultabili, esiti(consultabili));
    }

    /**
     * Legge dallo storico l'istante dell'esito, solo per le pratiche che ne hanno uno, legato allo
     * stato appena letto: un cambio concorrente non mescola lo stato di prima con l'istante di dopo.
     */
    private Map<UUID, Instant> esiti(List<RichiestaDiMisura> richieste) {
        Map<UUID, StatoRichiesta> concluse = richieste.stream().filter(r -> r.statoPratica().esito())
                .collect(Collectors.toMap(RichiestaDiMisura::id, RichiestaDiMisura::stato));
        return concluse.isEmpty() ? Map.of() : repository.entrateNegliStati(concluse);
    }
}
