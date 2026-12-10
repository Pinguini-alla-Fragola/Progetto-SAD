package it.unina.picus.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

@IntegrazionePostgresql
@DisplayName("Cache delle risorse statiche")
class RisorseStaticheCacheTest {

    /** Link a un modulo o a un foglio di stile con la versione nel percorso. */
    private static final Pattern VERSIONATO = Pattern.compile("\"/(js|css)/([0-9a-f]{10})/([^\"]+)\"");

    @Autowired MockMvc mvc;

    @Test
    @DisplayName("Le pagine linkano JS e CSS con la versione nel percorso, che resta in cache un anno senza riconvalida")
    void risorseVersionateInCacheUnAnno() throws Exception {
        String pagina = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        Set<String> versioni = new LinkedHashSet<>();
        Set<String> cartelle = new LinkedHashSet<>();
        Matcher link = VERSIONATO.matcher(pagina);
        while (link.find()) {
            cartelle.add(link.group(1));
            versioni.add(link.group(2));
            String percorso = "/" + link.group(1) + "/" + link.group(2) + "/" + link.group(3);
            var risposta = mvc.perform(get(percorso)).andExpect(status().isOk()).andReturn().getResponse();
            String cache = risposta.getHeader(HttpHeaders.CACHE_CONTROL);
            assertNotNull(cache, percorso);
            assertTrue(cache.contains("max-age=31536000") && cache.contains("immutable") && cache.contains("public"),
                    percorso + ": " + cache);
        }
        assertEquals(Set.of("js", "css"), cartelle, "la pagina di accesso carica moduli e fogli di stile versionati");
        assertEquals(1, versioni.size(), "una sola versione per tutte le risorse: " + versioni);
        assertFalse(pagina.contains("\"/js/pagina-login.js\""), "nessun link senza versione");
    }

    @Test
    @DisplayName("Un modulo con la versione di un rilascio precedente non c'è più: la pagina si ricarica con i nuovi")
    void moduloDiUnaVersionePrecedenteAssente() throws Exception {
        mvc.perform(get("/js/0000000000/area-client.js")).andExpect(status().isNotFound());
        mvc.perform(get("/js/0000000000/ricarica-versione.js")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Un foglio di stile di un rilascio precedente arriva aggiornato, ma si riconvalida")
    void foglioDiUnaVersionePrecedenteServitoSenzaCacheLunga() throws Exception {
        String cache = mvc.perform(get("/css/0000000000/picus.css")).andExpect(status().isOk()).andReturn()
                .getResponse().getHeader(HttpHeaders.CACHE_CONTROL);
        assertNotNull(cache);
        assertTrue(cache.contains("no-cache"), cache);
        assertFalse(cache.contains("immutable"), cache);
    }

    @Test
    @DisplayName("I moduli JS si riconvalidano con 304 invece di essere riscaricati")
    void moduliRiconvalidati() throws Exception {
        var prima = mvc.perform(get("/js/area-client.js")).andExpect(status().isOk()).andReturn().getResponse();
        String cache = prima.getHeader(HttpHeaders.CACHE_CONTROL);
        assertNotNull(cache);
        assertTrue(cache.contains("no-cache"), cache);
        assertFalse(cache.contains("no-store"), cache);
        String ultimaModifica = prima.getHeader(HttpHeaders.LAST_MODIFIED);
        assertNotNull(ultimaModifica);

        mvc.perform(get("/js/area-client.js").header(HttpHeaders.IF_MODIFIED_SINCE, ultimaModifica))
                .andExpect(status().isNotModified());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/dati/comuni-campania-istat-2026.json", "/dati/municipi-campania.json", "/dati/strade/063049.json"})
    @DisplayName("Confini e strade restano una settimana nella cache del solo browser")
    void datiCartograficiInCache(String percorso) throws Exception {
        String cache = mvc.perform(get(percorso).with(user("banco").roles("BANCO")))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader(HttpHeaders.CACHE_CONTROL);
        assertNotNull(cache);
        assertTrue(cache.contains("max-age=604800"), cache);
        assertTrue(cache.contains("private"), cache);
        assertFalse(cache.contains("no-cache"), cache);
        assertFalse(cache.contains("public"), cache);
    }

    @Test
    @DisplayName("Il modello CSV delle OPT, fuori dai dati cartografici, si riconvalida come le altre risorse")
    void modelloCsvRiconvalidato() throws Exception {
        String cache = mvc.perform(get("/dati/modello-opt.csv"))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader(HttpHeaders.CACHE_CONTROL);
        assertNotNull(cache);
        assertTrue(cache.contains("no-cache"), cache);
        assertFalse(cache.contains("max-age=604800"), cache);
    }
}
