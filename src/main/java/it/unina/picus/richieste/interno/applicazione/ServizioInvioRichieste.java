package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.SelezioneMisureApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import java.util.UUID;

/** Casi d'uso della #48, senza comandi di transizione appartenenti al coordinamento. */
@Service
@Transactional(readOnly = true)
public class ServizioInvioRichieste implements InvioRichiesteApi {
    private static final Logger LOG = LoggerFactory.getLogger(ServizioInvioRichieste.class);
    private static final String ERRORE_MISURA = "Seleziona una misura disponibile";
    /** Etichetta della riga quando il catalogo non risolve più la misura: l'elenco resta consultabile. */
    static final String MISURA_NON_DISPONIBILE = "Misura non disponibile";

    private final RichiestaRepository repository;
    private final ConsultazioneCatalogoApi catalogo;
    private final SelezioneMisureApi selezioneMisure;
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
        DatiInvio validati = validaENormalizza(dati);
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
            errori.put("misuraId", ERRORE_MISURA);
        }
        if (comuneCatalogo.isEmpty()) {
            errori.put("comuneCodice", "Seleziona un comune del catalogo");
        }
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }

        if (!selezioneMisure.bloccaMisuraAttiva(normalizzati.misuraId())) {
            return recuperaRitentoConcorrente(attore.accountId(), riferimentoInvio, normalizzati)
                    .orElseThrow(() -> new DatiRichiestaNonValidiException(Map.of("misuraId", ERRORE_MISURA)));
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
        return sintesi(richiesta, nomeMisura(richiesta));
    }

    @Override
    public List<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        return sintesi(repository.cercaPerTitolare(attore.accountId()));
    }

    @Override
    public List<RichiestaSintesi> codaBanco(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return sintesi(repository.codaBanco());
    }

    @Override
    public List<VoceCodaBanco> codaBancoConRiferimenti(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        List<RichiestaDiMisura> coda = repository.codaBanco();
        Map<Long, String> nomiMisure = nomiMisure(coda);
        return coda.stream()
                .map(r -> new VoceCodaBanco(sintesi(r, nomiMisure), r.titolareId(), r.comuneCodice()))
                .toList();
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
        return dettaglio(attore, richiesta, nomeMisura(richiesta));
    }

    /** Limite di pratiche per consultazione in blocco, pari al massimo di avvisi mostrati insieme. */
    static final int MASSIMO_CONSULTAZIONE_IN_BLOCCO = 200;

    @Override
    public List<RichiestaDettaglio> consultaRichieste(IdentitaAutenticata attore, Collection<UUID> richiestaIds) {
        RegoleAccessoRichiesta.verificaIdentita(attore);
        List<UUID> ordinati = richiestaIds == null ? List.of()
                : richiestaIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ordinati.size() > MASSIMO_CONSULTAZIONE_IN_BLOCCO) {
            throw new DatiRichiestaNonValidiException(Map.of("ids", "Troppe richieste in una sola consultazione"));
        }
        if (ordinati.isEmpty()) {
            return List.of();
        }
        Map<UUID, RichiestaDiMisura> trovate = new HashMap<>();
        repository.cercaPerIds(ordinati).forEach(r -> trovate.put(r.id(), r));
        List<RichiestaDiMisura> consultabili = ordinati.stream().map(trovate::get)
                .filter(r -> r != null && RegoleAccessoRichiesta.puoConsultare(attore, r.soggetti())).toList();
        Map<Long, String> nomiMisure = nomiMisure(consultabili);
        return consultabili.stream().map(r -> dettaglio(attore, r, nomiMisure)).toList();
    }

    private RichiestaDettaglio dettaglio(IdentitaAutenticata attore, RichiestaDiMisura richiesta,
            Map<Long, String> nomiMisure) {
        boolean riservati = RegoleAccessoRichiesta.vedeDatiDelTitolare(attore, richiesta.soggetti());
        return new RichiestaDettaglio(sintesi(richiesta, nomiMisure),
                riservati ? richiesta.titolareId() : null,
                richiesta.tipoDestinatario(), richiesta.comuneCodice(),
                riservati ? richiesta.description() : null,
                richiesta.erogatoreId(), richiesta.accordo(),
                riservati ? richiesta.motivoAnnullamento() : null, richiesta.statoPrimaAnnullamento(), null);
    }

    private List<RichiestaSintesi> sintesi(List<RichiestaDiMisura> richieste) {
        Map<Long, String> nomiMisure = nomiMisure(richieste);
        return richieste.stream().map(r -> sintesi(r, nomiMisure)).toList();
    }

    /** Legge in blocco i nomi delle misure citate, invece di una lettura per ogni misura distinta. */
    private Map<Long, String> nomiMisure(List<RichiestaDiMisura> richieste) {
        Map<Long, String> nomi = new HashMap<>();
        catalogo.cercaMisure(richieste.stream().map(RichiestaDiMisura::misuraId).toList())
                .forEach((id, misura) -> nomi.put(id, misura.dati().nome()));
        return nomi;
    }

    /** Nome della misura di una sola pratica, con una lettura come per il dettaglio. */
    private Map<Long, String> nomeMisura(RichiestaDiMisura richiesta) {
        return catalogo.cercaMisura(richiesta.misuraId())
                .map(misura -> Map.of(richiesta.misuraId(), misura.dati().nome()))
                .orElseGet(Map::of);
    }

    private RichiestaSintesi sintesi(RichiestaDiMisura richiesta, Map<Long, String> nomiMisure) {
        String nomeMisura = nomiMisure.get(richiesta.misuraId());
        if (nomeMisura == null) {
            LOG.warn("Misura {} della richiesta {} non risolta dal catalogo", richiesta.misuraId(), richiesta.id());
            nomeMisura = MISURA_NON_DISPONIBILE;
        }
        return new RichiestaSintesi(richiesta.id(), richiesta.inviataIl(), richiesta.misuraId(),
                nomeMisura, richiesta.stato());
    }

    private static DatiInvio validaENormalizza(DatiInvio dati) {
        Map<String, String> errori = new LinkedHashMap<>();
        if (dati == null || dati.misuraId() <= 0) {
            errori.put("misuraId", ERRORE_MISURA);
        }
        if (dati == null || dati.tipoDestinatario() == null) {
            errori.put("tipoDestinatario", "Seleziona PERSONA o NUCLEO");
        }
        String comune = dati == null || dati.comuneCodice() == null ? "" : dati.comuneCodice().strip();
        if (comune.isEmpty() || comune.length() > 50
                || comune.codePoints().anyMatch(Character::isISOControl)) {
            errori.put("comuneCodice", "Seleziona un comune del catalogo");
        }
        String descrizione = dati == null || dati.description() == null ? null : dati.description().strip();
        if (descrizione != null && (descrizione.length() > 1000 || descrizione.codePoints()
                .anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'))) {
            errori.put("description", "Usa testo semplice, fino a 1000 caratteri, senza identificativi degli assistiti");
        }
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }
        return new DatiInvio(dati.misuraId(), dati.tipoDestinatario(), comune,
                descrizione == null || descrizione.isEmpty() ? null : descrizione);
    }
}
