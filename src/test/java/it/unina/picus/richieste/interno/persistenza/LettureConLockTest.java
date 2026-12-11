package it.unina.picus.richieste.interno.persistenza;

import org.junit.jupiter.api.Tag;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.richieste.api.AnnullamentoRevocaErogatoreApi;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * PERF-009: i comandi leggono la pratica una sola volta, con il lock, e rileggono sotto lock solo
 * le entità già presenti nel contesto di persistenza.
 */
@Tag("integrazione")
@SpringBootTest
@Import({PostgresqlDiProva.class, LettureConLockTest.Configurazione.class})
@DisplayName("PERF-009 · Letture con lock delle pratiche e della misura")
class LettureConLockTest {

    private static final Instant INVIO = Instant.parse("2026-11-10T09:00:00Z");

    @Autowired
    private RegistroSql registro;

    @Autowired
    private CoordinamentoRichiesteApi coordinamento;

    @Autowired
    private AnnullamentoRevocaErogatoreApi annullamento;

    @Autowired
    private InvioRichiesteApi invio;

    @Autowired
    private RichiestaRepository richieste;

    @Autowired
    private PlatformTransactionManager transazioni;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private IdentitaAutenticata banco;
    private UUID titolare;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        banco = new IdentitaAutenticata(dati.banco("Banco"), RuoloUtente.BANCO);
        titolare = dati.opt("OPT titolare", "napoli");
    }

    @Test
    @DisplayName("La presa in carico legge la pratica una volta, con il lock")
    void presaInCarico() {
        UUID id = dati.richiesta(titolare, m01, "napoli", "CREATA", INVIO);

        registro.azzera();
        coordinamento.prendiInCarico(banco, id);

        assertThat(registro.su("richieste")).hasSize(1).isEqualTo(registro.conLock("richieste"));
        assertThat(dati.stato(id)).isEqualTo("PRESA_IN_CARICO");
    }

    @Test
    @DisplayName("La revoca blocca le pratiche dell'erogatore senza una query per riga")
    void revocaErogatore() {
        UUID erogatore = dati.opt("OPT erogatrice", "napoli");
        List<UUID> assegnate = List.of(
                dati.appuntamento(titolare, m01, erogatore, INVIO.plusSeconds(86_400), "CONFERMATA"),
                dati.appuntamento(titolare, m01, erogatore, INVIO.plusSeconds(172_800), "CONFERMATA"),
                dati.appuntamento(titolare, m01, erogatore, INVIO.plusSeconds(259_200), "CONFERMATA"));

        registro.azzera();
        int annullate = new TransactionTemplate(transazioni)
                .execute(stato -> annullamento.annullaRichiestePerRevocaErogatore(erogatore));

        assertThat(annullate).isEqualTo(assegnate.size());
        assertThat(registro.su("richieste")).hasSize(1).isEqualTo(registro.conLock("richieste"));
        assegnate.forEach(id -> assertThat(dati.stato(id)).isEqualTo("ANNULLATA"));
    }

    @Test
    @DisplayName("Una pratica già letta nella transazione si rilegge sotto lock")
    void praticaGiaLetta() {
        UUID id = dati.richiesta(titolare, m01, "napoli", "CREATA", INVIO);
        var esterna = new TransactionTemplate(transazioni);
        var concorrente = new TransactionTemplate(transazioni);
        concorrente.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        var bloccata = esterna.execute(stato -> {
            assertThat(richieste.cercaPerId(id).orElseThrow().stato()).isEqualTo(StatoRichiesta.CREATA);
            concorrente.executeWithoutResult(nuova ->
                    jdbc.update("update richieste set stato = 'PRESA_IN_CARICO' where id = ?", id));
            registro.azzera();
            return richieste.cercaPerAggiornamento(id).orElseThrow();
        });

        assertThat(bloccata.stato()).isEqualTo(StatoRichiesta.PRESA_IN_CARICO);
        assertThat(registro.su("richieste")).hasSize(1).isEqualTo(registro.conLock("richieste"));
    }

    @Test
    @DisplayName("L'invio legge la misura una volta e la blocca con una sola query")
    void invioDellaRichiesta() {
        var opt = new IdentitaAutenticata(titolare, RuoloUtente.OPT);
        var modulo = new DatiInvio(m01, TipoDestinatario.PERSONA, "napoli", "Esigenza");

        registro.azzera();
        invio.invia(opt, modulo, UUID.randomUUID());

        assertThat(registro.su("catalogo_misure")).hasSize(2);
        assertThat(registro.conLock("catalogo_misure")).hasSize(1);
    }

    /** Registra le istruzioni SQL preparate da Hibernate, nell'ordine di esecuzione. */
    static final class RegistroSql implements StatementInspector {
        private static final Pattern LOCK = Pattern.compile("\\bfor (no key )?(update|share)\\b");

        private final List<String> istruzioni = new CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            istruzioni.add(sql.toLowerCase(Locale.ROOT));
            return sql;
        }

        void azzera() {
            istruzioni.clear();
        }

        /** {@return letture della tabella indicata, con o senza lock} */
        List<String> su(String tabella) {
            var daTabella = Pattern.compile("^select\\b.*\\bfrom " + tabella + "\\b(?!_)");
            return istruzioni.stream().filter(sql -> daTabella.matcher(sql).find()).toList();
        }

        /** {@return letture con lock della tabella indicata} */
        List<String> conLock(String tabella) {
            return su(tabella).stream().filter(sql -> LOCK.matcher(sql).find()).toList();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Configurazione {
        @Bean
        RegistroSql registroSql() {
            return new RegistroSql();
        }

        @Bean
        HibernatePropertiesCustomizer ispezioneSql(RegistroSql registro) {
            return proprieta -> proprieta.put(AvailableSettings.STATEMENT_INSPECTOR, registro);
        }
    }
}
