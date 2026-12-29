package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

@Tag("unit")
@DisplayName("Origine di una richiesta per i limiti")
class OrigineRichiestaTest {

    @Test
    @DisplayName("Due indirizzi IPv6 della stessa rete /64 sono la stessa origine, due reti diverse no")
    void reteIpv6() {
        String origine = OrigineRichiesta.di("2001:db8:1:2::1");

        assertThat(origine).isEqualTo("20010db800010002/64");
        assertThat(OrigineRichiesta.di("2001:0DB8:1:2:ffff:ffff:ffff:ffff")).isEqualTo(origine);
        assertThat(OrigineRichiesta.di("2001:db8:1:3::1")).isNotEqualTo(origine);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("Un IPv4 resta intero, anche scritto in IPv6; un testo che non è un indirizzo non cambia")
    @CsvSource({"192.0.2.1, 192.0.2.1", "::ffff:192.0.2.1, 192.0.2.1", "non:un:indirizzo, non:un:indirizzo"})
    void invariati(String indirizzo, String attesa) {
        assertThat(OrigineRichiesta.di(indirizzo)).isEqualTo(attesa);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @DisplayName("Senza indirizzo l'origine è vuota")
    void assente(String indirizzo) {
        assertThat(OrigineRichiesta.di(indirizzo)).isEmpty();
    }
}
