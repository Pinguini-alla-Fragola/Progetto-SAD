package it.unina.picus.richieste.interno.persistenza;

import org.junit.jupiter.api.Tag;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlCondiviso;

/**
 * V35 (#67): gli erogatori revocati prima dell'aggiornamento, che hanno ancora pratiche In programmazione
 * o Confermate, entrano subito nella coda degli annullamenti, perché la revoca non si può ripetere.
 */
@Tag("integrazione")
@DisplayName("Migrazione V35 della coda degli annullamenti dopo la revoca su database PostgreSQL esistente")
class MigrazioneCodaAnnullamentiRevocaTest {

    private static final Instant INVIO = Instant.parse("2026-10-01T09:00:00Z");
    private static final Instant APPUNTAMENTO = Instant.parse("2026-12-15T09:00:00Z");

    @Test
    @DisplayName("da V34 entrano in coda solo gli erogatori revocati con pratiche ancora assegnate")
    void erogatoriRevocatiConPraticheAssegnate() {
        var database = PostgresqlCondiviso.databaseAllaVersione("34");
        JdbcTemplate jdbc = database.jdbc();
        var dati = new DatiSintetici(jdbc);
        UUID titolare = dati.opt("OPT titolare", "napoli");
        long misura = dati.misura("M01");
        UUID revocatoInProgrammazione = dati.opt("OPT revocata con due pratiche in programmazione", "napoli");
        UUID revocatoConfermata = dati.opt("OPT revocata con un accordo confermato", "napoli");
        UUID revocatoAnnullata = dati.opt("OPT revocata con la pratica già annullata", "napoli");
        UUID attivo = dati.opt("OPT attiva con una pratica in programmazione", "napoli");
        inProgrammazione(jdbc, dati, titolare, misura, revocatoInProgrammazione);
        inProgrammazione(jdbc, dati, titolare, misura, revocatoInProgrammazione);
        dati.appuntamento(titolare, misura, revocatoConfermata, APPUNTAMENTO, "CONFERMATA");
        dati.appuntamento(titolare, misura, revocatoAnnullata, APPUNTAMENTO, "ANNULLATA");
        inProgrammazione(jdbc, dati, titolare, misura, attivo);
        for (UUID revocato : new UUID[] {revocatoInProgrammazione, revocatoConfermata, revocatoAnnullata}) {
            dati.impostaStatoAccount(revocato, "REVOCATO");
        }

        assertThat(database.flyway(null).migrate().success).isTrue();

        assertThat(jdbc.queryForList("select erogatore_id from richieste_annullamenti_revoca", UUID.class))
                .containsExactlyInAnyOrder(revocatoInProgrammazione, revocatoConfermata);
        assertThat(jdbc.queryForObject("""
                select count(*) from richieste_annullamenti_revoca
                 where tentativi = 0 and disponibile_dal <= current_timestamp
                """, Integer.class)).as("dovuti al primo passaggio della ripresa").isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from richieste where stato = 'ANNULLATA'", Integer.class))
                .as("la migrazione non annulla nulla da sola").isEqualTo(1);
    }

    private static UUID inProgrammazione(JdbcTemplate jdbc, DatiSintetici dati, UUID titolare, long misura,
            UUID erogatore) {
        UUID id = dati.richiesta(titolare, misura, "napoli", "PRESA_IN_CARICO", INVIO);
        jdbc.update("""
                update richieste set stato = 'IN_PROGRAMMAZIONE', erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE'
                 where id = ?
                """, erogatore, id);
        return id;
    }
}
