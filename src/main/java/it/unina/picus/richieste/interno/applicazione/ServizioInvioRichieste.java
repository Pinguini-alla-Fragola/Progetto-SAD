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
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.ValidazioneInvio;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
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
    private final RichiestaRepository repository;
    private final ConsultazioneCatalogoApi catalogo;
    private final SelezioneMisureApi selezioneMisure;
    private final ProiezioniRichiesta proiezioni;
    private final Clock clock;

    /**
     * Crea il caso d'uso di invio e consultazione delle richieste.
     *
     * @param repository persistenza delle richieste
     * @param catalogo consultazione storica e attiva di misure e comuni
     * @param selezioneMisure verifica transazionale sotto lock condiviso della misura selezionata
     * @param clock sorgente dell'istante di invio
     */
    public ServizioInvioRichieste(
            RichiestaRepository repository,
            ConsultazioneCatalogoApi catalogo,
            SelezioneMisureApi selezioneMisure,
            Clock clock) {
        this.repository = repository;
        this.catalogo = catalogo;
        this.selezioneMisure = selezioneMisure;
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
        return registra(attore, ValidazioneInvio.normalizza(dati), riferimentoInvio);
    }

    /**
     * Registra un invio i cui dati hanno già superato {@link ValidazioneInvio}, come {@link #invia}. La descrizione
     * può essere quella oscurata da {@link InvioConOscuramento}, che con i segnaposto può superare la lunghezza
     * ammessa per il testo scritto dalla OPT: per questo non viene validata di nuovo.
     *
     * @param attore identità verificata della OPT richiedente
     * @param validati dati normalizzati da {@link ValidazioneInvio#normalizza}
     * @param riferimentoInvio chiave opzionale di idempotenza
     * @return sintesi della richiesta registrata o recuperata
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è una OPT autorizzata
     * @throws DatiRichiestaNonValidiException se la misura non è attiva o il comune non è in catalogo
     * @throws ConflittoRichiestaException se la chiave di idempotenza è già associata a dati diversi
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RichiestaSintesi registra(IdentitaAutenticata attore, DatiInvio validati, UUID riferimentoInvio) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        var comuneCatalogo = catalogo.cercaComune(validati.comuneCodice());
        DatiInvio normalizzati = comuneCatalogo
                .map(comune -> new DatiInvio(validati.misuraId(), validati.tipoDestinatario(),
                        comune.codice(), validati.description()))
                .orElse(validati);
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

    /**
     * Indica se la OPT ha già registrato una richiesta con questo riferimento di invio.
     *
     * @param attore identità verificata della OPT richiedente
     * @param riferimentoInvio chiave di idempotenza, oppure {@code null}
     * @return {@code true} solo se il riferimento appartiene a una richiesta registrata della OPT
     */
    boolean invioRegistrato(IdentitaAutenticata attore, UUID riferimentoInvio) {
        return repository.cercaPerInvio(attore.accountId(), riferimentoInvio).isPresent();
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
    public List<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        return proiezioni.sintesi(repository.cercaPerTitolare(attore.accountId()));
    }

    @Override
    public List<RichiestaSintesi> codaBanco(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return proiezioni.sintesi(repository.codaBanco());
    }

    @Override
    public List<VoceCodaBanco> codaBancoConRiferimenti(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return proiezioni.vociCoda(repository.codaBanco());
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
