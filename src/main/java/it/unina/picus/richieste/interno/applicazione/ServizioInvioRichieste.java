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
import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacyRepository;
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
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.function.BooleanSupplier;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RichiestaNonRegistrataException;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Casi d'uso della #48, senza comandi di transizione appartenenti al coordinamento: invio idempotente,
 * elenchi e consultazioni. La forma dei dati è controllata da {@link ValidazioneInvio}, la composizione
 * delle risposte da {@link ProiezioniRichiesta}. Il contratto {@link InvioRichiesteApi} è servito da
 * {@link InvioConOscuramento}, che oscura i dati personali della descrizione prima di {@link #registra}.
 */
@Service
@Transactional(readOnly = true)
public class ServizioInvioRichieste implements InvioRichiesteApi {
    /** Etichette degli stati scritte negli elenchi delle richieste: la ricerca libera trova anche queste. */
    private static final Map<StatoRichiesta, String> ETICHETTE_STATO = Map.of(
            StatoRichiesta.CREATA, "Creata", StatoRichiesta.PRESA_IN_CARICO, "Presa in carico",
            StatoRichiesta.IN_PROGRAMMAZIONE, "In programmazione", StatoRichiesta.CONFERMATA, "Confermata",
            StatoRichiesta.RIFIUTATA, "Rifiutata", StatoRichiesta.ANNULLATA, "Annullata");
    /** Richieste inviate e non ancora prese in carico: il lavoro nuovo del Banco. */
    private static final FiltroRichieste NUOVE = new FiltroRichieste(StatoRichiesta.CREATA, List.of(), false);

    private final RichiestaRepository repository;
    private final ConsultazioneCatalogoApi catalogo;
    private final SelezioneMisureApi selezioneMisure;
    private final NomiAccountApi nomiAccount;
    private final ProiezioniRichiesta proiezioni;
    private final Clock clock;
    private final BooleanSupplier oscuramentoAttivoInScrittura;

    /**
     * Crea il caso d'uso di invio e consultazione delle richieste.
     *
     * @param repository persistenza delle richieste
     * @param catalogo consultazione storica e attiva di misure e comuni
     * @param selezioneMisure verifica transazionale sotto lock condiviso della misura selezionata
     * @param nomiAccount ricerca delle OPT per nome nella coda del Banco
     * @param impostazioniPrivacy impostazione del Banco, ricontrollata prima di salvare una descrizione in chiaro
     * @param clock sorgente dell'istante di invio
     */
    @Autowired
    public ServizioInvioRichieste(
            RichiestaRepository repository,
            ConsultazioneCatalogoApi catalogo,
            SelezioneMisureApi selezioneMisure,
            NomiAccountApi nomiAccount,
            ImpostazioniPrivacyRepository impostazioniPrivacy,
            Clock clock) {
        this(repository, catalogo, selezioneMisure, nomiAccount, clock,
                () -> impostazioniPrivacy.bloccaPerRegistrazione().oscuramentoAttivo());
    }

    /**
     * Crea il caso d'uso senza l'impostazione del Banco: {@link #invia} resta invariato, mentre una descrizione da
     * salvare in chiaro passata a {@link #registra} si considera sempre da oscurare.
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
        this(repository, catalogo, selezioneMisure, nomiAccount, clock, () -> true);
    }

    private ServizioInvioRichieste(RichiestaRepository repository, ConsultazioneCatalogoApi catalogo,
            SelezioneMisureApi selezioneMisure, NomiAccountApi nomiAccount, Clock clock,
            BooleanSupplier oscuramentoAttivoInScrittura) {
        this.repository = repository;
        this.catalogo = catalogo;
        this.selezioneMisure = selezioneMisure;
        this.nomiAccount = nomiAccount;
        this.proiezioni = new ProiezioniRichiesta(catalogo);
        this.clock = clock;
        this.oscuramentoAttivoInScrittura = oscuramentoAttivoInScrittura;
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
        var scritta = new DescrizioneScritta(validati.description(), null, false);
        return registra(attore, validati, scritta, riferimentoInvio);
    }

    /**
     * Registra un invio i cui dati hanno già superato {@link ValidazioneInvio}, come {@link #invia}. La descrizione
     * può essere quella oscurata da {@link InvioConOscuramento}, che con i segnaposto può superare la lunghezza
     * ammessa per il testo scritto dalla OPT: per questo non viene validata di nuovo.
     *
     * <p>Un ritento con lo stesso riferimento si confronta con la descrizione scritta, non con quella da salvare. Con
     * l'impronta è lo stesso invio solo se la descrizione originale è la stessa, anche quando i testi oscurati
     * coincidono; una richiesta registrata senza impronta, cioè prima della V50, si confronta con il testo scritto. Il
     * riferimento resta preso in modo condiviso fino al termine della transazione: i ritenti concorrenti procedono come
     * senza oscuramento, mentre un rifiuto certo ({@link #rifiutaInvio}) aspetta la fine della registrazione.</p>
     *
     * <p>Una descrizione {@link DescrizioneScritta#daRicontrollare() da ricontrollare} si salva in chiaro solo se,
     * subito prima dell'inserimento, l'oscuramento risulta ancora disattivato. L'impostazione resta bloccata in modo
     * condiviso fino al commit: il Banco che la riattiva aspetta la fine della registrazione.</p>
     *
     * @param attore identità verificata della OPT richiedente
     * @param validati dati normalizzati da {@link ValidazioneInvio#normalizza}, con la descrizione da salvare
     * @param scritta descrizione scritta dalla OPT, con la sua impronta
     * @param riferimentoInvio chiave opzionale di idempotenza
     * @return sintesi della richiesta registrata o recuperata
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è una OPT autorizzata
     * @throws DatiRichiestaNonValidiException se la misura non è attiva o il comune non è in catalogo
     * @throws ConflittoRichiestaException se la chiave di idempotenza è già associata a dati diversi
     * @throws RichiestaNonRegistrataException se il riferimento è stato chiuso da un rifiuto certo
     * @throws OscuramentoRiattivatoException se la descrizione andava salvata in chiaro ma l'oscuramento è stato
     *                                        riattivato: non viene registrato nulla
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RichiestaSintesi registra(IdentitaAutenticata attore, DatiInvio validati, DescrizioneScritta scritta,
            UUID riferimentoInvio) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        if (riferimentoInvio != null) {
            repository.bloccaRiferimentoPerRegistrazione(attore.accountId(), riferimentoInvio);
            if (repository.invioRifiutato(attore.accountId(), riferimentoInvio)) {
                throw new RichiestaNonRegistrataException();
            }
        }
        var comuneCatalogo = catalogo.cercaComune(validati.comuneCodice());
        DatiInvio normalizzati = comuneCatalogo.map(comune -> validati.conComune(comune.codice())).orElse(validati);
        var precedente = repository.cercaPerInvio(attore.accountId(), riferimentoInvio);
        if (precedente.isPresent()) {
            return confermaInvio(precedente.get(), normalizzati, scritta);
        }

        Map<String, String> errori = new LinkedHashMap<>();
        if (catalogo.cercaMisura(normalizzati.misuraId()).filter(Misura::attiva).isEmpty()) {
            var ritento = recuperaRitentoConcorrente(attore.accountId(), riferimentoInvio, normalizzati, scritta);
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
            return recuperaRitentoConcorrente(attore.accountId(), riferimentoInvio, normalizzati, scritta)
                    .orElseThrow(() -> new DatiRichiestaNonValidiException(
                            Map.of("misuraId", ValidazioneInvio.ERRORE_MISURA)));
        }
        if (scritta.daRicontrollare() && oscuramentoAttivoInScrittura.getAsBoolean()) {
            throw new OscuramentoRiattivatoException();
        }

        var nuova = RichiestaDiMisura.inviata(attore.accountId(), normalizzati, clock.instant(), riferimentoInvio);
        var impronta = scritta.impronta();
        var registrata = impronta == null ? repository.registra(nuova) : repository.registra(nuova, impronta);
        // Senza inserimento la richiesta è quella di un ritento concorrente con lo stesso riferimento.
        return registrata.id().equals(nuova.id()) ? proiezioni.sintesi(registrata)
                : confermaInvio(registrata, normalizzati, scritta);
    }

    /**
     * Rende certo il rifiuto di un invio che non può essere registrato: sotto il blocco esclusivo del riferimento,
     * se nessuna richiesta della OPT lo usa, lo chiude, così nessun tentativo con lo stesso riferimento, nemmeno uno
     * già in corso, può registrare la richiesta dopo il rifiuto. Un tentativo che sta registrando viene atteso.
     *
     * @param attore identità verificata della OPT richiedente
     * @param riferimentoInvio chiave di idempotenza, oppure {@code null}
     * @return {@code true} se il rifiuto è certo; {@code false} se il riferimento appartiene già a una richiesta
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    boolean rifiutaInvio(IdentitaAutenticata attore, UUID riferimentoInvio) {
        if (riferimentoInvio == null) {
            return true;
        }
        repository.bloccaRiferimentoPerRifiuto(attore.accountId(), riferimentoInvio);
        if (repository.cercaPerInvio(attore.accountId(), riferimentoInvio).isPresent()) {
            return false;
        }
        repository.registraRifiutoInvio(attore.accountId(), riferimentoInvio, clock.instant());
        return true;
    }

    private Optional<RichiestaSintesi> recuperaRitentoConcorrente(
            UUID accountId, UUID riferimentoInvio, DatiInvio normalizzati, DescrizioneScritta scritta) {
        if (riferimentoInvio == null) {
            return Optional.empty();
        }
        // Un invio concorrente può avere concluso prima della disattivazione o del lock.
        return repository.cercaPerInvio(accountId, riferimentoInvio)
                .map(concorrente -> confermaInvio(concorrente, normalizzati, scritta));
    }

    private RichiestaSintesi confermaInvio(RichiestaDiMisura richiesta, DatiInvio dati, DescrizioneScritta scritta) {
        if (!stessoInvio(richiesta, dati, scritta)) {
            throw new ConflittoRichiestaException("Il riferimento di invio è già associato a dati diversi");
        }
        return proiezioni.sintesi(richiesta);
    }

    /**
     * Dopo l'oscuramento la descrizione si confronta con l'impronta dell'originale, non con il testo salvato. Una
     * richiesta registrata senza impronta, cioè prima della V50 o senza oscuramento, si confronta con il testo scritto
     * dalla OPT, mai con quello oscurato da salvare.
     */
    private boolean stessoInvio(RichiestaDiMisura richiesta, DatiInvio dati, DescrizioneScritta scritta) {
        DatiInvio scritti = dati.conDescrizione(scritta.testo());
        var impronta = scritta.impronta();
        if (impronta == null) {
            return richiesta.stessoInvio(scritti);
        }
        return repository.cercaImprontaDescrizione(richiesta.id())
                .map(registrata -> richiesta.stessiDatiOltreLaDescrizione(dati) && registrata.equals(impronta))
                .orElseGet(() -> richiesta.stessoInvio(scritti));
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

    @Override
    public long contaRichiesteNuove(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return repository.contaCodaBanco(NUOVE);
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
