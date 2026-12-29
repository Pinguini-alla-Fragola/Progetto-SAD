package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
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

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione;
import it.unina.picus.shared.ContatoreQuery;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import jakarta.persistence.EntityManagerFactory;

/** I destinatari di una comunicazione si scrivono tutti insieme e l'accesso ne cerca uno solo. */
@IntegrazionePostgresql
@DisplayName("Destinatari delle comunicazioni nell'archivio")
class DestinatariArchivioJpaTest {

    private static final Instant INVIO = Instant.parse("2026-12-08T10:00:00Z");

    @Autowired
    private ArchivioComunicazioni archivio;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transazioni;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private UUID banco;
    private UUID optA;
    private UUID optB;
    private UUID optC;

    @BeforeEach
    void prepara() {
        var dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco di prova");
        optA = dati.opt("OPT A", "napoli");
        optB = dati.opt("OPT B", "napoli");
        optC = dati.opt("OPT C", "napoli");
        ContatoreQuery.accendi(entityManagerFactory);
    }

    @AfterEach
    void pulisci() {
        ContatoreQuery.spegni(entityManagerFactory);
        new DatiSintetici(jdbc).svuota();
    }

    @Test
    @DisplayName("Tre destinatari si registrano con una sola istruzione, tutti da confermare")
    void unaSolaScrittura() throws Exception {
        UUID id = UUID.randomUUID();
        var contatore = new ContatoreQuery(entityManagerFactory);

        long istruzioni = contatore.conta(() -> registra(id, Set.of(optA, optB, optC)));

        assertThat(istruzioni).as("comunicazione e destinatari").isEqualTo(2);
        assertThat(jdbc.queryForList("""
                select destinatario_id from comunicazioni_destinatari
                 where comunicazione_id = ? and confermata_il is null and not confermata_all_apertura
                """, UUID.class, id)).containsExactlyInAnyOrder(optA, optB, optC);
    }

    @Test
    @DisplayName("Si trova solo l'account cercato, e solo se è un destinatario di quella comunicazione")
    void soloChiChiede() {
        UUID id = UUID.randomUUID();
        registra(id, Set.of(optA, optB));

        assertThat(archivio.destinatarioTra(id, optA)).containsExactly(optA);
        assertThat(archivio.destinatarioTra(id, optC)).isEmpty();
        assertThat(archivio.destinatarioTra(id, null)).isEmpty();
        assertThat(archivio.destinatarioTra(UUID.randomUUID(), optA)).isEmpty();
    }

    private void registra(UUID id, Set<UUID> destinatari) {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> archivio.registra(
                new NuovaComunicazione(id, banco, "Ritiro di dicembre", "Testo sintetico", TipoDestinatari.GRUPPO_OPT,
                        INVIO, destinatari, List.of(), GenereComunicazione.COMUNICAZIONE)));
    }
}
