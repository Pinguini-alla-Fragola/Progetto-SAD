package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Impostazione del Banco su come si conferma la lettura delle comunicazioni ({@code /api/comunicazioni/lettura}),
 * con login reale e PostgreSQL: lettura, modifica dalla revisione letta, conflitto, corpi non validi e accessi. Lo
 * sblocco delle impostazioni lo verifica {@code SbloccoImpostazioniIntegrazioneTest}; qui la protezione è spenta.
 */
@IntegrazionePostgresql
@DisplayName("Impostazione della conferma di lettura: integrazione su HTTP e PostgreSQL")
class ImpostazioneLetturaIntegrazioneTest {

    private static final String LETTURA = "/api/comunicazioni/lettura";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private PlatformTransactionManager transazioni;

    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private UUID banco;
    private UUID opt;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        svuotaDati();
        DatiSintetici dati = new DatiSintetici(jdbc);
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        banco = dati.banco("Banco di prova");
        opt = dati.opt("OPT A", "napoli");
        operatore = dati.operatore("Operatore A", "INTERNO_BANCO", "napoli", false);
    }

    /** L'impostazione è un'unica riga condivisa con gli altri test: lo svuotamento la riporta a quella della V85. */
    @AfterEach
    void svuotaDati() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Per impostazione la lettura si conferma all'apertura; il Banco sceglie il pulsante dalla revisione"
            + " letta e ne resta l'autore")
    void leggeECambia() throws Exception {
        come(banco).get(LETTURA).andExpect(status().isOk())
                .andExpect(jsonPath("$.confermaAllApertura").value(true))
                .andExpect(jsonPath("$.versioneRecord").value(0))
                .andExpect(jsonPath("$.aggiornataIl").doesNotExist());

        come(banco).put(LETTURA, "{\"confermaAllApertura\": false, \"versioneRecord\": 0}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confermaAllApertura").value(false))
                .andExpect(jsonPath("$.versioneRecord").value(1))
                .andExpect(jsonPath("$.aggiornataIl").isString());

        assertThat(jdbc.queryForObject("select aggiornata_da from comunicazioni_impostazione_lettura", UUID.class))
                .isEqualTo(banco);
        come(banco).get(LETTURA).andExpect(jsonPath("$.confermaAllApertura").value(false))
                .andExpect(jsonPath("$.versioneRecord").value(1));
        assertThat(registrate()).isEqualTo(1);
    }

    @Test
    @DisplayName("Una modifica da una revisione superata dà 409 e lascia la scelta in vigore")
    void conflitto() throws Exception {
        come(banco).put(LETTURA, "{\"confermaAllApertura\": false, \"versioneRecord\": 0}").andExpect(status().isOk());

        come(banco).put(LETTURA, "{\"confermaAllApertura\": true, \"versioneRecord\": 0}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("CONFLICT"))
                .andExpect(jsonPath("$.messaggio").value("Impostazione della conferma di lettura modificata da un"
                        + " altro utente"));

        assertThat(jdbc.queryForObject("select conferma_all_apertura from comunicazioni_impostazione_lettura",
                Boolean.class)).isFalse();
    }

    @Test
    @DisplayName("Un corpo incompleto, di tipo sbagliato o con campi in più dà 400 sul campo e non cambia nulla")
    void corpiNonValidi() throws Exception {
        come(banco).put(LETTURA, "{\"versioneRecord\": 0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.confermaAllApertura").isString());
        come(banco).put(LETTURA, "{\"confermaAllApertura\": \"si\", \"versioneRecord\": 0}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.confermaAllApertura").isString());
        come(banco).put(LETTURA, "{\"confermaAllApertura\": true}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versioneRecord").isString());
        come(banco).put(LETTURA, "{\"confermaAllApertura\": true, \"versioneRecord\": -1}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.versioneRecord").isString());
        come(banco).put(LETTURA, "{\"confermaAllApertura\": true, \"versioneRecord\": 0, \"altro\": 1}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.lettura").isString());

        assertThat(jdbc.queryForObject("select versione_record from comunicazioni_impostazione_lettura", Long.class))
                .isZero();
    }

    @Test
    @DisplayName("OPT e operatori non leggono e non cambiano l'impostazione")
    void soloIlBanco() throws Exception {
        for (UUID account : new UUID[] {opt, operatore}) {
            come(account).get(LETTURA).andExpect(status().isForbidden());
            come(account).put(LETTURA, "{\"confermaAllApertura\": false, \"versioneRecord\": 0}")
                    .andExpect(status().isForbidden());
        }
        assertThat(jdbc.queryForObject("select conferma_all_apertura from comunicazioni_impostazione_lettura",
                Boolean.class)).isTrue();
    }

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    /** Modifiche riuscite dell'impostazione nel registro delle operazioni. */
    private int registrate() {
        return jdbc.queryForObject("""
                select count(*) from registro_operazioni
                where operazione = 'IMPOSTAZIONI_LETTURA' and esito = 'RIUSCITA'
                """, Integer.class);
    }
}
