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
import it.unina.picus.richieste.interno.dominio.ImprontaDescrizione;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.ValidazioneInvio;
import it.unina.picus.utenze.api.IdentitaAutenticata;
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
        return registra(attore, ValidazioneInvio.normalizza(dati), null, riferimentoInvio);
    }

    /**
     * Registra un invio i cui dati hanno già superato {@link ValidazioneInvio}, come {@link #invia}. La descrizione
     * può essere quella oscurata da {@link InvioConOscuramento}, che con i segnaposto può superare la lunghezza
     * ammessa per il testo scritto dalla OPT: per questo non viene validata di nuovo.
     *
     * <p>Con l'impronta, un ritento con lo stesso riferimento è lo stesso invio solo se la descrizione originale è la
     * stessa, anche quando i testi oscurati coincidono. Il riferimento resta preso in modo condiviso fino al termine
     * della transazione: i ritenti concorrenti procedono come senza oscuramento, mentre un rifiuto certo
     * ({@link #rifiutaInvio}) aspetta la fine della registrazione.</p>
     *
     * @param attore identità verificata della OPT richiedente
     * @param validati dati normalizzati da {@link ValidazioneInvio#normalizza}
     * @param impronta impronta della descrizione scritta dalla OPT, oppure {@code null} senza riferimento, senza
     *                 descrizione o per un invio che non passa da {@link InvioConOscuramento}
     * @param riferimentoInvio chiave opzionale di idempotenza
     * @return sintesi della richiesta registrata o recuperata
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è una OPT autorizzata
     * @throws DatiRichiestaNonValidiException se la misura non è attiva o il comune non è in catalogo
     * @throws ConflittoRichiestaException se la chiave di idempotenza è già associata a dati diversi
     * @throws RichiestaNonRegistrataException se il riferimento è stato chiuso da un rifiuto certo
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RichiestaSintesi registra(IdentitaAutenticata attore, DatiInvio validati, ImprontaDescrizione impronta,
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
            return confermaInvio(precedente.get(), normalizzati, impronta);
        }

        Map<String, String> errori = new LinkedHashMap<>();
        if (catalogo.cercaMisura(normalizzati.misuraId()).filter(Misura::attiva).isEmpty()) {
            var ritento = recuperaRitentoConcorrente(attore.accountId(), riferimentoInvio, normalizzati, impronta);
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
            return recuperaRitentoConcorrente(attore.accountId(), riferimentoInvio, normalizzati, impronta)
                    .orElseThrow(() -> new DatiRichiestaNonValidiException(
                            Map.of("misuraId", ValidazioneInvio.ERRORE_MISURA)));
        }

        var nuova = RichiestaDiMisura.inviata(attore.accountId(), normalizzati, clock.instant(), riferimentoInvio);
        var registrata = impronta == null ? repository.registra(nuova) : repository.registra(nuova, impronta);
        return confermaInvio(registrata, normalizzati, impronta);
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
            UUID accountId, UUID riferimentoInvio, DatiInvio normalizzati, ImprontaDescrizione impronta) {
        if (riferimentoInvio == null) {
            return Optional.empty();
        }
        // Un invio concorrente può avere concluso prima della disattivazione o del lock.
        return repository.cercaPerInvio(accountId, riferimentoInvio)
                .map(concorrente -> confermaInvio(concorrente, normalizzati, impronta));
    }

    private RichiestaSintesi confermaInvio(RichiestaDiMisura richiesta, DatiInvio dati, ImprontaDescrizione impronta) {
        if (!stessoInvio(richiesta, dati, impronta)) {
            throw new ConflittoRichiestaException("Il riferimento di invio è già associato a dati diversi");
        }
        return proiezioni.sintesi(richiesta);
    }

    /**
     * Dopo l'oscuramento la descrizione si confronta con l'impronta dell'originale, non con il testo salvato. Una
     * richiesta registrata senza impronta, cioè prima della V50 o senza oscuramento, si confronta ancora con il testo.
     */
    private boolean stessoInvio(RichiestaDiMisura richiesta, DatiInvio dati, ImprontaDescrizione impronta) {
        if (impronta == null) {
            return richiesta.stessoInvio(dati);
        }
        return repository.cercaImprontaDescrizione(richiesta.id())
                .map(registrata -> richiesta.stessiDatiOltreLaDescrizione(dati) && registrata.equals(impronta))
                .orElseGet(() -> richiesta.stessoInvio(dati));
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
