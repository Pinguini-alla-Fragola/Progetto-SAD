package it.unina.picus.shared;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrazionePostgresql
class NuoveApiBackendIntegrazioneTest {
    private static final String CONTEGGIO = "/api/contatti-disponibilita/in-attesa/conteggio";
    private static final String CATEGORIE = "/api/monitoraggio/tracciati/TM-OP-01/versioni";
    private static final String CATEGORIE_OPT = "/api/monitoraggio/tracciati/TM-OPT-01/versioni";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private SessioneDiProva banco;
    private SessioneDiProva richiedente;
    private SessioneDiProva erogatore;
    private UUID idErogatore;
    private UUID idOperatore;
    private SessioneDiProva operatore;
    private long misura;

    @BeforeEach
    void preparaAttori() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        banco = accesso.accedi(dati.banco("Banco"));
        richiedente = accesso.accedi(dati.opt("OPT richiedente", "napoli"));
        idErogatore = dati.opt("OPT erogatrice", "napoli");
        erogatore = accesso.accedi(idErogatore);
        misura = dati.misura("M01");
        idOperatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false, misura);
        operatore = accesso.accedi(idOperatore);
    }

    @AfterEach
    void ripristinaDati() {
        jdbc.update("delete from monitoraggio_conteggi_scheda where scheda_id in "
                + "(select id from monitoraggio_schede_operatore where operatore_id = ?)", idOperatore);
        jdbc.update("delete from monitoraggio_schede_operatore where operatore_id = ?", idOperatore);
        jdbc.update("delete from monitoraggio_configurazioni_trimestre where anno = 2037");
        jdbc.update("delete from monitoraggio_versioni_categorie where descrizione like 'Categorie di prova%'");
        jdbc.update("delete from monitoraggio_categorie where codice = 'NUOVA_VOCE_OPT'");
        dati.svuota();
    }

    @Test
    void conteggioERitiroSonoRiservatiEIlRitiroChiudeIlContatto() throws Exception {
        UUID richiesta = nuovaRichiesta();
        UUID contatto = interpellaOperatore(richiesta);
        banco.get(CONTEGGIO).andExpect(status().isForbidden());
        richiedente.get(CONTEGGIO).andExpect(jsonPath("$.inAttesa").value(0));
        operatore.get(CONTEGGIO).andExpect(jsonPath("$.inAttesa").value(1));

        String ritiro = "/api/richieste/{id}/contatti/{contatto}/ritiro";
        erogatore.post(ritiro, "{}", richiesta, contatto).andExpect(status().isForbidden());
        banco.post(ritiro, """
                {"motivo":"Contatto senza risposta"}
                """, richiesta, contatto).andExpect(status().isOk()).andExpect(jsonPath("$.esito").value("RITIRATO"));
        operatore.get(CONTEGGIO).andExpect(jsonPath("$.inAttesa").value(0));
        banco.get("/api/richieste/{id}/candidati", richiesta)
                .andExpect(jsonPath("$[*].erogatore.accountId", not(hasItem(idOperatore.toString()))));

        String risposta = "/api/contatti-disponibilita/{contatto}/risposta";
        for (int tentativo = 0; tentativo < 2; tentativo++) {
            operatore.post(risposta, """
                    {"disponibile":true}
                    """, contatto).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.codice").value("CONTATTO_RITIRATO"));
        }
        operatore.get("/api/avvisi").andExpect(jsonPath("$[*].tipo", hasItem("CONTATTO_RITIRATO")))
                .andExpect(jsonPath("$[?(@.tipo == 'RISPOSTA_TARDIVA')]", hasSize(1)));
        banco.get("/api/richieste/{id}", richiesta)
                .andExpect(jsonPath("$.richiesta.stato").value("PRESA_IN_CARICO"));
    }

    @Test
    void propostaAccettataConfermataDalBancoCompareInArchivioENellePraticheAssegnate() throws Exception {
        UUID richiesta = nuovaRichiesta();
        UUID contatto = interpellaOperatore(richiesta);
        operatore.post("/api/contatti-disponibilita/{contatto}/risposta", """
                {"disponibile":true}
                """, contatto).andExpect(status().isOk());
        banco.post("/api/contatti-disponibilita/{contatto}/assegnazione", null, contatto)
                .andExpect(status().isOk());

        String proposte = "/api/richieste/{id}/proposte";
        String datiProposta = """
                {"modalita":"IN_PRESENZA","dataOra":"2030-01-02T10:00:00+01:00","luogo":"Sportello"}
                """;
        richiedente.get(proposte, richiesta).andExpect(status().isForbidden());
        operatore.post(proposte, datiProposta, richiesta).andExpect(status().isConflict());
        UUID proposta = id(banco.post(proposte, datiProposta, richiesta).andExpect(status().isCreated()));
        operatore.post(proposte + "/{proposta}/assenso", null, richiesta, proposta)
                .andExpect(status().isOk()).andExpect(jsonPath("$.stato").value("ACCETTATA"));
        banco.post("/api/richieste/{id}/conferma", """
                {"propostaId":"%s","nomeReferente":"Mario","cognomeReferente":"Rossi","telefonoReferente":"0815550123"}
                """.formatted(proposta), richiesta).andExpect(status().isOk())
                .andExpect(jsonPath("$.richiesta.stato").value("CONFERMATA"));

        operatore.get("/api/richieste/assegnate").andExpect(jsonPath("$[0].id").value(richiesta.toString()));
        erogatore.get("/api/richieste/assegnate").andExpect(jsonPath("$").isEmpty());
        erogatore.get("/api/richieste/archivio?pagina=non-valida").andExpect(status().isForbidden());
        banco.get("/api/richieste/archivio?testo=richiedente&esito=CONFERMATA&dimensione=1")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].richiesta.id").value(richiesta.toString()))
                .andExpect(jsonPath("$.elementi[0].dataEsito").isNotEmpty());
        banco.get("/api/richieste/archivio?testo=inesistente").andExpect(jsonPath("$.totale").value(0));
        operatore.get("/api/richieste/{id}", richiesta).andExpect(jsonPath("$.personeNucleo").isEmpty());
        richiedente.get("/api/richieste/{id}", richiesta).andExpect(jsonPath("$.personeNucleo").value(2));
    }

    @Test
    void referenteTitolareECambioEmailInvalidanoLaSessionePrecedente() throws Exception {
        banco.get("/api/opt/profilo").andExpect(status().isForbidden());
        erogatore.put("/api/opt/profilo/referente", """
                {"referente":"  Nome Referente  "}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.referente").value("Nome Referente"));
        String email = "aggiornata@example.test";
        banco.put("/api/utenze/account/{id}/email", """
                {"email":"%s"}
                """.formatted(email), idErogatore)
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email));
        erogatore.get("/api/opt/profilo").andExpect(status().isUnauthorized());
        accesso.accedi(idErogatore).get("/api/opt/profilo").andExpect(status().isOk())
                .andExpect(jsonPath("$.referente").value("Nome Referente"));
    }

    @Test
    void pubblicazioneCategoriePerTracciatoERevisioneOttimistica() throws Exception {
        String bozza = """
                {"etichetta":"Categorie di prova","voci":[{"nome":"Prima voce","descrizione":"Definizione"}]}
                """;
        operatore.post(CATEGORIE, "{}").andExpect(status().isForbidden());
        UUID bozzaId = id(banco.post(CATEGORIE, bozza).andExpect(status().isCreated())
                .andExpect(jsonPath("$.stato").value("BOZZA")));
        String modifica = """
                {"etichetta":"Categorie di prova aggiornate","versioneRecord":0,
                "voci":[{"nome":"Prima voce","descrizione":"Definizione aggiornata"}]}
                """;
        banco.put(CATEGORIE + "/{id}", modifica, bozzaId).andExpect(status().isOk())
                .andExpect(jsonPath("$.versioneRecord").value(1));
        banco.put(CATEGORIE + "/{id}", modifica, bozzaId).andExpect(status().isConflict());
        String periodo = """
                {"anno":2037,"trimestre":1}
                """;
        banco.post(CATEGORIE + "/{id}/pubblicazione", periodo, bozzaId).andExpect(status().isOk());
        banco.post(CATEGORIE + "/{id}/pubblicazione", periodo, bozzaId).andExpect(status().isConflict());
        banco.put(CATEGORIE + "/{id}", modifica, bozzaId).andExpect(status().isConflict());
        banco.get(CATEGORIE).andExpect(jsonPath("$[*].stato", hasItem("PUBBLICATA")));

        UUID versioneOpt = id(banco.post(CATEGORIE_OPT, """
                {"etichetta":"Categorie di prova OPT","voci":[{"nome":"Nuova voce OPT","descrizione":"Definizione"}]}
                """).andExpect(status().isCreated()));
        banco.post(CATEGORIE_OPT + "/{id}/pubblicazione", periodo, versioneOpt).andExpect(status().isOk());
        erogatore.get("/api/monitoraggio/categorie?anno=2037&trimestre=1")
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].codice").value("NUOVA_VOCE_OPT"));
        erogatore.get("/api/monitoraggio/categorie?anno=2037&trimestre=2").andExpect(status().isConflict());
    }

    @Test
    void rettificheEPromemoriaUsanoRuoliETipiDiInvio() throws Exception {
        erogatore.get("/api/monitoraggio/rettifiche/SCHEDE/stato").andExpect(status().isForbidden());
        operatore.get("/api/monitoraggio/rettifiche/SCHEDE/stato")
                .andExpect(status().isOk()).andExpect(jsonPath("$.consentite").value(false));
        banco.put("/api/monitoraggio/rettifiche/SCHEDE", """
                {"abilitate":true,"scadenza":"2037-02-03T00:00:00Z"}
                """).andExpect(status().isOk());
        operatore.get("/api/monitoraggio/rettifiche/SCHEDE/stato")
                .andExpect(status().isOk()).andExpect(jsonPath("$.consentite").value(true));

        erogatore.post("/api/monitoraggio/conteggi-opt", """
                {"anno":2026,"trimestre":2,"voci":[{"misuraId":%d,"voce":"MINORI","valore":0}]}
                """.formatted(misura)).andExpect(status().isNoContent());
        String promemoria = "/api/comunicazioni/promemoria";
        banco.get(promemoria + "/destinatari?datiRichiesti=CONTEGGI&anno=2026&trimestre=2&destinatariTipo=SENZA_CONTEGGI")
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nome").value("OPT richiedente"));
        banco.post(promemoria, """
                {"datiRichiesti":"CONTEGGI","anno":2026,"trimestre":2,"scadenza":"2027-01-31",
                 "destinatariTipo":"SENZA_CONTEGGI"}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.destinatari").value(1))
                .andExpect(jsonPath("$.tipo").value("PROMEMORIA_CONTEGGI"));
        banco.get("/api/comunicazioni/inviate?genere=promemoria").andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(1));
        banco.get("/api/comunicazioni/inviate?genere=comunicazioni").andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(0));
    }

    @Test
    void rettificaSostituisceIConteggiNelRiepilogo() throws Exception {
        String schede = "/api/monitoraggio/schede-operatore";
        String periodo = "?anno=2025&trimestre=3";
        String datiScheda = """
                {"ore":1,"costoOrarioLordo":1,"conteggi":{"minori":%d}}
                """;
        UUID scheda = id(operatore.post(schede + periodo, datiScheda.formatted(3))
                .andExpect(status().isCreated()));
        String rettifica = schede + "/{id}" + periodo;
        banco.put(rettifica, datiScheda.formatted(5), scheda).andExpect(status().isForbidden());
        operatore.put(rettifica, datiScheda.formatted(5), scheda).andExpect(status().isConflict());
        banco.put("/api/monitoraggio/rettifiche/SCHEDE", """
                {"abilitate":true}
                """).andExpect(status().isOk());
        operatore.put(rettifica, datiScheda.formatted(5), scheda).andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(2))
                .andExpect(jsonPath("$.rettificataIl").isNotEmpty());
        operatore.put(rettifica, datiScheda.formatted(5), scheda).andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(2));
        banco.get(schede + "/ricevute/riepilogo" + periodo).andExpect(status().isOk())
                .andExpect(jsonPath("$.conteggi.minori").value("5"));
    }

    private UUID nuovaRichiesta() throws Exception {
        UUID richiesta = id(richiedente.post("/api/richieste", """
                {"misuraId":%d,"tipoDestinatario":"NUCLEO","comuneCodice":"napoli","personeNucleo":2}
                """.formatted(misura)).andExpect(status().isCreated()));
        banco.post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());
        return richiesta;
    }

    private UUID interpellaOperatore(UUID richiesta) throws Exception {
        return id(banco.post("/api/richieste/{id}/contatti", """
                {"erogatoreId":"%s","ambito":"STESSO_COMUNE"}
                """.formatted(idOperatore), richiesta).andExpect(status().isCreated()));
    }

    private static UUID id(ResultActions risposta) throws Exception {
        return UUID.fromString(JsonPath.read(risposta.andReturn().getResponse().getContentAsString(), "$.id"));
    }
}
