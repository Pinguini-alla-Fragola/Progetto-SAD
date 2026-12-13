package it.unina.picus.agenti.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;

class DocumentiClientHttpTest {

    private final DocumentiClientHttp documenti = new DocumentiClientHttp(Duration.ofSeconds(1), 5120);

    @Test
    @DisplayName("Un dominio non ammesso si respinge prima di qualsiasi richiesta in rete")
    void dominioNonAmmesso() {
        DominiAmmessi ammessi = new DominiAmmessi(Set.of("assistente.example"));

        assertThatThrownBy(() -> documenti.leggi(URI.create("https://altro.example/client.json"), ammessi))
                .isInstanceOf(DocumentoClientNonValidoException.class)
                .hasMessageContaining("dominio non ammesso");
        assertThatThrownBy(() -> documenti.leggi(URI.create("https://sotto.assistente.example/c"), ammessi))
                .as("un sottodominio va ammesso a parte")
                .isInstanceOf(DocumentoClientNonValidoException.class)
                .hasMessageContaining("dominio non ammesso");
    }

    @Test
    @DisplayName("Solo gli indirizzi pubblici sono raggiungibili")
    void indirizziPubblici() throws UnknownHostException {
        assertThat(DocumentiClientHttp.pubblico(InetAddress.getByName("93.184.215.14"))).isTrue();
        assertThat(DocumentiClientHttp.pubblico(InetAddress.getByName("2606:4700::1"))).isTrue();
        for (String privato : new String[] {"127.0.0.1", "10.0.0.1", "172.16.0.1", "192.168.1.1", "169.254.169.254",
                "100.64.0.1", "0.0.0.0", "198.18.0.1", "240.0.0.1", "::1", "fd00::1", "fe80::1", "64:ff9b::1", "::10.1.1.1"}) {
            assertThat(DocumentiClientHttp.pubblico(InetAddress.getByName(privato))).as(privato).isFalse();
        }
    }
}
