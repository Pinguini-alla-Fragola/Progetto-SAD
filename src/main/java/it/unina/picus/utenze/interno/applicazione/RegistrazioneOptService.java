package it.unina.picus.utenze.interno.applicazione;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;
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

    private static final Pattern PATTERN_CODICE_FISCALE =
            Pattern.compile("^(?:[A-Z]{6}[0-9]{2}[A-Z][0-9]{2}[A-Z][0-9]{3}[A-Z]|[0-9]{11})$");

    private static final Pattern PATTERN_EMAIL =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final AccountRepository accounts;
    private final ProfiloOptRepository profiliOpt;
    private final AttivazioneUtenzaService attivazioneService;
    private final ConclusioneReinvio conclusioneReinvio;
    private final RiferimentiCatalogo catalogo;

    RegistrazioneOptService(
            AccountRepository accounts,
            ProfiloOptRepository profiliOpt,
            AttivazioneUtenzaService attivazioneService,
            ConclusioneReinvio conclusioneReinvio, RiferimentiCatalogo catalogo) {
        this.accounts = Objects.requireNonNull(accounts);
        this.profiliOpt = Objects.requireNonNull(profiliOpt);
        this.attivazioneService = Objects.requireNonNull(attivazioneService);
        this.conclusioneReinvio = Objects.requireNonNull(conclusioneReinvio);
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
     * @param comando dati inseriti dal Banco
     * @return identificativo dell'account e dati per l'invio dopo il commit
     */
    public EsitoRegistrazioneOpt registraOpt(ComandoRegistrazioneOpt comando) {
        DatiOpt dati = valida(comando);
        if (!catalogo.comuneEsiste(dati.comuneCodice())) {
            throw new DatiOptNonValidiException("comuneCodice", "Seleziona un comune del catalogo.");
        }
        AccountJpa account = creaAccount(dati);
        return new EsitoRegistrazioneOpt(account.getId(), attivazioneService.preparaTokenAttivazione(account));
    }

    /**
     * Prepara un nuovo link per il reinvio del Banco, lasciando attivi i link precedenti.
     *
     * @param accountId identificativo dell'OPT in attesa
     * @return dati per l'invio dopo il commit
     */
    public DatiInvioAttivazione preparaReinvio(UUID accountId) {
        return attivazioneService.preparaReinvio(accountId, RuoloUtente.OPT);
    }

    /**
     * Registra l'esito dell'invio e rimuove l'invito CSV solo se la consegna è riuscita.
     *
     * @param accountId identificativo dell'OPT
     * @param dati link preparato per questo reinvio
     * @param riuscito consegna accettata dal server SMTP oppure completata in modalità simulata
     */
    public void concludeReinvio(UUID accountId, DatiInvioAttivazione dati, boolean riuscito) {
        conclusioneReinvio.concludi(accountId, dati, riuscito);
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

    static String validaEmail(String emailRaw) {
        String normalizzata = UtenzeService.normalizzaEmail(emailRaw);
        if (normalizzata == null || !PATTERN_EMAIL.matcher(normalizzata).matches()) {
            throw new DatiOptNonValidiException("email", "Inserisci un indirizzo email valido.");
        }
        if (normalizzata.length() > UtenzeService.LUNGHEZZA_MAX_EMAIL) {
            throw new DatiOptNonValidiException("email",
                    "L'indirizzo email non può superare " + UtenzeService.LUNGHEZZA_MAX_EMAIL + " caratteri.");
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
        if ("00000000000".equals(cf) || !PATTERN_CODICE_FISCALE.matcher(cf).matches()) {
            throw new DatiOptNonValidiException("codiceFiscale",
                    "Il codice fiscale non ha un formato valido (16 caratteri alfanumerici o 11 cifre).");
        }
        return cf;
    }

    /** Anagrafica normalizzata secondo le regole condivise delle OPT. */
    record DatiOpt(String codiceStruttura, String nome, String comuneCodice, String codiceFiscale, String email) {
    }
}
