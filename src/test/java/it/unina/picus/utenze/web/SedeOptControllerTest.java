package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.GeocodificatoreDiProva;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore;

@IntegrazionePostgresql
@Transactional
@DisplayName("Sede e foto delle OPT per la mappa degli erogatori")
class SedeOptControllerTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Geocodificatore geocodificatore;

    private DatiSintetici dati;
    private UUID banco;
    private UUID opt;
    private UUID altraOpt;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco sedi");
        opt = dati.opt("OPT con sede", "napoli");
        altraOpt = dati.opt("OPT senza sede", "napoli");
        operatore = dati.operatore("Operatore sedi", "INTERNO_BANCO", "napoli", false);
    }

    @Test
    @DisplayName("L'OPT salva via e civico: il server cerca l'indirizzo nel suo comune e ne conserva la posizione")
    void salvaSedeConCoordinate() throws Exception {
        mvc.perform(put("/api/opt/profilo/sede").with(user(opt.toString()).roles("OPT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"indirizzo\":\"  Via   Toledo 156 \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indirizzo").value(GeocodificatoreDiProva.INDIRIZZO_NOTO))
                .andExpect(jsonPath("$.latitudine").value(GeocodificatoreDiProva.PUNTO_NOTO.latitudine()))
                .andExpect(jsonPath("$.longitudine").value(GeocodificatoreDiProva.PUNTO_NOTO.longitudine()));

        assertThat(((GeocodificatoreDiProva) geocodificatore).ultimaRicerca()).isEqualTo("Via Toledo 156 | Napoli | Napoli");
        mvc.perform(get("/api/opt/profilo/sede").with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indirizzo").value(GeocodificatoreDiProva.INDIRIZZO_NOTO));
    }

    @Test
    @DisplayName("Un indirizzo che non si trova o senza civico resta da correggere e la sede non cambia")
    void indirizzoDaCorreggere() throws Exception {
        mvc.perform(put("/api/opt/profilo/sede").with(user(opt.toString()).roles("OPT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"indirizzo\":\"Via Inesistente 3\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.indirizzo").value(org.hamcrest.Matchers.containsString("Napoli")));
        mvc.perform(put("/api/opt/profilo/sede").with(user(opt.toString()).roles("OPT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"indirizzo\":\"Via Toledo\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.indirizzo").value("Aggiungi il numero civico"));
        mvc.perform(put("/api/opt/profilo/sede").with(user(opt.toString()).roles("OPT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"indirizzo\":\"Via <script> 1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.indirizzo").value("L'indirizzo contiene caratteri non ammessi"));

        assertThat(jdbc.queryForObject("select sede_indirizzo from utenze_profili_opt where account_id = ?", String.class, opt))
                .isNull();
    }

    @Test
    @DisplayName("Se il servizio di localizzazione non risponde l'OPT riceve 503 e può riprovare")
    void localizzazioneNonDisponibile() throws Exception {
        mvc.perform(put("/api/opt/profilo/sede").with(user(opt.toString()).roles("OPT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"indirizzo\":\"" + GeocodificatoreDiProva.INDIRIZZO_GUASTO + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.campi.indirizzo").exists());
    }

    @Test
    @DisplayName("Sede e foto sono riservate all'OPT stessa")
    void soloOpt() throws Exception {
        mvc.perform(get("/api/opt/profilo/sede").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/opt/profilo/sede").with(user(operatore.toString()).roles("OPERATORE")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"indirizzo\":\"Via Toledo 156\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("La foto si salva ricodificata e piccola, la leggono il Banco e l'OPT stessa, non le altre OPT")
    void fotoRicodificataEVisibilita() throws Exception {
        byte[] originale = png(900, 600, false);
        String risposta = mvc.perform(caricaFoto(new MockMultipartFile("foto", "logo.png", "image/png", originale)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fotoVersione").isNumber())
                .andReturn().getResponse().getContentAsString();
        long versione = JsonPath.parse(risposta).read("$.fotoVersione", Long.class);

        byte[] salvata = mvc.perform(get("/api/erogatori/opt/" + opt + "/foto").param("v", String.valueOf(versione))
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("immutable")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse().getContentAsByteArray();
        BufferedImage letta = ImageIO.read(new ByteArrayInputStream(salvata));
        assertThat(letta.getWidth()).isEqualTo(192);
        assertThat(letta.getHeight()).isEqualTo(192);

        mvc.perform(get("/api/erogatori/opt/" + opt + "/foto").with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-cache")));
        mvc.perform(get("/api/erogatori/opt/" + opt + "/foto").with(user(altraOpt.toString()).roles("OPT")))
                .andExpect(status().isForbidden());

        mvc.perform(delete("/api/opt/profilo/foto").with(user(opt.toString()).roles("OPT")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fotoVersione").doesNotExist());
        mvc.perform(get("/api/erogatori/opt/" + opt + "/foto").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Un file che non è un'immagine PNG o JPEG integra viene rifiutato")
    void fotoNonValida() throws Exception {
        mvc.perform(caricaFoto(new MockMultipartFile("foto", "finta.png", "image/png", "<svg onload=alert(1)>".getBytes())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.foto").value("Usa un'immagine PNG o JPEG"));
        byte[] troncata = java.util.Arrays.copyOf(png(300, 300, false), 60);
        mvc.perform(caricaFoto(new MockMultipartFile("foto", "rotta.png", "image/png", troncata)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.foto").exists());
    }

    @Test
    @DisplayName("Il Banco legge con una sola richiesta le posizioni delle OPT attive, senza le revocate")
    void posizioniPerLaMappa() throws Exception {
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = 'Via Toledo 156', sede_latitudine = 40.8413,
                    sede_longitudine = 14.2488 where account_id = ?
                """, opt);
        UUID revocata = dati.opt("OPT revocata", "napoli");
        dati.impostaStatoAccount(revocata, "REVOCATO");

        mvc.perform(get("/api/erogatori/opt/posizioni")
                        .param("id", opt.toString(), altraOpt.toString(), revocata.toString())
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.accountId == '" + opt + "')].latitudine").value(40.8413))
                .andExpect(jsonPath("$[?(@.accountId == '" + altraOpt + "')].latitudine").value(org.hamcrest.Matchers.contains((Object) null)));

        mvc.perform(get("/api/erogatori/opt/posizioni").param("id", opt.toString())
                        .with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Oltre dieci caricamenti della foto in cinque minuti l'OPT riceve 429, le altre OPT no")
    void caricamentiDellaFotoLimitatiPerAccount() throws Exception {
        byte[] immagine = png(64, 64, false);
        for (int i = 0; i < 10; i++) {
            mvc.perform(caricaFoto(new MockMultipartFile("foto", "logo.png", "image/png", immagine)))
                    .andExpect(status().isOk());
        }
        mvc.perform(caricaFoto(new MockMultipartFile("foto", "logo.png", "image/png", immagine)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.campi.foto").exists());
        mvc.perform(multipart(HttpMethod.PUT, "/api/opt/profilo/foto")
                        .file(new MockMultipartFile("foto", "logo.png", "image/png", immagine))
                        .with(user(altraOpt.toString()).roles("OPT")).with(csrf().asHeader()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Nel caricamento multipart il token CSRF vale solo nell'header, non come campo del modulo")
    void tokenCsrfDelMultipartSoloNellHeader() throws Exception {
        mvc.perform(multipart(HttpMethod.PUT, "/api/opt/profilo/foto")
                        .file(new MockMultipartFile("foto", "logo.png", "image/png", png(64, 64, false)))
                        .with(user(opt.toString()).roles("OPT")).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Oltre dieci salvataggi della sede in cinque minuti l'OPT riceve 429, le altre OPT no")
    void salvataggiDellaSedeLimitatiPerAccount() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(salvaSede(opt)).andExpect(status().isOk());
        }
        mvc.perform(salvaSede(opt))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.campi.indirizzo").exists());
        mvc.perform(salvaSede(altraOpt)).andExpect(status().isOk());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder salvaSede(UUID account) {
        return put("/api/opt/profilo/sede").with(user(account.toString()).roles("OPT")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"indirizzo\":\"" + GeocodificatoreDiProva.INDIRIZZO_NOTO + "\"}");
    }

    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder caricaFoto(MockMultipartFile file) {
        var richiesta = multipart(HttpMethod.PUT, "/api/opt/profilo/foto").file(file);
        richiesta.with(user(opt.toString()).roles("OPT")).with(csrf().asHeader());
        return richiesta;
    }

    static byte[] png(int larghezza, int altezza, boolean trasparente) throws IOException {
        var immagine = new BufferedImage(larghezza, altezza, trasparente ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < larghezza; x++) {
            for (int y = 0; y < altezza; y++) {
                immagine.setRGB(x, y, (trasparente && x < 10 ? 0 : 0xFF000000) | (x * 255 / larghezza) << 16 | (y * 255 / altezza) << 8);
            }
        }
        var uscita = new ByteArrayOutputStream();
        ImageIO.write(immagine, "png", uscita);
        return uscita.toByteArray();
    }
}
