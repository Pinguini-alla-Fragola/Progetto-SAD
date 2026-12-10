package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.interno.applicazione.AppAndroid;
import tools.jackson.databind.json.JsonMapper;

@IntegrazionePostgresql
@DisplayName("assetlinks.json dell'app Android")
class AssociazioneAppIntegrazioneTest {

    private static final String IMPRONTA = "00:01:02:03:04:05:06:07:08:09:0A:0B:0C:0D:0E:0F:"
            + "10:11:12:13:14:15:16:17:18:19:1A:1B:1C:1D:1E:1F";

    @Autowired MockMvc mvc;

    @Test
    @DisplayName("Si legge senza sessione e senza redirect; senza impronte è una lista vuota")
    void pubblicoEVuotoSenzaApp() throws Exception {
        mvc.perform(get("/.well-known/assetlinks.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("max-age=3600")))
                .andExpect(content().json("[]", true));
    }

    @Test
    @DisplayName("Con le impronte dichiara pacchetto, certificati e le relazioni per link e passkey")
    void dichiarazioneDellApp() {
        var controller = new AssociazioneAppController(new AppAndroid("it.unina.picus.app", IMPRONTA));

        var corpo = controller.assetLinks().getBody();

        assertThat(corpo).hasSize(1);
        var dichiarazione = corpo.get(0);
        assertThat(dichiarazione.relation()).containsExactly(
                "delegate_permission/common.handle_all_urls", "delegate_permission/common.get_login_creds");
        assertThat(dichiarazione.target().namespace()).isEqualTo("android_app");
        assertThat(dichiarazione.target().pacchetto()).isEqualTo("it.unina.picus.app");
        assertThat(dichiarazione.target().impronte()).isEqualTo(List.of(IMPRONTA));
        assertThat(JsonMapper.builder().build().writeValueAsString(corpo))
                .contains("\"package_name\":\"it.unina.picus.app\"")
                .contains("\"sha256_cert_fingerprints\":[\"" + IMPRONTA + "\"]");
    }
}
