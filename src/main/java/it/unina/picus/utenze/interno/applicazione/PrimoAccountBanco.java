package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;

/**
 * Crea il primo account Banco di un'installazione nuova, dove nessun altro può farlo: OPT e Operatori li registra
 * solo il Banco. Agisce all'avvio solo se {@code PICUS_BANCO_INIZIALE_EMAIL} è impostata e nel database non c'è
 * ancora nessun account Banco, in qualsiasi stato; dopo il primo avvio non fa più nulla e la variabile si può togliere.
 *
 * <p>Il Banco nasce in attesa di attivazione e riceve lo stesso link monouso di OPT e Operatori: sceglie la password
 * dalla pagina di attivazione, quindi nessuna password passa dalla configurazione. Se la posta non è configurata il
 * link non parte; dopo averla configurata il Banco ne chiede uno nuovo dalla pagina di attivazione.</p>
 *
 * <p>Un indirizzo non valido o già usato da un account di un altro ruolo è un errore di configurazione e ferma
 * l'avvio. Il log non riporta né l'indirizzo né il link.</p>
 *
 * <p>Riguarda solo lo stack di esercizio: con il profilo demo, che ha già il suo Banco di prova e può ereditare la
 * variabile dallo stesso {@code .env}, il componente non esiste.</p>
 *
 * <p>Più avvii sullo stesso database, anche contemporanei, creano al massimo un Banco: controllo e creazione avvengono
 * sotto un lock consultivo di PostgreSQL legato alla transazione, che il secondo avvio attende prima di cercare i
 * Banco esistenti.</p>
 */
@Component
@Profile("!skeleton & !demo")
class PrimoAccountBanco implements ApplicationRunner {

    static final String NOME = "Banco di coordinamento";

    /** Chiave del lock consultivo che serializza la creazione del primo Banco; nessun altro lock la usa. */
    static final long BLOCCO_PRIMO_BANCO = 20_261_204_001L;

    private static final Logger LOG = LoggerFactory.getLogger(PrimoAccountBanco.class);
    private static final String VARIABILE = "PICUS_BANCO_INIZIALE_EMAIL";

    private final AccountRepository accounts;
    private final AttivazioneUtenzaService attivazione;
    private final ConsegnaLinkAttivazione consegna;
    private final TransactionTemplate transazione;
    private final JdbcTemplate jdbc;
    private final String emailConfigurata;

    PrimoAccountBanco(AccountRepository accounts, AttivazioneUtenzaService attivazione,
            ConsegnaLinkAttivazione consegna, PlatformTransactionManager transazioni, JdbcTemplate jdbc,
            @Value("${picus.utenze.banco-iniziale.email:}") String emailConfigurata) {
        this.accounts = Objects.requireNonNull(accounts);
        this.attivazione = Objects.requireNonNull(attivazione);
        this.consegna = Objects.requireNonNull(consegna);
        this.transazione = new TransactionTemplate(transazioni);
        this.jdbc = Objects.requireNonNull(jdbc);
        this.emailConfigurata = emailConfigurata == null ? "" : emailConfigurata;
    }

    @Override
    public void run(ApplicationArguments argomenti) {
        if (!emailConfigurata.isBlank()) {
            inizializza(emailConfigurata);
        }
    }

    /**
     * Crea il primo Banco e gli consegna il link di attivazione, dopo il commit.
     *
     * @param email indirizzo indicato dall'installatore
     * @return {@code true} se ha creato l'account, {@code false} se un Banco esisteva già
     * @throws IllegalStateException se l'indirizzo non è valido o appartiene a un account di un altro ruolo
     */
    boolean inizializza(String email) {
        String indirizzo = UtenzeService.normalizzaEmail(email);
        if (indirizzo == null || !FormatoEmail.haFormatoBase(indirizzo)) {
            throw new IllegalStateException(VARIABILE + " non contiene un indirizzo email valido.");
        }
        Optional<DatiInvioAttivazione> link = transazione.execute(stato -> creaSeManca(indirizzo));
        if (link.isEmpty()) {
            LOG.info("Esiste già un account Banco: {} non crea nulla e si può togliere dalla configurazione.",
                    VARIABILE);
            return false;
        }
        switch (consegna.consegna(link.orElseThrow())) {
            case INVIATO -> LOG.info("Primo account Banco creato: il link di attivazione è stato inviato per email.");
            case SIMULATO -> LOG.warn("Primo account Banco creato, ma la posta non è configurata e il link non è "
                    + "partito: imposta PICUS_MAIL_HOST e chiedi un nuovo link dalla pagina di attivazione.");
            case NON_RIUSCITO -> LOG.warn("Primo account Banco creato, ma l'invio del link non è riuscito: controlla "
                    + "la posta e chiedi un nuovo link dalla pagina di attivazione.");
        }
        return true;
    }

    /** @return il link da consegnare, vuoto se un Banco esiste già */
    private Optional<DatiInvioAttivazione> creaSeManca(String email) {
        // rilasciato da PostgreSQL alla fine della transazione, con il commit o con il rollback
        jdbc.query("select pg_advisory_xact_lock(?)", risultato -> null, BLOCCO_PRIMO_BANCO);
        if (!accounts.findByRuolo(RuoloUtente.BANCO.name()).isEmpty()) {
            return Optional.empty();
        }
        if (accounts.existsByEmailIgnoreCase(email)) {
            throw new IllegalStateException(VARIABILE + " appartiene già a un account di un altro ruolo.");
        }
        AccountJpa banco = accounts.saveAndFlush(AccountJpa.inAttesaDiAttivazione(email, NOME, RuoloUtente.BANCO));
        return Optional.of(attivazione.preparaTokenAttivazione(banco));
    }
}
