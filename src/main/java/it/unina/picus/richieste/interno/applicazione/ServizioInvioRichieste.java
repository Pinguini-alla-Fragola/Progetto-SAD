package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.SelezioneMisureApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacyRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.ValidazioneInvio;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiestaNonRegistrataException;
import java.util.UUID;

/**
 * Registrazione idempotente dell'invio della #48, dopo l'oscuramento della descrizione. Il contratto
 * {@link it.unina.picus.richieste.api.InvioRichiesteApi} è servito solo da {@link InvioConOscuramento}, che controlla
 * accesso e forma dei dati con {@link ValidazioneInvio} e oscura i dati personali della descrizione prima di
 * {@link #registra}: la classe resta nel package perché nessun altro possa registrare una descrizione senza passare
 * dall'oscuramento. Elenchi e consultazioni sono in {@link ServizioConsultazioneRichieste}.
 */
@Service
class ServizioInvioRichieste {

    private final RichiestaRepository repository;
    private final ConsultazioneCatalogoApi catalogo;
    private final SelezioneMisureApi selezioneMisure;
    private final ProiezioniRichiesta proiezioni;
    private final SegnaliRichieste segnali;
    private final Clock clock;
    private final BooleanSupplier oscuramentoAttivoInScrittura;

    /**
     * Crea il caso d'uso di registrazione delle richieste.
     *
     * @param repository persistenza delle richieste
     * @param catalogo consultazione storica e attiva di misure e comuni
     * @param selezioneMisure verifica transazionale sotto lock condiviso della misura selezionata
     * @param proiezioni sintesi e dettagli mostrati, con i nomi delle misure
     * @param impostazioniPrivacy impostazione del Banco, ricontrollata prima di salvare una descrizione in chiaro
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param clock sorgente dell'istante di invio
     */
    @Autowired
    ServizioInvioRichieste(
            RichiestaRepository repository,
            ConsultazioneCatalogoApi catalogo,
            SelezioneMisureApi selezioneMisure,
            ProiezioniRichiesta proiezioni,
            ImpostazioniPrivacyRepository impostazioniPrivacy,
            SegnaliRichieste segnali,
            Clock clock) {
        this(repository, catalogo, selezioneMisure, proiezioni, segnali, clock,
                () -> impostazioniPrivacy.bloccaPerRegistrazione().oscuramentoAttivo());
    }

    /**
     * Crea il caso d'uso senza l'impostazione del Banco: una descrizione da salvare in chiaro passata a
     * {@link #registra} si considera sempre da oscurare.
     *
     * @param repository persistenza delle richieste
     * @param catalogo consultazione storica e attiva di misure e comuni
     * @param selezioneMisure verifica transazionale sotto lock condiviso della misura selezionata
     * @param proiezioni sintesi e dettagli mostrati, con i nomi delle misure
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param clock sorgente dell'istante di invio
     */
    ServizioInvioRichieste(
            RichiestaRepository repository,
            ConsultazioneCatalogoApi catalogo,
            SelezioneMisureApi selezioneMisure,
            ProiezioniRichiesta proiezioni,
            SegnaliRichieste segnali,
            Clock clock) {
        this(repository, catalogo, selezioneMisure, proiezioni, segnali, clock, () -> true);
    }

    private ServizioInvioRichieste(RichiestaRepository repository, ConsultazioneCatalogoApi catalogo,
            SelezioneMisureApi selezioneMisure, ProiezioniRichiesta proiezioni, SegnaliRichieste segnali, Clock clock,
            BooleanSupplier oscuramentoAttivoInScrittura) {
        this.repository = repository;
        this.catalogo = catalogo;
        this.selezioneMisure = selezioneMisure;
        this.proiezioni = proiezioni;
        this.segnali = segnali;
        this.clock = clock;
        this.oscuramentoAttivoInScrittura = oscuramentoAttivoInScrittura;
    }

    /**
     * Registra un invio i cui dati hanno già superato {@link ValidazioneInvio}. La descrizione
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
    RichiestaSintesi registra(IdentitaAutenticata attore, DatiInvio validati, DescrizioneScritta scritta,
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
        if (!registrata.id().equals(nuova.id())) {
            return confermaInvio(registrata, normalizzati, scritta);
        }
        segnali.pratica(registrata);
        return proiezioni.sintesi(registrata);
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
}
