package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

@Service
@Transactional
public class RegistrazioneOptService {

    private final AccountRepository accounts;
    private final ProfiloOptRepository profiliOpt;
    private final AttivazioneUtenzaService attivazioneService;
    private final RiferimentiCatalogo catalogo;

    RegistrazioneOptService(
            AccountRepository accounts,
            ProfiloOptRepository profiliOpt,
            AttivazioneUtenzaService attivazioneService,
            RiferimentiCatalogo catalogo) {
        this.accounts = Objects.requireNonNull(accounts);
        this.profiliOpt = Objects.requireNonNull(profiliOpt);
        this.attivazioneService = Objects.requireNonNull(attivazioneService);
        this.catalogo = Objects.requireNonNull(catalogo);
    }

    public record ComandoRegistrazioneOpt(
            String codiceStruttura,
            String nome,
            String comuneCodice,
            String email
    ) {}

    public record EsitoRegistrazioneOpt(
            UUID accountId,
            DatiInvioAttivazione datiInvio
    ) {}

    /**
     * Registra una nuova OPT in attesa di attivazione e prepara il link monouso.
     *
     * @param attore identità che chiede la registrazione, che deve essere il Banco
     * @param comando dati inseriti dal Banco
     * @return identificativo dell'account e dati per l'invio dopo il commit
     */
    public EsitoRegistrazioneOpt registraOpt(IdentitaAutenticata attore, ComandoRegistrazioneOpt comando) {
        RegoleAccessoUtenze.verificaBanco(attore);
        UUID accountId = creaAccount(conComuneCanonico(DatiOpt.valida(comando)),
                attore.accountId());
        return new EsitoRegistrazioneOpt(accountId, attivazioneService.rigeneraTokenPerAccount(accountId, RuoloUtente.OPT));
    }

    /**
     * Sostituisce il comune indicato con il suo codice nel catalogo, come per gli Operatori: un comune che il
     * catalogo non conosce è un errore sul campo, non una violazione di chiave esterna.
     *
     * @param dati anagrafica già validata
     * @return anagrafica con il codice canonico del comune
     * @throws DatiOptNonValidiException se il comune non esiste
     */
    DatiOpt conComuneCanonico(DatiOpt dati) {
        String codice = dati.comuneCodice();
        String comune = catalogo.codiceComuneCanonico(codice)
                // I fogli di calcolo possono eliminare lo zero iniziale di un codice ISTAT.
                .or(() -> codice.matches("[0-9]{5}") ? catalogo.codiceComuneCanonico("0" + codice) : Optional.empty())
                .orElseThrow(() -> new DatiOptNonValidiException(
                        "comune", ConflittiAnagraficaOpt.COMUNE_NON_VALIDO));
        return new DatiOpt(dati.codiceStruttura(), dati.nome(), comune, dati.email());
    }

    /**
     * Crea account e profilo nella transazione del caso d'uso chiamante.
     *
     * @param dati anagrafica già validata
     * @param autore account del Banco che chiede la creazione
     * @return identificativo dell'account OPT in attesa di attivazione
     */
    UUID creaAccount(DatiOpt dati, UUID autore) {
        verificaDisponibili(dati);
        try {
            AccountJpa account = AccountJpa.inAttesaDiAttivazione(dati.email(), dati.nome(), RuoloUtente.OPT);
            account.registraAutore(autore);
            account = accounts.saveAndFlush(account);

            UUID accountId = account.getId();
            ProfiloOptJpa profilo = new ProfiloOptJpa(accountId, dati.codiceStruttura(), dati.comuneCodice());
            profiliOpt.saveAndFlush(profilo);

            return accountId;

        } catch (DataIntegrityViolationException ex) {
            throw ConflittiAnagraficaOpt.classifica(ex);
        }
    }

    /**
     * Controlla che email e codice struttura di una nuova OPT siano liberi, senza scrivere nulla.
     *
     * @param dati anagrafica già validata
     * @throws DatiOptNonValidiException se uno dei due appartiene già a un account
     */
    void verificaDisponibili(DatiOpt dati) {
        if (accounts.existsByEmailIgnoreCase(dati.email())) {
            throw new DatiOptNonValidiException("email", ConflittiAnagraficaOpt.EMAIL_GIA_USATA);
        }
        if (profiliOpt.existsByCodiceStrutturaIgnoreCase(dati.codiceStruttura())) {
            throw new DatiOptNonValidiException("codiceStruttura", ConflittiAnagraficaOpt.CODICE_STRUTTURA_GIA_USATO);
        }
    }

    /** Anagrafica normalizzata secondo le regole condivise delle OPT. */
    record DatiOpt(String codiceStruttura, String nome, String comuneCodice, String email) {

        /**
         * Applica le regole condivise della registrazione manuale e dell'importazione, nell'ordine del modulo.
         *
         * @param comando anagrafica di ingresso
         * @return anagrafica normalizzata
         * @throws DatiOptNonValidiException per il primo campo non valido
         */
        static DatiOpt valida(ComandoRegistrazioneOpt comando) {
            Objects.requireNonNull(comando, "comando obbligatorio");
            return new DatiOpt(ValidazioneAnagraficaOpt.codiceStruttura(comando.codiceStruttura()),
                    ValidazioneAnagraficaOpt.nome(comando.nome()),
                    ValidazioneAnagraficaOpt.comune(comando.comuneCodice()),
                    ValidazioneAnagraficaOpt.email(comando.email()));
        }
    }
}
