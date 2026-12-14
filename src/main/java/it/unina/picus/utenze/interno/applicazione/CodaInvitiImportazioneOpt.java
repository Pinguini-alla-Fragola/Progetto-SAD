package it.unina.picus.utenze.interno.applicazione;

import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;

/** Conserva gli inviti CSV in attesa e prepara il link prima della consegna. */
@Service
class CodaInvitiImportazioneOpt {

    private static final Duration DURATA_PRENOTAZIONE = Duration.ofMinutes(5);
    static final int MASSIMO_TENTATIVI = 5;

    private final JdbcClient jdbc;
    private final AccountRepository accounts;
    private final AttivazioneUtenzaService attivazione;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    CodaInvitiImportazioneOpt(JdbcClient jdbc, AccountRepository accounts, AttivazioneUtenzaService attivazione,
            ApplicationEventPublisher eventi, Clock clock) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.attivazione = attivazione;
        this.eventi = eventi;
        this.clock = clock;
    }

    /** Al commit l'invito parte subito ({@link InvitoOptAccodato}). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void accoda(UUID accountId) {
        // Tutti gli istanti della coda vengono dall'orologio dell'applicazione, mai da quello del database.
        jdbc.sql("insert into utenze_inviti_importazione_opt (account_id, disponibile_dal) values (?, ?)")
                .param(1, accountId).param(2, adesso(), Types.TIMESTAMP_WITH_TIMEZONE).update();
        eventi.publishEvent(new InvitoOptAccodato(accountId));
    }

    /**
     * Prenota il prossimo invito da consegnare. Le righe di account non più in attesa (attivati o revocati) si
     * tolgono e si passa alla successiva nello stesso giro. Dopo il commit il link è valido e, se la consegna si
     * interrompe, la riga torna disponibile; l'ultimo tentativo automatico toglie la riga, perché il Banco può
     * sempre reinviare l'invito con un nuovo link.
     *
     * @return invito da consegnare, vuoto solo se la coda non ha inviti disponibili
     */
    @Transactional
    public Optional<Consegna> prenota() {
        for (var invito = prossimo(); invito.isPresent(); invito = prossimo()) {
            var prenotato = invito.orElseThrow();
            var account = accounts.findByIdForUpdate(prenotato.accountId()).orElseThrow();
            if (!account.isInAttesaDiAttivazione()) {
                rimuovi(prenotato.accountId());
                continue;
            }
            var dati = attivazione.preparaTokenImportazioneOpt(account);
            int tentativo = prenotato.tentativi() + 1;
            if (tentativo == MASSIMO_TENTATIVI) {
                rimuovi(prenotato.accountId());
            } else {
                jdbc.sql("""
                        update utenze_inviti_importazione_opt
                           set tentativi = :tentativo, disponibile_dal = :disponibileDal where account_id = :accountId
                        """).param("tentativo", tentativo)
                        .param("disponibileDal", adesso().plus(DURATA_PRENOTAZIONE), Types.TIMESTAMP_WITH_TIMEZONE)
                        .param("accountId", prenotato.accountId()).update();
            }
            return Optional.of(new Consegna(prenotato.accountId(), tentativo, dati));
        }
        return Optional.empty();
    }

    private Optional<Invito> prossimo() {
        return jdbc.sql("""
                select account_id, tentativi from utenze_inviti_importazione_opt
                 where disponibile_dal <= ? and tentativi < ?
                 order by disponibile_dal, account_id
                 fetch first 1 row only for update skip locked
                """).param(1, adesso(), Types.TIMESTAMP_WITH_TIMEZONE).param(2, MASSIMO_TENTATIVI)
                .query((rs, numero) -> new Invito(rs.getObject("account_id", UUID.class),
                        rs.getInt("tentativi"))).optional();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void rimuovi(UUID accountId) {
        jdbc.sql("delete from utenze_inviti_importazione_opt where account_id = ?").param(accountId).update();
    }

    public void completa(Consegna consegna) {
        jdbc.sql("delete from utenze_inviti_importazione_opt where account_id = ? and tentativi = ?")
                .params(consegna.accountId(), consegna.tentativo()).update();
    }

    private OffsetDateTime adesso() {
        return OffsetDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

    private record Invito(UUID accountId, int tentativi) {
    }

    record Consegna(UUID accountId, int tentativo, DatiInvioAttivazione dati) {
    }
}
