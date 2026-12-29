package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@DisplayName("Cella delle misure nel CSV degli operatori")
class CellaMisureTest {

    @Test
    @DisplayName("Scrive i codici in ordine e protegge virgole e barre rovesciate, rileggendoli uguali")
    void andataERitorno() {
        List<String> codici = List.of("M04", "M01,M04", "A\\B", "M01");
        String cella = CellaMisure.scrivi(codici);

        assertThat(cella).isEqualTo("A\\\\B, M01, M01\\,M04, M04");
        assertThat(CellaMisure.leggi(cella).codici()).containsExactlyInAnyOrderElementsOf(codici);
    }

    @Test
    @DisplayName("Separa sulle virgole non protette, toglie gli spazi, le celle vuote e i codici ripetuti")
    void lettura() {
        assertThat(CellaMisure.leggi(" M01 ,, M04,M01 ").codici()).containsExactly("M01", "M04");
        assertThat(CellaMisure.leggi("").codici()).isEmpty();
        assertThat(CellaMisure.leggi("M01\\,M04").codici()).containsExactly("M01,M04");
    }

    @Test
    @DisplayName("Protegge solo virgola e barra rovesciata: le altre barre, anche in fondo, restano nel codice")
    void barreLetterali() {
        assertThat(CellaMisure.leggi("Z0\\1").codici()).containsExactly("Z0\\1");
        assertThat(CellaMisure.leggi("A\\").codici()).containsExactly("A\\");
        assertThat(CellaMisure.leggi("A\\\\,B").codici()).containsExactly("A\\", "B");
        assertThat(CellaMisure.leggi("P0\\\\\\\\7").codici()).as("la regola delle istruzioni: ogni barra raddoppiata")
                .containsExactly("P0\\\\7");
        assertThat(CellaMisure.leggi(CellaMisure.scrivi(List.of("Z0\\1", "A\\"))).codici())
                .containsExactly("A\\", "Z0\\1");
    }

    @Test
    @DisplayName("Una virgola non protetta che forma un codice noto rende la cella ambigua")
    void ambiguita() {
        var noti = List.of("M01", "M04", "M01,M04", "M02, M03");

        assertThat(CellaMisure.leggi("M01,M04").ambigui(noti)).containsExactly("M01,M04");
        assertThat(CellaMisure.leggi("M02, M03").ambigui(noti)).containsExactly("M02, M03");
        assertThat(CellaMisure.leggi("M01, M04").ambigui(noti)).as("la coppia come la scrive l'esportazione").isEmpty();
        assertThat(CellaMisure.leggi("M01\\,M04").ambigui(noti)).isEmpty();
        assertThat(CellaMisure.leggi("M04, M01").ambigui(noti)).isEmpty();
    }

    @Test
    @DisplayName("Un codice con più virgole si riconosce ovunque nella cella, anche se una è protetta")
    void ambiguitaConPiuVirgole() {
        var noti = List.of("A,B,C", "B,C");

        assertThat(CellaMisure.leggi("M01,A,B,C").ambigui(noti)).containsExactly("A,B,C", "B,C");
        assertThat(CellaMisure.leggi("A\\,B,C").ambigui(noti)).containsExactly("A,B,C");
        assertThat(CellaMisure.leggi("A,B,M01,C").ambigui(noti)).isEmpty();
    }

    @Test
    @Timeout(10)
    @DisplayName("Una cella con migliaia di virgole si controlla in breve tempo")
    void cellaMoltoLunga() {
        assertThat(CellaMisure.leggi("M01,".repeat(20_000)).ambigui(List.of("X01,X04"))).isEmpty();
    }

    @Test
    @DisplayName("Un nuovo operatore riceve solo misure attive; per uno registrato contano anche le storiche")
    void misureRichieste() {
        var misure = new MisureRichieste(CellaMisure.leggi("M01, M09"), Map.of("M01", 1L));

        assertThat(misure.idAttive()).containsExactly(1L);
        assertThat(misure.erroriPerNuovo()).containsExactly("Misure non trovate o non attive: M09.");
        assertThat(misure.erroriPerRegistrato(List.of("M09"))).isEmpty();
        assertThat(misure.uguali(List.of("M09", "M01"))).isTrue();
        assertThat(misure.uguali(List.of("M01"))).isFalse();
    }
}
