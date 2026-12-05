package it.unina.picus.shared;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

    @Autowired MockMvc mvc;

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
