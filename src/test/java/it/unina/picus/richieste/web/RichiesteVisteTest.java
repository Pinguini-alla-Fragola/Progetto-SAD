package it.unina.picus.richieste.web;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.http.MediaType;

/**
 * Verifica le viste renderizzate con dati e permessi reali del backend. Ogni prova parte dal database
 * svuotato e annulla le proprie modifiche alla fine.
 *
 * <p>Ogni test gira in una transazione che finisce con un rollback, senza commit: i listener che partono dopo il commit
 * ({@code @TransactionalEventListener}: segnali SSE, inviti, avvisi email) qui non vengono mai eseguiti. Un effetto
 * che parte al commit si verifica in una classe senza {@code @Transactional}, che pulisce con
 * {@code DatiSintetici.svuota()}.</p>
 */
@IntegrazionePostgresql
@Transactional
class RichiesteVisteTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    UUID titolare;
    UUID estraneo;
    UUID richiesta;

    @BeforeEach
    void datiSintetici() {
        new DatiSintetici(jdbc).svuota();
        titolare = account();
        estraneo = account();
        jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, 'napoli')",
                titolare, "UI-" + titolare.toString().substring(0, 8));
        richiesta = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, description, inviata_il, stato, erogatore_id, erogatore_ambito)
                select ?, ?, id, 'napoli', 'NUCLEO', 'Esigenza <sintetica>', now(), 'IN_PROGRAMMAZIONE', ?, 'STESSO_COMUNE'
                from catalogo_misure where codice = 'M01'
                """, richiesta, titolare, account());
    }

    @Test
    void nuovaRichiestaHaMisureEComuniSelezionabili() throws Exception {
        mvc.perform(get("/richieste/nuova").with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Accoglienza e ascolto")))
                .andExpect(content().string(containsString("value=\"napoli\"")))
                .andExpect(content().string(matchesPattern("(?s).*<form[^>]*id=\"richiestaForm\"[^>]*method=\"post\"[^>]*>.*")))
                .andExpect(content().string(containsString("data-utente=\"" + titolare + "\"")))
                .andExpect(content().string(containsString("data-csrf-header=\"X-CSRF-TOKEN\"")))
                .andExpect(content().string(containsString("data-csrf-parametro=\"_csrf\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(matchesPattern("(?s).*<button[^>]*id=\"btnInvia\"[^>]*disabled[^>]*>.*")))
                .andExpect(content().string(not(containsString("data-form-anteprima"))));
    }

    @Test
    void tokenDelModuloRifiutatoDopoIlCambioDiSessione() throws Exception {
        jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, 'napoli')",
                estraneo, "UI-" + estraneo.toString().substring(0, 8));
        var paginaA = mvc.perform(get("/richieste/nuova").with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk()).andReturn().getRequest();
        var paginaB = mvc.perform(get("/richieste/nuova").with(user(estraneo.toString()).roles("OPT")))
                .andExpect(status().isOk()).andReturn().getRequest();
        var tokenA = (CsrfToken) paginaA.getAttribute(CsrfToken.class.getName());
        var misura = jdbc.queryForObject("select id from catalogo_misure where codice = 'M01'", Long.class);
        var dati = """
                {"misuraId":%d,"tipoDestinatario":"NUCLEO","comuneCodice":"napoli","description":"Esigenza <sintetica>"}
                """.formatted(misura);
        var riferimento = UUID.randomUUID();
        jdbc.update("update richieste set riferimento_invio = ? where id = ?", riferimento, richiesta);

        mvc.perform(post("/api/richieste").session((MockHttpSession) paginaA.getSession(false))
                .with(user(titolare.toString()).roles("OPT"))
                .header(tokenA.getHeaderName(), tokenA.getToken()).header("Idempotency-Key", riferimento.toString())
                .contentType(MediaType.APPLICATION_JSON).content(dati))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(richiesta.toString()));

        mvc.perform(post("/api/richieste").session((MockHttpSession) paginaB.getSession(false))
                .with(user(estraneo.toString()).roles("OPT"))
                .header(tokenA.getHeaderName(), tokenA.getToken()).header("Idempotency-Key", riferimento.toString())
                .contentType(MediaType.APPLICATION_JSON).content(dati)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from richieste where titolare_id = ?", Integer.class, estraneo))
                .isEqualTo(0);
    }

    @Test
    void dettaglioMostraDatiRealiSenzaCambiareStato() throws Exception {
        mvc.perform(get("/richieste/{id}", richiesta).with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Accoglienza e ascolto")))
                .andExpect(content().string(containsString("Nucleo familiare")))
                .andExpect(content().string(containsString("Esigenza &lt;sintetica&gt;")))
                .andExpect(content().string(containsString("In programmazione")));
        assertThat(jdbc.queryForObject("select stato from richieste where id = ?", String.class, richiesta))
                .isEqualTo("IN_PROGRAMMAZIONE");
    }

    @Test
    void ogniVistaMostraIlMenuDellaPropriaArea() throws Exception {
        for (String percorso : new String[] {"/richieste/nuova", "/richieste/" + richiesta}) {
            mvc.perform(get(percorso).with(user(titolare.toString()).roles("OPT")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("id=\"menu-apri\"")))
                    .andExpect(content().string(containsString("href=\"/opt/dashboard#offerta\"")))
                    .andExpect(content().string(not(containsString("/banco/dashboard#utenze"))));
        }
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        for (String percorso : new String[] {"/richieste/" + richiesta, "/banco/richieste/" + richiesta + "/contatti"}) {
            mvc.perform(get(percorso).with(user(estraneo.toString()).roles("BANCO")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("href=\"/banco/dashboard#utenze\"")))
                    .andExpect(content().string(not(containsString("/opt/dashboard#offerta"))));
        }
    }

    @Test
    void optEstraneaNonRiceveIlDettaglio() throws Exception {
        mvc.perform(get("/richieste/{id}", richiesta).with(user(estraneo.toString()).roles("OPT")))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("Esigenza"))));
    }

    @Test
    void codaBancoEsponeNomeOptEComuneSenzaModificareIlContrattoApplicativo() throws Exception {
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        mvc.perform(get("/banco/richieste/coda").accept(MediaType.APPLICATION_JSON)
                .with(user(estraneo.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].richiesta.id").value(richiesta.toString()))
                .andExpect(jsonPath("$.elementi[0].optRichiedente").value("OPT di prova"))
                .andExpect(jsonPath("$.elementi[0].comune").value("Napoli"))
                .andExpect(jsonPath("$.elementi[0].richiesta.etichettaStato").value("In programmazione"))
                .andExpect(jsonPath("$.elementi[0].richiesta.esito").value(false))
                .andExpect(jsonPath("$.elementi[0].azioni", contains("CONFERMA", "RIFIUTA", "ANNULLA")));
        mvc.perform(get("/banco/richieste/coda").accept(MediaType.APPLICATION_JSON)
                .with(user(titolare.toString()).roles("OPT"))).andExpect(status().isForbidden());
        mvc.perform(get("/banco/richieste/coda").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void dettaglioBancoIdentificaLaOptEDistingueRiepilogoBisognoECoordinamento() throws Exception {
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        mvc.perform(get("/richieste/{id}", richiesta).with(user(estraneo.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "<use href=\"/img/icons.svg#building\"></use></svg><span>OPT di prova</span>")))
                .andExpect(content().string(containsString("Bisogno e contesto")))
                .andExpect(content().string(containsString("data-copia=\"" + richiesta + "\"")));
    }

    @Test
    void testataDelBancoDiceDestinatarioETappaInCuiSiFermaLaRifiutata() throws Exception {
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        jdbc.update("update richieste set persone_nucleo = 4, stato = 'RIFIUTATA' where id = ?", richiesta);
        mvc.perform(get("/richieste/{id}", richiesta).with(user(estraneo.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<span>Nucleo familiare · 4 persone</span>")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<li class=\"persa\"><span>In programmazione</span><span class=\"sr-only\">, interrotta qui</span></li>"
                                + "\\s*<li class=\"chiusa\" aria-current=\"step\">Rifiutata</li>.*")));
    }

    @Test
    void rifiutataSenzaErogatoreSiFermaAllaPresaInCarico() throws Exception {
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        jdbc.update("update richieste set stato = 'RIFIUTATA', erogatore_id = null, erogatore_ambito = null where id = ?",
                richiesta);
        mvc.perform(get("/richieste/{id}", richiesta).with(user(estraneo.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "<li class=\"persa\"><span>Presa in carico</span><span class=\"sr-only\">, interrotta qui</span></li>")));
    }

    @Test
    void accordoRemotoMostraIlLinkSenzaCampiDelReferenteInPresenza() throws Exception {
        jdbc.update("update richieste set stato = 'CONFERMATA', erogatore_ambito = 'CENTRO_PICUS_A_DISTANZA', accordo_modalita = 'A_DISTANZA', accordo_data_ora = now(), accordo_link = 'https://example.test/incontro' where id = ?", richiesta);
        mvc.perform(get("/richieste/{id}", richiesta).with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("https://example.test/incontro")))
                .andExpect(content().string(not(containsString("Telefono del referente"))));
    }

    @Test
    void soloBancoInProgrammazionePuoCompilareAccordoERifiuto() throws Exception {
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        mvc.perform(get("/richieste/{id}", richiesta).with(user(estraneo.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"form-accordo\"")))
                .andExpect(content().string(containsString("id=\"menu-rifiuta\"")))
                .andExpect(content().string(containsString("errore-telefonoReferente")));
        mvc.perform(get("/richieste/{id}", richiesta).with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("id=\"form-accordo\""))))
                .andExpect(content().string(not(containsString("id=\"menu-rifiuta\""))));
    }

    @Test
    void accordoConfermatoEConsultabileMaNonModificabile() throws Exception {
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        jdbc.update("""
                update richieste set stato = 'CONFERMATA', accordo_modalita = 'IN_PRESENZA',
                accordo_data_ora = now(), accordo_luogo = 'Sede di prova', accordo_nome_referente = 'Nome',
                accordo_cognome_referente = 'Referente', accordo_telefono_referente = '+39 081 0000000' where id = ?
                """, richiesta);
        mvc.perform(get("/richieste/{id}", richiesta).with(user(estraneo.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sede di prova")))
                .andExpect(content().string(containsString("Nome Referente")))
                .andExpect(content().string(not(containsString("id=\"form-accordo\""))))
                .andExpect(content().string(not(containsString("id=\"menu-rifiuta\""))));
        var erogatore = jdbc.queryForObject("select erogatore_id from richieste where id = ?", UUID.class, richiesta);
        mvc.perform(get("/richieste/{id}", richiesta).with(user(erogatore.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sede di prova")))
                .andExpect(content().string(not(containsString("Esigenza"))))
                .andExpect(content().string(not(containsString("id=\"form-accordo\""))));
    }

    @Test
    void senzaSessioneSiTornaAlLoginENuovoInvioERiservatoAlleOpt() throws Exception {
        mvc.perform(get("/richieste/{id}", richiesta)).andExpect(status().is3xxRedirection());
        jdbc.update("update utenze_account set ruolo = 'BANCO' where id = ?", estraneo);
        mvc.perform(get("/richieste/nuova").with(user(estraneo.toString()).roles("BANCO")))
                .andExpect(status().isForbidden());
    }

    @Test
    void praticaInesistenteHaUnaPagina404MaLeApiConservanoLErroreJson() throws Exception {
        UUID assente = UUID.randomUUID();
        mvc.perform(get("/richieste/{id}", assente).accept(MediaType.TEXT_HTML)
                .with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("Pagina non trovata")));
        mvc.perform(get("/api/richieste/{id}", assente).accept(MediaType.APPLICATION_JSON)
                .with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.codice").value("NOT_FOUND"));
    }

    @Test
    void pagina404GestisceAncheGliErroriDiPercorso() throws Exception {
        mvc.perform(get("/error").accept(MediaType.TEXT_HTML)
                .requestAttr(jakarta.servlet.RequestDispatcher.ERROR_STATUS_CODE, 404)
                .with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Pagina non trovata")))
                .andExpect(content().string(containsString("action=\"/logout\"")))
                .andExpect(content().string(containsString("method=\"post\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    private UUID account() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into utenze_account (id, email, password_hash, nome, ruolo, stato) values (?, ?, 'non-usata', 'OPT di prova', 'OPT', 'ATTIVO')",
                id, id + "@example.test");
        return id;
    }
}
