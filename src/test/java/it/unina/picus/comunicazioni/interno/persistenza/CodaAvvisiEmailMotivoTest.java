package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.EsitoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.StatoAvvisoEmail;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/*
Motivo dell'avviso email nella coda: la prima email di una comunicazione è un INVIO, quella rimessa in coda dal
promemoria a chi non ha letto è un SOLLECITO. La prenotazione restituisce motivo, genere e data d'invio, che servono
all'email. Gli avvisi sono dovuti in un futuro lontano, così il lavoro di consegna dell'applicazione non li prende.
*/
@IntegrazionePostgresql
@DisplayName("Coda degli avvisi email: motivo, genere e data d'invio")
class CodaAvvisiEmailMotivoTest {

    private static final Instant INVIATA = Instant.parse("2026-12-03T23:30:00Z");
    private static final Instant FUTURO = Instant.parse("2100-01-01T08:00:00Z");
    private static final int MASSIMO = 3;

    @Autowired
    private CodaAvvisiEmailJdbc coda;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transazioni;

    private UUID banco;
    private UUID opt;

    @BeforeEach
    void prepara() {
        svuota();
        DatiSintetici dati = new DatiSintetici(jdbc);
        banco = dati.banco("Banco di prova");
        opt = dati.opt("OPT A", "napoli");
    }

    @AfterEach
    void svuota() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Il primo avviso è un invio e porta genere e data d'invio della comunicazione")
    void primoInvio() {
        UUID id = comunicazione(GenereComunicazione.PROMEMORIA);

        AvvisoPrenotato avviso = prenota();

        assertThat(avviso.comunicazioneId()).isEqualTo(id);
        assertThat(avviso.destinatarioId()).isEqualTo(opt);
        assertThat(avviso.motivo()).isEqualTo(MotivoAvvisoEmail.INVIO);
        assertThat(avviso.genere()).isEqualTo(GenereComunicazione.PROMEMORIA);
        assertThat(avviso.inviataIl()).isEqualTo(INVIATA);
        assertThat(avviso.tentativo()).isEqualTo(1);
    }

    @Test
    @DisplayName("Il promemoria a chi non ha letto rimette in coda l'avviso come sollecito")
    void sollecitoDopoInvio() {
        UUID id = comunicazione(GenereComunicazione.COMUNICAZIONE);
        chiudi(prenota(), StatoAvvisoEmail.INVIATO);

        assertThat(sollecita(id)).isEqualTo(1);

        AvvisoPrenotato avviso = prenota();
        assertThat(avviso.motivo()).isEqualTo(MotivoAvvisoEmail.SOLLECITO);
        assertThat(avviso.genere()).isEqualTo(GenereComunicazione.COMUNICAZIONE);
        assertThat(avviso.inviataIl()).isEqualTo(INVIATA);
    }

    @Test
    @DisplayName("Un promemoria dopo un primo invio non riuscito diventa un sollecito")
    void sollecitoDopoInvioNonRiuscito() {
        UUID id = comunicazione(GenereComunicazione.COMUNICAZIONE);
        chiudi(prenota(), StatoAvvisoEmail.NON_RIUSCITO);

        sollecita(id);

        assertThat(prenota().motivo()).isEqualTo(MotivoAvvisoEmail.SOLLECITO);
    }

    @Test
    @DisplayName("Ripetere gli avvisi non riusciti non cambia il motivo")
    void ripetizioneMantieneIlMotivo() {
        UUID id = comunicazione(GenereComunicazione.COMUNICAZIONE);
        chiudi(prenota(), StatoAvvisoEmail.INVIATO);
        sollecita(id);
        chiudi(prenota(), StatoAvvisoEmail.NON_RIUSCITO);

        assertThat(coda.rimettiInCoda(id, FUTURO)).isEqualTo(1);

        assertThat(prenota().motivo()).isEqualTo(MotivoAvvisoEmail.SOLLECITO);

        UUID altra = comunicazione(GenereComunicazione.COMUNICAZIONE);
        chiudi(prenota(), StatoAvvisoEmail.NON_RIUSCITO);
        coda.rimettiInCoda(altra, FUTURO);
        assertThat(prenota().motivo()).isEqualTo(MotivoAvvisoEmail.INVIO);
    }

