package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ContatoreQuery;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Le letture in blocco usate dagli avvisi applicano a ogni elemento le stesse regole di accesso della lettura
 * singola e non fanno una query per elemento.
 *
 * <p>Ogni test gira in una transazione che finisce con un rollback, senza commit: i listener che partono dopo il commit
 * ({@code @TransactionalEventListener}: segnali SSE, inviti, avvisi email) qui non vengono mai eseguiti. Un effetto
 * che parte al commit si verifica in una classe senza {@code @Transactional}, che pulisce con
 * {@code DatiSintetici.svuota()}.</p>
 */
@IntegrazionePostgresql
@Transactional
class ConsultazioneInBloccoTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory entityManagerFactory;

    UUID titolare;
    UUID altraOpt;
    UUID erogatore;

    @BeforeEach
    void dati() {
        ContatoreQuery.accendi(entityManagerFactory);
        titolare = opt("OPT titolare");
        altraOpt = opt("Altra OPT");
        erogatore = opt("OPT erogatrice");
    }

    @AfterEach
    void spegniStatistiche() {
        ContatoreQuery.spegni(entityManagerFactory);
    }

    @Test
    void richiesteInBloccoOmettonoQuelleDiAltreOpt() throws Exception {
        UUID mia = richiesta(titolare);
        UUID altrui = richiesta(altraOpt);
        mvc.perform(get("/api/richieste").param("ids", mia + "," + altrui).accept(MediaType.APPLICATION_JSON)
                        .with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].richiesta.id").value(mia.toString()))
                .andExpect(jsonPath("$[0].richiesta.nomeMisura").isNotEmpty());
    }

    @Test
    void richiesteInBloccoConNumeroDiQueryCostante() throws Exception {
        var contatore = new ContatoreQuery(entityManagerFactory);
        List<UUID> poche = new ArrayList<>(List.of(richiesta(titolare)));
        leggiRichieste(poche);
        long conUna = contatore.conta(() -> leggiRichieste(poche));
        List<UUID> molte = new ArrayList<>(poche);
        for (int i = 0; i < 10; i++) {
            molte.add(richiesta(titolare));
        }
        long conUndici = contatore.conta(() -> leggiRichieste(molte));
        assertThat(conUndici).as("la lettura in blocco non deve fare una query per richiesta").isEqualTo(conUna);
    }

    @Test
    void contattiInBloccoOmettonoQuelliDiAltriErogatori() throws Exception {
        // Una pratica ha al più un contatto in attesa (V11): ogni contatto ha la sua pratica.
        UUID mio = contatto(richiesta(titolare), erogatore);
        UUID altrui = contatto(richiesta(titolare), altraOpt);
        mvc.perform(get("/api/contatti-disponibilita").param("ids", mio + "," + altrui)
                        .accept(MediaType.APPLICATION_JSON).with(user(erogatore.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].contatto.id").value(mio.toString()))
                .andExpect(jsonPath("$[*].contatto.id", not(hasItem(altrui.toString()))));
        mvc.perform(get("/api/contatti-disponibilita").param("ids", mio.toString())
                        .accept(MediaType.APPLICATION_JSON).with(user(titolare.toString()).roles("BANCO")))
                .andExpect(status().isForbidden());
    }

    @Test
    void misureInBloccoOmettonoGliIdentificativiSconosciuti() throws Exception {
        Long m01 = jdbc.queryForObject("select id from catalogo_misure where codice = 'M01'", Long.class);
        mvc.perform(get("/api/catalogo/misure").param("ids", m01 + ",987654")
                        .accept(MediaType.APPLICATION_JSON).with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(m01));
    }

    private void leggiRichieste(List<UUID> ids) throws Exception {
        mvc.perform(get("/api/richieste").param("ids", String.join(",", ids.stream().map(UUID::toString).toList()))
                        .accept(MediaType.APPLICATION_JSON).with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(ids.size()));
    }

    private UUID opt(String nome) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into utenze_account (id, email, password_hash, nome, ruolo, stato) values (?, ?, 'non-usata', ?, 'OPT', 'ATTIVO')",
                id, id + "@example.test", nome);
        jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, 'napoli')",
                id, "B-" + id.toString().substring(0, 8));
        return id;
    }

    private UUID richiesta(UUID opt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, description, inviata_il,
                    stato, erogatore_id, erogatore_ambito)
                select ?, ?, id, 'napoli', 'NUCLEO', 'Esigenza', now(), 'IN_PROGRAMMAZIONE', ?, 'STESSO_COMUNE'
                from catalogo_misure where codice = 'M01'
                """, id, opt, erogatore);
        return id;
    }

    private UUID contatto(UUID richiesta, UUID destinatario) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste_contatti_disponibilita (id, richiesta_id, erogatore_id, ambito, nome_misura, inviato_il)
                values (?, ?, ?, 'STESSO_COMUNE', 'Misura', now())
                """, id, richiesta, destinatario);
        return id;
    }
}
