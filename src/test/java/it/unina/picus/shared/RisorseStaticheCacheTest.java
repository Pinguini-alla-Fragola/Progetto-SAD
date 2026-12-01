package it.unina.picus.shared;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:risorse-statiche"
})
@AutoConfigureMockMvc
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
}
