package it.unina.picus.richieste.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ContatoreQuery;
import it.unina.picus.shared.PostgresqlDiProva;

/** La coda del Banco legge OPT, comuni e misure in blocco: le query non crescono con le righe. */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@Import(PostgresqlDiProva.class)
@Transactional
class CodaBancoQueryTest {
    private static final List<String> COMUNI = List.of("napoli", "portici", "pozzuoli");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory entityManagerFactory;

    @Test
    void numeroDiQueryCostanteAlCrescereDellaCoda() throws Exception {
        UUID banco = account("Banco di prova", "BANCO");
        var contatore = new ContatoreQuery(entityManagerFactory);

        inserisciRichieste(1);
        leggiCoda(banco, 1); // riscalda le cache del contesto, così si misurano solo le letture della coda
        long conUna = contatore.conta(() -> leggiCoda(banco, 1));
        inserisciRichieste(11);
        long conDodici = contatore.conta(() -> leggiCoda(banco, 12));

        assertEquals(conUna, conDodici, "la coda non deve fare una lettura per richiesta");
    }

    private void leggiCoda(UUID banco, int attese) throws Exception {
        mvc.perform(get("/banco/richieste/coda").accept(MediaType.APPLICATION_JSON)
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi.length()").value(attese))
                .andExpect(jsonPath("$.totale").value(attese))
                .andExpect(jsonPath("$.perStato.IN_PROGRAMMAZIONE").value(attese))
                .andExpect(jsonPath("$.elementi[0].optRichiedente").value("OPT 0"))
                .andExpect(jsonPath("$.elementi[0].comune").value("Napoli"));
    }

    private int progressivo;

    private void inserisciRichieste(int quante) {
        List<String> misure = jdbc.queryForList("select codice from catalogo_misure order by codice", String.class);
        for (int i = 0; i < quante; i++, progressivo++) {
            UUID titolare = account("OPT " + progressivo, "OPT");
            String comune = COMUNI.get(progressivo % COMUNI.size());
            jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, ?)",
                    titolare, "Q-" + titolare.toString().substring(0, 8), comune);
            jdbc.update("""
                    insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, description, inviata_il,
                        stato, erogatore_id, erogatore_ambito)
                    select ?, ?, id, ?, 'NUCLEO', 'Esigenza', timestamp with time zone '2026-01-01 00:00:00+00' + make_interval(secs => ?),
                        'IN_PROGRAMMAZIONE', ?, 'STESSO_COMUNE'
                    from catalogo_misure where codice = ?
                    """, UUID.randomUUID(), titolare, comune, progressivo, titolare, misure.get(progressivo % misure.size()));
        }
    }

    private UUID account(String nome, String ruolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into utenze_account (id, email, password_hash, nome, ruolo, stato) values (?, ?, 'non-usata', ?, ?, 'ATTIVO')",
                id, id + "@example.test", nome, ruolo);
        return id;
    }
}
