package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioConsultabile;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioPerDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Letture della #48: elenco della OPT, coda del Banco con il suo contatore e consultazione delle pratiche. La
 * composizione delle risposte è di {@link ProiezioniRichiesta}, le regole di accesso di
 * {@link RegoleAccessoRichiesta}.
 */
@Service
@Transactional(readOnly = true)
public class ServizioConsultazioneRichieste implements ConsultazioneRichiesteApi {
    private final RichiestaRepository repository;
    private final ContattiRepository contatti;
    private final ParoleCercate paroleCercate;
    private final ProiezioniRichiesta proiezioni;
    private final Clock clock;

    /**
     * Crea le letture delle richieste.
     *
     * @param repository persistenza delle richieste
     * @param contatti verifica dei contatti aperti per la disponibilità
     * @param catalogo nomi di misure e comuni, per la ricerca e le risposte
     * @param nomiAccount ricerca delle OPT per nome nella coda del Banco
     * @param clock istante dell'apertura della Coda
     */
    public ServizioConsultazioneRichieste(RichiestaRepository repository, ContattiRepository contatti,
            ConsultazioneCatalogoApi catalogo, NomiAccountApi nomiAccount, Clock clock) {
        this.repository = repository;
        this.contatti = contatti;
        this.paroleCercate = new ParoleCercate(catalogo, nomiAccount);
        this.proiezioni = new ProiezioniRichiesta(catalogo);
        this.clock = clock;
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
        return new CodaBanco(letturaCoda(ricerca).mapElenco(coda -> proiezioni.vociCoda(attore, coda)), repository.contaCodaPerStato());
    }

    @Override
    public long contaRichiesteNuove(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return repository.contaArriviDopoAperturaCoda(attore.accountId());
    }

    @Override
    @Transactional
    public void segnaCodaAperta(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        repository.registraAperturaCoda(attore.accountId(), clock.instant());
    }

    private Pagina<RichiestaDiMisura> letturaCoda(RicercaRichieste ricerca) {
        FiltroRichieste filtro = filtro(ricerca, true);
        if (filtro.senzaRisultati()) {
            return Pagina.vuota(ricerca.pagina());
        }
        return Pagina.letta(repository.codaBanco(filtro, ricerca.pagina()), ricerca.pagina(),
                () -> repository.contaCodaBanco(filtro));
    }

    /** Ricerca negli elenchi: OPT e comuni contano solo per la coda del Banco, che li mostra. */
    private FiltroRichieste filtro(RicercaRichieste ricerca, boolean coda) {
        return new FiltroRichieste(ricerca.stato(), paroleCercate.corrispondenze(ricerca.testo(), coda),
                ricerca.piuRecentiPrima());
    }

    @Override
    public DettaglioConsultabile consultaDettaglio(IdentitaAutenticata attore, UUID richiestaId) {
        var richiesta = carica(attore, richiestaId);
        if (RegoleAccessoRichiesta.puoConsultare(attore, richiesta.soggetti())) {
            return proiezioni.dettaglio(attore, richiesta);
        }
        RegoleAccessoRichiesta.verificaErogatore(attore);
        var contatto = contatti.cercaRispondibile(richiestaId, attore.accountId());
        ControlloAccesso.richiedi(contatto.isPresent(), "Accesso negato alla richiesta");
        var dati = contatto.orElseThrow();
        return new DettaglioPerDisponibilita(richiestaId, dati.misuraId(), dati.nomeMisura(),
                dati.tipoDestinatario(), dati.comuneCodice());
    }

    @Override
    public RichiestaDettaglio consultaRichiesta(IdentitaAutenticata attore, UUID richiestaId) {
        var richiesta = carica(attore, richiestaId);
        RegoleAccessoRichiesta.verificaConsultazione(attore, richiesta.soggetti());
        return proiezioni.dettaglio(attore, richiesta);
    }

    private RichiestaDiMisura carica(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaIdentita(attore);
        if (richiestaId == null) {
            throw new DatiRichiestaNonValidiException(Map.of("richiestaId", "Identificativo obbligatorio"));
        }
        return repository.cercaPerId(richiestaId)
                .orElseThrow(() -> new RisorsaRichiesteNonTrovataException());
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
        return proiezioni.dettagli(attore, consultabili);
    }
}