    @Test
    @DisplayName("Un avviso ancora in coda resta un invio: la prima email non è ancora partita")
    void inCodaRestaInvio() {
        UUID id = comunicazione(GenereComunicazione.COMUNICAZIONE);

        assertThat(sollecita(id)).isZero();

        assertThat(prenota().motivo()).isEqualTo(MotivoAvvisoEmail.INVIO);
    }

    @Test
    @DisplayName("I tentativi tecnici e la ripetizione restano lo stesso invio, il sollecito è un invio nuovo (#262)")
    void identificativoDellInvio() {
        UUID id = comunicazione(GenereComunicazione.COMUNICAZIONE);
        AvvisoPrenotato primo = prenota();
        assertThat(coda.registraEsito(primo, new EsitoAvvisoEmail(StatoAvvisoEmail.IN_CODA, FUTURO), FUTURO))
                .isTrue();
        AvvisoPrenotato secondoTentativo = prenota();
        chiudi(secondoTentativo, StatoAvvisoEmail.NON_RIUSCITO);
        coda.rimettiInCoda(id, FUTURO);
        AvvisoPrenotato ripetizione = prenota();
        chiudi(ripetizione, StatoAvvisoEmail.INVIATO);

        sollecita(id);
        AvvisoPrenotato sollecito = prenota();
        chiudi(sollecito, StatoAvvisoEmail.INVIATO);
        sollecita(id);
        AvvisoPrenotato altroSollecito = prenota();

        assertThat(secondoTentativo.tentativo()).isEqualTo(2);
        assertThat(List.of(secondoTentativo.invioId(), ripetizione.invioId())).containsOnly(primo.invioId());
        assertThat(Set.of(primo.invioId(), sollecito.invioId(), altroSollecito.invioId())).hasSize(3);
    }

    @Test
    @DisplayName("L'esito di una riserva sostituita o già chiusa non si registra")
    void esitoDiUnaRiservaNonPiuValida() {
        comunicazione(GenereComunicazione.COMUNICAZIONE);
        AvvisoPrenotato avviso = prenota();
        AvvisoPrenotato altraRiserva = new AvvisoPrenotato(UUID.randomUUID(), avviso.comunicazioneId(),
                avviso.destinatarioId(), avviso.tentativo(), avviso.genere(), avviso.inviataIl(), avviso.motivo(),
                avviso.invioId(), avviso.campagnaId());
        EsitoAvvisoEmail inviato = EsitoAvvisoEmail.definitivo(StatoAvvisoEmail.INVIATO);

        assertThat(coda.registraEsito(altraRiserva, inviato, FUTURO)).as("riserva sostituita").isFalse();
        chiudi(avviso, StatoAvvisoEmail.INVIATO);
        assertThat(coda.registraEsito(avviso, inviato, FUTURO)).as("riserva già chiusa").isFalse();
    }

    private UUID comunicazione(GenereComunicazione genere) {
        UUID id = UUID.randomUUID();
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> {
            jdbc.update("""
                    insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il, genere)
                    values (?, ?, 'Ritiro', 'Testo', 'GRUPPO_OPT', ?, ?)
                    """, id, banco, OffsetDateTime.ofInstant(INVIATA, ZoneOffset.UTC), genere.name());
            jdbc.update("insert into comunicazioni_destinatari (comunicazione_id, destinatario_id) values (?, ?)", id,
                    opt);
            coda.accoda(id, Set.of(opt), FUTURO);
        });
        return id;
    }

    private AvvisoPrenotato prenota() {
        List<AvvisoPrenotato> riservati = coda.prenota(FUTURO, FUTURO.plus(Duration.ofMinutes(1)), MASSIMO, 1);
        assertThat(riservati).hasSize(1);
        return riservati.getFirst();
    }

    private void chiudi(AvvisoPrenotato avviso, StatoAvvisoEmail stato) {
        assertThat(coda.registraEsito(avviso, EsitoAvvisoEmail.definitivo(stato), FUTURO)).isTrue();
    }

    private int sollecita(UUID id) {
        Integer rimessi = new TransactionTemplate(transazioni)
                .execute(stato -> coda.rimettiInCodaNonConfermati(id, Set.of(opt), FUTURO));
        return rimessi == null ? 0 : rimessi;
    }
}
