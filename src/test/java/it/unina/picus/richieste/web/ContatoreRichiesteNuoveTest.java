package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Il contatore della voce «Richieste» del Banco conta le richieste arrivate dopo l'ultima apertura della Coda di
 * ciascun account, non tutte quelle da prendere in carico: aprire la Coda lo azzera solo per chi l'ha aperta.
 */
@IntegrazionePostgresql
@DisplayName("Contatore delle richieste nuove del Banco: arrivi dall'ultima apertura della Coda")
class ContatoreRichiesteNuoveTest {

    private static final String NUOVE = "/api/richieste/coda/nuove";
    private static final String APERTURA = "/api/richieste/coda/apertura";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private RichiestaRepository repository;

    @Autowired
    private TransactionTemplate transazioni;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private long misura;
    private UUID opt;
    private UUID primoBanco;
    private SessioneDiProva bancoUno;
    private SessioneDiProva bancoDue;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        misura = dati.misura("M01");
        opt = dati.opt("OPT di prova", "napoli");
        primoBanco = dati.banco("Banco uno");
        bancoUno = accesso.accedi(primoBanco);
        bancoDue = accesso.accedi(dati.banco("Banco due"));
    }

    @Test
    @DisplayName("Senza aperture contano tutte le Creata; aprire la Coda azzera il contatore di quell'account")
    void aperturaAzzeraSoloPerChiApre() throws Exception {
        Instant oraFa = Instant.now().minus(1, ChronoUnit.HOURS);
        dati.richiesta(opt, misura, "napoli", "CREATA", oraFa);
        dati.richiesta(opt, misura, "napoli", "CREATA", oraFa.plusSeconds(60));
        dati.richiesta(opt, misura, "napoli", "PRESA_IN_CARICO", oraFa);

        bancoUno.get(NUOVE).andExpect(status().isOk()).andExpect(jsonPath("$.nuove").value(2));
        bancoUno.post(APERTURA, null).andExpect(status().isOk()).andExpect(jsonPath("$.nuove").value(0));

        bancoUno.get(NUOVE).andExpect(jsonPath("$.nuove").value(0));
        bancoDue.get(NUOVE).andExpect(jsonPath("$.nuove").value(2));
    }

    @Test
    @DisplayName("Dopo l'apertura contano solo gli arrivi successivi e ancora da prendere in carico")
    void contanoGliArriviDopoLApertura() throws Exception {
        dati.richiesta(opt, misura, "napoli", "CREATA", Instant.now().minus(1, ChronoUnit.HOURS));
        bancoUno.post(APERTURA, null).andExpect(status().isOk());
        Instant apertura = aperturaDi(primoBanco);

        dati.richiesta(opt, misura, "napoli", "CREATA", apertura.plusSeconds(1));
        UUID presa = dati.richiesta(opt, misura, "napoli", "CREATA", apertura.plusSeconds(2));
        bancoUno.get(NUOVE).andExpect(jsonPath("$.nuove").value(2));

        jdbc.update("update richieste set stato = 'PRESA_IN_CARICO' where id = ?", presa);
        bancoUno.get(NUOVE).andExpect(jsonPath("$.nuove").value(1));
    }

    @Test
    @DisplayName("Un'apertura più vecchia arrivata dopo non riporta indietro il contatore")
    void vinceLAperturaPiuRecente() throws Exception {
        bancoUno.post(APERTURA, null).andExpect(status().isOk());
        Instant apertura = aperturaDi(primoBanco);
        transazioni.executeWithoutResult(stato ->
                repository.registraAperturaCoda(primoBanco, apertura.minus(1, ChronoUnit.DAYS)));

        assertThat(aperturaDi(primoBanco)).isEqualTo(apertura);
    }

    @Test
    @DisplayName("Il contatore e la sua apertura sono solo del Banco")
    void soloIlBanco() throws Exception {
        SessioneDiProva laOpt = accesso.accedi(opt);

        laOpt.get(NUOVE).andExpect(status().isForbidden());
        laOpt.post(APERTURA, null).andExpect(status().isForbidden());
    }

    private Instant aperturaDi(UUID account) {
        return jdbc.queryForObject("select aperta_il from richieste_aperture_coda where account_id = ?",
                Timestamp.class, account).toInstant();
    }
}
