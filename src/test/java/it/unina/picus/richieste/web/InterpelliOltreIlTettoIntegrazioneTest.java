package it.unina.picus.richieste.web;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * L'elenco degli avvisi ha un tetto di 500, ma una richiesta di disponibilità ancora in attesa di risposta non deve
 * uscirne: la dashboard dell'erogatore ricava da lì i contatti a cui rispondere. Lo scenario nasce dal flusso reale
 * (invio, presa in carico, interpello); i 500 contatti successivi, già chiusi, e le loro notifiche si inseriscono con
 * dati sintetici, registrati dopo la notifica dell'interpello in attesa.
 */
@IntegrazionePostgresql
@DisplayName("Interpelli in attesa più vecchi degli ultimi 500 avvisi")
class InterpelliOltreIlTettoIntegrazioneTest {

    private static final int TETTO = 500;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private SessioneDiProva erogatrice;
    private UUID richiestaId;
    private UUID contattoInAttesa;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);

        long misura = dati.misura("M01");
        UUID banco = dati.banco("Banco di prova");
        UUID titolare = dati.opt("OPT titolare", "napoli");
        UUID destinataria = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(destinataria, misura);
        SessioneDiProva comeBanco = accesso.accedi(banco);

        String creata = accesso.accedi(titolare).post("/api/richieste", "{\"misuraId\": " + misura
                        + ", \"tipoDestinatario\": \"PERSONA\", \"comuneCodice\": \"napoli\","
                        + " \"description\": \"Descrizione sintetica\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        richiestaId = UUID.fromString(JsonPath.read(creata, "$.id"));
        comeBanco.post("/api/richieste/{id}/presa-in-carico", null, richiestaId).andExpect(status().isOk());
        String contatto = comeBanco.post("/api/richieste/{id}/contatti",
                        "{\"erogatoreId\": \"" + destinataria + "\", \"ambito\": \"STESSO_COMUNE\"}", richiestaId)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        contattoInAttesa = UUID.fromString(JsonPath.read(contatto, "$.id"));

        chiusiDopo(contattoInAttesa, TETTO);
        erogatrice = accesso.accedi(destinataria);
    }

    @Test
    @DisplayName("L'interpello in attesa resta nella risposta, prima dei 500 avvisi più recenti")
    void interpelloInAttesaNellaRisposta() throws Exception {
        String filtro = "$[?(@.contattoId == '" + contattoInAttesa + "')]";
        erogatrice.get("/api/avvisi")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(TETTO + 1)))
                .andExpect(jsonPath(filtro, hasSize(1)))
                .andExpect(jsonPath("$[0].contattoId").value(contattoInAttesa.toString()))
                .andExpect(jsonPath("$[0].tipo").value("RICHIESTA_DISPONIBILITA"));
        erogatrice.get("/api/contatti-disponibilita/{id}", contattoInAttesa)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contatto.esito").value("IN_ATTESA"))
                .andExpect(jsonPath("$.rispondibile").value(true));
    }

    @Test
    @DisplayName("Dopo la risposta il contatto non è più in attesa e l'elenco torna ai soli 500 più recenti")
    void dopoLaRispostaRestaIlTetto() throws Exception {
        erogatrice.post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": false}", contattoInAttesa)
                .andExpect(status().isOk());

        erogatrice.get("/api/avvisi")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(TETTO)))
                .andExpect(jsonPath("$[?(@.contattoId == '" + contattoInAttesa + "')]", hasSize(0)));
    }

    /**
     * Contatti sintetici della stessa pratica per la stessa erogatrice, già chiusi, con la loro notifica registrata
     * dopo quella del contatto indicato: bastano a spingerla oltre il tetto dell'elenco.
     */
    private void chiusiDopo(UUID contatto, int quanti) {
        jdbc.update("""
                insert into richieste_contatti_disponibilita
                    (id, richiesta_id, erogatore_id, ambito, nome_misura, inviato_il, esito)
                select gen_random_uuid(), c.richiesta_id, c.erogatore_id, c.ambito, c.nome_misura,
                       a.registrato_il + n * interval '1 second', 'NON_DISPONIBILE'
                  from richieste_contatti_disponibilita c
                  join comunicazioni_avvisi_operativi a on a.contatto_id = c.id and a.tipo = 'RICHIESTA_DISPONIBILITA'
                  cross join generate_series(1, ?) n
                 where c.id = ?
                """, quanti, contatto);
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, contatto_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice)
                select gen_random_uuid(), c.richiesta_id, c.id, c.erogatore_id, 'RICHIESTA_DISPONIBILITA', c.inviato_il,
                       c.nome_misura, 'napoli'
                  from richieste_contatti_disponibilita c
                 where c.richiesta_id = ? and c.esito = 'NON_DISPONIBILE'
                """, richiestaId);
    }
}
