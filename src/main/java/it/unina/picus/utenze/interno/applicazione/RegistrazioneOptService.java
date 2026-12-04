package it.unina.picus.utenze.interno.applicazione;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;
import it.unina.picus.utenze.interno.dominio.CodiceFiscale;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

@Service
@Profile("!skeleton")
@Transactional
public class RegistrazioneOptService {

    static final int LUNGHEZZA_MAX_CODICE_STRUTTURA = 30;
    static final int LUNGHEZZA_MAX_NOME = 200;
    static final int LUNGHEZZA_MAX_COMUNE_CODICE = 50;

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
            String codiceFiscale,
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
        AccountJpa account = creaAccount(conComuneCanonico(valida(comando)));
        return new EsitoRegistrazioneOpt(account.getId(), attivazioneService.preparaTokenAttivazione(account));
    }

    /**
     * Applica le regole condivise della registrazione manuale e dell'importazione.
     *
     * @param comando anagrafica di ingresso
     * @return anagrafica normalizzata
     * @throws DatiOptNonValidiException se un campo è invalido
     */
    static DatiOpt valida(ComandoRegistrazioneOpt comando) {
        Objects.requireNonNull(comando, "comando obbligatorio");

        String codiceStruttura = validaTestoObbligatorio(
                comando.codiceStruttura(), "codiceStruttura",
                "Il codice struttura è obbligatorio.",
                LUNGHEZZA_MAX_CODICE_STRUTTURA,
                "Il codice struttura non può superare " + LUNGHEZZA_MAX_CODICE_STRUTTURA + " caratteri.",
                Locale.ROOT, true);

        String nome = validaTestoObbligatorio(
                comando.nome(), "nome",
                "Il nome della OPT è obbligatorio.",
                LUNGHEZZA_MAX_NOME,
                "Il nome della OPT non può superare " + LUNGHEZZA_MAX_NOME + " caratteri.",
                null, false);

        String comuneCodice = validaTestoObbligatorio(
                comando.comuneCodice(), "comuneCodice",
                "Il comune è obbligatorio.",
                LUNGHEZZA_MAX_COMUNE_CODICE,
                "Il codice del comune non può superare " + LUNGHEZZA_MAX_COMUNE_CODICE + " caratteri.",
                Locale.ROOT, false);

        String codiceFiscale = validaCodiceFiscale(comando.codiceFiscale());
        String email = validaEmail(comando.email());
        return new DatiOpt(codiceStruttura, nome, comuneCodice, codiceFiscale, email);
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
                        "comuneCodice", "Il comune selezionato non è valido."));
        return new DatiOpt(dati.codiceStruttura(), dati.nome(), comune, dati.codiceFiscale(), dati.email());
    }

    /**
     * Crea account e profilo nella transazione del caso d'uso chiamante.
     *
     * @param dati anagrafica già validata
     * @return account OPT in attesa di attivazione
     */
    AccountJpa creaAccount(DatiOpt dati) {
        if (accounts.existsByEmailIgnoreCase(dati.email())) {
            throw new DatiOptNonValidiException("email", "Esiste già un account associato a questa email.");
        }
        if (profiliOpt.existsByCodiceStrutturaIgnoreCase(dati.codiceStruttura())) {
            throw new DatiOptNonValidiException("codiceStruttura", "Esiste già una OPT registrata con questo codice struttura.");
        }

        try {
            AccountJpa account = AccountJpa.inAttesaDiAttivazione(dati.email(), dati.nome(), RuoloUtente.OPT);
            account = accounts.saveAndFlush(account);

            ProfiloOptJpa profilo = new ProfiloOptJpa(
                    account.getId(),
                    dati.codiceStruttura(),
                    dati.comuneCodice(),
                    dati.codiceFiscale()
            );
            profiliOpt.saveAndFlush(profilo);

            return account;

        } catch (DataIntegrityViolationException ex) {
            throw classificaViolazioneVincolo(ex);
        }
    }

    /** Converte i conflitti anagrafici prevedibili in scarti e propaga gli altri errori tecnici. */
    static DatiOptNonValidiException classificaViolazioneVincolo(DataIntegrityViolationException ex) {
        String nomeVincolo = estraiNomeVincolo(ex);
        if (nomeVincolo == null || nomeVincolo.isBlank()) {
            throw ex;
        }
        String vincoloLower = nomeVincolo.toLowerCase(Locale.ROOT);
        if (vincoloLower.contains("email")) {
            return new DatiOptNonValidiException("email", "Esiste già un account associato a questa email.");
        }
        if (vincoloLower.contains("codice_struttura")) {
            return new DatiOptNonValidiException("codiceStruttura", "Esiste già una OPT registrata con questo codice struttura.");
        }
        if (vincoloLower.contains("comune")) {
            return new DatiOptNonValidiException("comuneCodice", "Il comune selezionato non è valido.");
        }
        throw ex;
    }

    private static String estraiNomeVincolo(DataIntegrityViolationException ex) {
        Throwable corrente = ex;
        while (corrente != null) {
            if (corrente instanceof ConstraintViolationException cve) {
                return cve.getConstraintName();
            }
            corrente = corrente.getCause();
        }
        return null;
    }

    private static String validaTestoObbligatorio(
            String valore,
            String campo,
            String msgObbligatorio,
            int maxLunghezza,
            String msgLunghezza,
            Locale localeNormalizzazione,
            boolean maiuscolo) {
        if (valore == null || valore.isBlank()) {
            throw new DatiOptNonValidiException(campo, msgObbligatorio);
        }
        String normalizzato = valore.strip();
        if (localeNormalizzazione != null) {
            normalizzato = maiuscolo
                    ? normalizzato.toUpperCase(localeNormalizzazione)
                    : normalizzato.toLowerCase(localeNormalizzazione);
        }
        if (normalizzato.length() > maxLunghezza) {
            throw new DatiOptNonValidiException(campo, msgLunghezza);
        }
        return normalizzato;
    }

    private static String validaEmail(String emailRaw) {
        String normalizzata = UtenzeService.normalizzaEmail(emailRaw);
        if (!FormatoEmail.haFormatoBase(normalizzata)) {
            throw new DatiOptNonValidiException("email", "Inserisci un indirizzo email valido.");
        }
        try {
            InternetAddress addr = new InternetAddress(normalizzata, true);
            addr.validate();
            if (!normalizzata.equals(addr.getAddress())) {
                throw new DatiOptNonValidiException("email", "Inserisci un singolo indirizzo email valido.");
            }
        } catch (AddressException ex) {
            throw new DatiOptNonValidiException("email", "Inserisci un indirizzo email valido.");
        }
        return normalizzata;
    }

    private static String validaCodiceFiscale(String cfRaw) {
        if (cfRaw == null || cfRaw.isBlank()) {
            throw new DatiOptNonValidiException("codiceFiscale", "Il codice fiscale è obbligatorio.");
        }
        String cf = cfRaw.strip().toUpperCase(Locale.ROOT);
        if (!CodiceFiscale.validoPerOrganizzazione(cf)) {
            throw new DatiOptNonValidiException("codiceFiscale",
                    "Il codice fiscale non è valido: servono 16 caratteri o 11 cifre e il controllo finale corretto.");
        }
        return cf;
    }

    /** Anagrafica normalizzata secondo le regole condivise delle OPT. */
    record DatiOpt(String codiceStruttura, String nome, String comuneCodice, String codiceFiscale, String email) {
    }
}
