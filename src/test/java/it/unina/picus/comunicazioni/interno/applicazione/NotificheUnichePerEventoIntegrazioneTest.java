package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Test di integrazione della #385 sull'unicità delle notifiche su PostgreSQL 17 (story #382, regola «una sola
 * notifica per evento e destinatario» e criterio 5).
 *
 * Le porte di scrittura delle notifiche si chiamano dentro una transazione, come fanno i comandi che producono
 * l'evento, e si ripetono per simulare un comando ritentato. Gli indici unici della migrazione V54 devono tenere una
 * sola notifica per pratica, tipo e destinatario per rifiuto e accordo, e una sola per trimestre e destinatario per le
 * schede complete, senza far fallire la transazione che ritenta. Fuori da una transazione le porte rifiutano la
 * scrittura: la notifica nasce solo insieme al comando che la produce.
 */
@IntegrazionePostgresql
@Tag("task-385")
@DisplayName("#385 Una sola notifica per evento e destinatario su PostgreSQL")
class NotificheUnichePerEventoIntegrazioneTest {

    @Autowired
    private AvvisiOperativiApi avvisi;
    @Autowired
    private NotificheMonitoraggioApi monitoraggio;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transazioni;

    private DatiSintetici dati;
    private TransactionTemplate inTransazione;
    private UUID banco;
    private UUID secondoBanco;
    private UUID titolare;
    private UUID erogatrice;
    private RiferimentoPratica pratica;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        inTransazione = new TransactionTemplate(transazioni);
        banco = dati.banco("Banco");
        secondoBanco = dati.banco("Secondo account del Banco");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        pratica = pratica();
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    /** Pratica sintetica della OPT titolare: la notifica deve riferirsi a una richiesta esistente. */
    private RiferimentoPratica pratica() {
        UUID richiesta = dati.richiesta(titolare, dati.misura("M01"), "napoli", "RIFIUTATA", Instant.now());
        return new RiferimentoPratica(richiesta, "Accoglienza e ascolto", "napoli");
    }

    private void inTransazione(Runnable comando) {
        inTransazione.executeWithoutResult(stato -> comando.run());
    }

    private List<String> notificheDi(UUID destinatario) {
        return jdbc.queryForList("""
                select tipo from comunicazioni_avvisi_operativi where destinatario_id = ? order by tipo
                """, String.class, destinatario);
    }

    @Test
    @DisplayName("Il rifiuto ritentato, nella stessa transazione o in un'altra, lascia una sola notifica alla OPT")
    void rifiutoRitentato() {
        inTransazione(() -> {
            avvisi.avvisaRifiuto(pratica, titolare);
            avvisi.avvisaRifiuto(pratica, titolare);
        });
        inTransazione(() -> avvisi.avvisaRifiuto(pratica, titolare));

        assertThat(notificheDi(titolare)).containsExactly("RICHIESTA_RIFIUTATA");
        assertThat(notificheDi(banco)).isEmpty();
    }

    @Test
    @DisplayName("L'accordo ritentato lascia una sola notifica alla OPT richiedente e una sola all'erogatore")
    void accordoRitentato() {
        inTransazione(() -> avvisi.avvisaAccordo(pratica, titolare, erogatrice));
        inTransazione(() -> avvisi.avvisaAccordo(pratica, titolare, erogatrice));

        assertThat(notificheDi(titolare)).containsExactly("ACCORDO_CONFERMATO");
        assertThat(notificheDi(erogatrice)).containsExactly("ACCORDO_CONFERMATO");
        assertThat(notificheDi(banco)).isEmpty();
    }

    @Test
    @DisplayName("Rifiuto e accordo sulla stessa pratica sono eventi diversi: una notifica ciascuno")
    void eventiDiversiSullaStessaPratica() {
        inTransazione(() -> {
            avvisi.avvisaAccordo(pratica, titolare, erogatrice);
            avvisi.avvisaRifiuto(pratica, titolare);
        });

        assertThat(notificheDi(titolare)).containsExactly("ACCORDO_CONFERMATO", "RICHIESTA_RIFIUTATA");
    }

    @Test
    @DisplayName("Lo stesso evento su due pratiche diverse produce due notifiche")
    void praticheDiverse() {
        RiferimentoPratica altra = pratica();

        inTransazione(() -> {
            avvisi.avvisaRifiuto(pratica, titolare);
            avvisi.avvisaRifiuto(altra, titolare);
        });

        assertThat(notificheDi(titolare)).containsExactly("RICHIESTA_RIFIUTATA", "RICHIESTA_RIFIUTATA");
    }

    @Test
    @DisplayName("Le schede complete notificate due volte per lo stesso trimestre: una sola notifica per account del Banco")
    void schedeCompleteRitentate() {
        inTransazione(() -> monitoraggio.notificaSchedeComplete(2026, 2));
        inTransazione(() -> monitoraggio.notificaSchedeComplete(2026, 2));

        assertThat(notificheDi(banco)).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");
        assertThat(notificheDi(secondoBanco)).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");
        assertThat(notificheDi(titolare)).isEmpty();
    }

    @Test
    @DisplayName("Trimestri diversi, o lo stesso trimestre di un altro anno, sono notifiche diverse")
    void trimestriDiversi() {
        inTransazione(() -> {
            monitoraggio.notificaSchedeComplete(2026, 2);
            monitoraggio.notificaSchedeComplete(2026, 3);
            monitoraggio.notificaSchedeComplete(2025, 2);
        });

        assertThat(notificheDi(banco)).hasSize(3);
    }

    @Test
    @DisplayName("Un account del Banco non più attivo non riceve le schede complete")
    void bancoNonAttivo() {
        dati.impostaStatoAccount(secondoBanco, "REVOCATO");

        inTransazione(() -> monitoraggio.notificaSchedeComplete(2026, 1));

        assertThat(notificheDi(banco)).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");
        assertThat(notificheDi(secondoBanco)).isEmpty();
    }

    @Test
    @DisplayName("Fuori dalla transazione di un comando le porte non scrivono nulla")
    void soloDentroUnaTransazione() {
        assertThatThrownBy(() -> avvisi.avvisaRifiuto(pratica, titolare))
            .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> monitoraggio.notificaSchedeComplete(2026, 2))
            .isInstanceOf(IllegalTransactionStateException.class);

        assertThat(notificheDi(titolare)).isEmpty();
        assertThat(notificheDi(banco)).isEmpty();
    }

    @Test
    @DisplayName("Se il comando fallisce dopo aver scritto la notifica, la notifica sparisce con lui")
    void annullataConIlComando() {
        assertThatThrownBy(() -> inTransazione(() -> {
            avvisi.avvisaRifiuto(pratica, titolare);
            throw new IllegalStateException("comando fallito dopo la notifica");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(notificheDi(titolare)).isEmpty();
    }
}
