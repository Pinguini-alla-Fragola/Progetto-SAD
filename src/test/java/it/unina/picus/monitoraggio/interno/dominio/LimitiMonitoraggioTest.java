package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.BozzaCategorie.VoceRichiesta;

/** I limiti di schede e categorie hanno un nome solo; i messaggi mostrati restano quelli di sempre. */
@Tag("unit")
@DisplayName("Limiti nominati di schede e categorie")
class LimitiMonitoraggioTest {

    private static final Trimestre TRIMESTRE = new Trimestre(2025, 1);
    private static final String TESTO_LUNGO =
            "Usa al massimo 255 caratteri di testo";
    private static final String NUMERO_FUORI_LIMITE =
            "Usa un numero non negativo con al massimo 13 cifre intere e 6 decimali";

    @Test
    @DisplayName("I limiti della scheda sono quelli delle colonne di V23")
    void limitiScheda() {
        assertThat(LimitiScheda.MAX_TESTO).isEqualTo(255);
        assertThat(LimitiScheda.PRECISIONE).isEqualTo(19);
        assertThat(LimitiScheda.CIFRE_DECIMALI).isEqualTo(6);
        assertThat(LimitiScheda.CIFRE_INTERE).isEqualTo(13);
        assertThat(LimitiScheda.SCALA_MINIMA).isEqualTo(-12);
    }

    @Test
    @DisplayName("Testi della scheda: 255 caratteri ammessi, 256 rifiutati con il messaggio di sempre")
    void testoScheda() {
        assertThatCode(() -> TracciatoSchedaOperatore.valida(TRIMESTRE, scheda("a".repeat(255), BigDecimal.ONE)))
                .doesNotThrowAnyException();
        assertThat(errori(scheda("a".repeat(256), BigDecimal.ONE))).containsEntry("nome", TESTO_LUNGO);
    }

    @Test
    @DisplayName("Decimali della scheda: 13 cifre intere e 6 decimali, scala minima -12")
    void decimaliScheda() {
        for (var ammesso : List.of(new BigDecimal("9999999999999.999999"), new BigDecimal(BigInteger.ONE, -12))) {
            assertThatCode(() -> TracciatoSchedaOperatore.valida(TRIMESTRE, scheda("Nome", ammesso)))
                    .doesNotThrowAnyException();
        }
        for (var rifiutato : List.of(new BigDecimal("10000000000000"), new BigDecimal("1.0000001"),
                new BigDecimal(BigInteger.ZERO, -13))) {
            assertThat(errori(scheda("Nome", rifiutato))).containsEntry("ore", NUMERO_FUORI_LIMITE);
        }
    }

    @Test
    @DisplayName("Testi delle categorie: i messaggi riportano i limiti di V26")
    void testiCategorie() {
        var richieste = List.of(new VoceRichiesta("A", "d".repeat(256), "x".repeat(1001), null));

        assertThatThrownBy(() -> BozzaCategorie.voci(richieste))
                .isInstanceOfSatisfying(DatiConteggiNonValidiException.class, ex -> assertThat(ex.campi())
                        .containsEntry("voci[0].descrizione",
                                "Descrizione della categoria obbligatoria (max 255 caratteri).")
                        .containsEntry("voci[0].definizione",
                                "Definizione operativa troppo lunga (max 1000 caratteri)."));
        var voci = BozzaCategorie.voci(List.of(new VoceRichiesta("A", "Voce", null, null)));
        assertThatThrownBy(() -> BozzaCategorie.verificaModifica("v".repeat(256), voci))
                .isInstanceOfSatisfying(DatiConteggiNonValidiException.class, ex -> assertThat(ex.campi())
                        .containsEntry("descrizione", "Descrizione della versione obbligatoria (max 255 caratteri)."));
    }

    @Test
    @DisplayName("Il codice generato resta entro la colonna: base di 48 caratteri e suffisso di 12")
    void codiceGenerato() {
        var voci = BozzaCategorie.voci(List.of(new VoceRichiesta(null, "Z".repeat(100), null, null)));

        assertThat(voci.get(0).codice()).matches("Z{48}_[0-9a-f]{12}");
    }

    private static Map<String, String> errori(DatiSchedaOperatore dati) {
        try {
            TracciatoSchedaOperatore.valida(TRIMESTRE, dati);
        } catch (DatiSchedaNonValidiException ex) {
            return ex.campi();
        }
        throw new AssertionError("La scheda doveva essere rifiutata");
    }

    private static DatiSchedaOperatore scheda(String nome, BigDecimal ore) {
        return new DatiSchedaOperatore(nome, null, null, null, null, null, null, null, ore, BigDecimal.ONE,
                Map.of("MINORI", 1L));
    }
}
