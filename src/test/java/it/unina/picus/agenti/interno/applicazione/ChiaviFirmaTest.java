package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.agenti.interno.applicazione.ArchivioChiaviFirma.ChiaveSalvata;

/*
Chiave di firma dei token degli assistenti: con la chiave configurata è salvata cifrata e riletta al riavvio, così i
token restano validi; senza chiave è nuova a ogni avvio. Tecniche: classi di equivalenza sulla chiave configurata
(assente, corta, valida, un'altra valida) e sull'archivio (vuoto, con la chiave, con chiavi illeggibili).
*/
@DisplayName("Assistenti AI: chiave di firma persistente e cifrata")
@Tag("unit")
@Tag("task-603")
class ChiaviFirmaTest {

    private static final String CHIAVE = "una chiave sintetica di almeno 32 byte";
    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-14T09:00:00Z"), ZoneOffset.UTC);

    private final Archivio archivio = new Archivio();

    @Test
    @DisplayName("Al primo avvio la chiave nasce e si salva cifrata; al riavvio è la stessa")
    void persistente() {
        ChiaviFirma primo = new ChiaviFirma(archivio, CHIAVE, OROLOGIO);
        ChiaviFirma riavvio = new ChiaviFirma(archivio, " " + CHIAVE + " ", OROLOGIO);

        assertThat(archivio.salvate).singleElement().satisfies(salvata -> {
            assertThat(salvata.id()).isEqualTo(primo.id());
            assertThat(salvata.creataIl()).isEqualTo(OROLOGIO.instant());
            assertThat(salvata.cifrata()).doesNotContain(java.util.Base64.getEncoder()
                    .encodeToString(primo.coppia().getPublic().getEncoded()).substring(0, 40));
        });
        assertThat(riavvio.id()).isEqualTo(primo.id());
        assertThat(riavvio.coppia().getPrivate().getEncoded()).isEqualTo(primo.coppia().getPrivate().getEncoded());
    }

    @Test
    @DisplayName("Con un'altra chiave la chiave salvata non si legge: ne nasce una nuova accanto")
    void altraChiave() {
        ChiaviFirma primo = new ChiaviFirma(archivio, CHIAVE, OROLOGIO);
        ChiaviFirma altro = new ChiaviFirma(archivio, "un'altra chiave sintetica di almeno 32 byte", OROLOGIO);

        assertThat(altro.id()).isNotEqualTo(primo.id());
        assertThat(archivio.salvate).hasSize(2);
        assertThat(new ChiaviFirma(archivio, CHIAVE, OROLOGIO).id()).isEqualTo(primo.id());
    }

    @Test
    @DisplayName("Senza chiave nulla si salva; una chiave corta ferma l'avvio")
    void senzaOCorta() {
        ChiaviFirma effimera = new ChiaviFirma(archivio, "", OROLOGIO);

        assertThat(effimera.coppia()).isNotNull();
        assertThat(new ChiaviFirma(archivio, null, OROLOGIO).id()).isNotEqualTo(effimera.id());
        assertThat(archivio.salvate).isEmpty();
        assertThatThrownBy(() -> new ChiaviFirma(archivio, "x".repeat(31), OROLOGIO))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Un testo cifrato manomesso non si decifra")
    void manomessa() {
        new ChiaviFirma(archivio, CHIAVE, OROLOGIO);
        ChiaveSalvata salvata = archivio.salvate.getFirst();
        char[] testo = salvata.cifrata().toCharArray();
        int meta = testo.length / 2;
        testo[meta] = testo[meta] == 'A' ? 'B' : 'A';
        archivio.salvate.set(0, new ChiaveSalvata(salvata.id(), new String(testo), salvata.creataIl()));

        assertThat(new ChiaviFirma(archivio, CHIAVE, OROLOGIO).id()).isNotEqualTo(salvata.id());
    }

    private static final class Archivio implements ArchivioChiaviFirma {
        private final List<ChiaveSalvata> salvate = new ArrayList<>();

        @Override
        public List<ChiaveSalvata> chiavi() {
            return List.copyOf(salvate);
        }

        @Override
        public void salva(ChiaveSalvata chiave) {
            salvate.add(chiave);
        }
    }
}
