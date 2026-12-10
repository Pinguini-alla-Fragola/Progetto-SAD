package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;

import it.unina.picus.registro.web.PercorsiTracciati.ComandoRiconosciuto;
import it.unina.picus.shared.operazioni.FormaRisorsa;
import it.unina.picus.shared.operazioni.GruppoOperazioni;
import it.unina.picus.shared.operazioni.OperazioneTracciata;

/**
 * Test di unità della #376 sul riconoscimento dei comandi tracciati e sul catalogo delle operazioni (story #373,
 * criteri 1, 5 e 8).
 *
 * Le operazioni sono dichiarate nel test, come farebbero i moduli: si verificano il riconoscimento per metodo e
 * percorso, la risorsa letta dal percorso nella forma canonica, il rifiuto delle dichiarazioni incoerenti e il
 * catalogo diviso per gruppo.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Comandi tracciati e catalogo delle operazioni")
class PercorsiTracciatiTest {

    private static final OperazioneTracciata LOGIN_FORM = OperazioneTracciata.comando(GruppoOperazioni.ACCESSI,
        "ACCESSO", "Accesso", HttpMethod.POST, "/login").accesso();
    private static final OperazioneTracciata LOGIN_JSON = OperazioneTracciata.comando(GruppoOperazioni.ACCESSI,
        "ACCESSO", "Accesso", HttpMethod.POST, "/api/auth/login").accesso();
    private static final OperazioneTracciata REVOCA = OperazioneTracciata.comando(GruppoOperazioni.UTENZE,
            "OPT_REVOCA", "Revoca di un'OPT", HttpMethod.POST, "/api/opt/{id}/revoca")
        .conRisorsa("id", FormaRisorsa.uuid());
    private static final OperazioneTracciata MISURA = OperazioneTracciata.comando(GruppoOperazioni.CATALOGO,
            "MISURA_MODIFICA", "Modifica di una misura", HttpMethod.PUT, "/api/catalogo/misure/{id}")
        .conRisorsa("id", FormaRisorsa.numero());
    private static final OperazioneTracciata CREAZIONE = OperazioneTracciata.comando(GruppoOperazioni.UTENZE,
        "OPT_CREAZIONE", "Creazione di un'OPT", HttpMethod.POST, "/api/opt");
    private static final OperazioneTracciata FOTO = OperazioneTracciata.comando(GruppoOperazioni.UTENZE,
        "FOTO_MODIFICA", "Modifica della foto", HttpMethod.DELETE, "/api/opt/profilo/foto");

    private final PercorsiTracciati percorsi =
        new PercorsiTracciati(List.of(LOGIN_FORM, LOGIN_JSON, REVOCA, MISURA, CREAZIONE, FOTO));

    private static MockHttpServletRequest richiesta(String metodo, String percorso) {
        return new MockHttpServletRequest(metodo, percorso);
    }

    @Test
    @DisplayName("Riconosce il comando dal metodo e dal percorso")
    void riconosce() {
        assertThat(percorsi.riconosci(richiesta("POST", "/api/opt")))
            .contains(new ComandoRiconosciuto(CREAZIONE, null));
        assertThat(percorsi.riconosci(richiesta("POST", "/login")))
            .contains(new ComandoRiconosciuto(LOGIN_FORM, null));
        assertThat(percorsi.riconosci(richiesta("POST", "/api/auth/login")))
            .contains(new ComandoRiconosciuto(LOGIN_JSON, null));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"GET, /api/opt", "PUT, /api/opt", "POST, /api/opt/elenco", "POST, /api/registro/operazioni"})
    @DisplayName("Le letture e gli altri metodi sullo stesso percorso non sono tracciati")
    void nonTracciato(String metodo, String percorso) {
        assertThat(percorsi.riconosci(richiesta(metodo, percorso))).isEmpty();
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({"POST, true", "PUT, true", "DELETE, true", "GET, false", "HEAD, false", "PATCH, false"})
    @DisplayName("Dice in fretta quali metodi possono essere tracciati")
    void metodi(String metodo, boolean tracciabile) {
        assertThat(percorsi.usa(metodo)).isEqualTo(tracciabile);
    }

    @Test
    @DisplayName("La risorsa UUID si legge dal percorso e si conserva in minuscolo con i trattini")
    void risorsaUuid() {
        String id = "7A1F0C52-3A5E-4B8C-9D21-0F6E2B1C4D55";

        assertThat(percorsi.riconosci(richiesta("POST", "/api/opt/" + id + "/revoca")))
            .map(ComandoRiconosciuto::risorsa).contains("7a1f0c52-3a5e-4b8c-9d21-0f6e2b1c4d55");
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(nullValues = "-", value = {
        // forme diverse dello stesso numero: si conserva la forma canonica decimale
        "00042, 42", "+42, 42", "0x2A, 42",
        // valori limite del tipo: da 1 al massimo di long
        "1, 1", "9223372036854775807, 9223372036854775807",
        // fuori dall'intervallo o non numerici: risorsa vuota, ma il comando resta riconosciuto
        "0, -", "-3, -", "9223372036854775808, -", "mario.rossi@picus.test, -"
    })
    @DisplayName("La risorsa numerica si conserva in decimale da 1 al massimo di long; altrimenti resta vuota ma il "
        + "comando è riconosciuto")
    void risorsaNumerica(String valore, String attesa) {
        assertThat(percorsi.riconosci(richiesta("PUT", "/api/catalogo/misure/" + valore)))
            .contains(new ComandoRiconosciuto(MISURA, attesa));
    }

    @Test
    @DisplayName("Una risorsa a codice si conserva solo se è uno dei codici ammessi, con le stesse maiuscole")
    void risorsaACodice() {
        OperazioneTracciata scheda = OperazioneTracciata.comando(GruppoOperazioni.MONITORAGGIO, "SCHEDA_INVIO",
                "Invio di una scheda", HttpMethod.POST, "/api/monitoraggio/schede/{tipo}")
            .conRisorsa("tipo", FormaRisorsa.codice(List.of("OPT", "OPERATORE")));
        PercorsiTracciati conCodici = new PercorsiTracciati(List.of(scheda));

        assertThat(conCodici.riconosci(richiesta("POST", "/api/monitoraggio/schede/OPT")))
            .contains(new ComandoRiconosciuto(scheda, "OPT"));
        assertThat(conCodici.riconosci(richiesta("POST", "/api/monitoraggio/schede/opt")))
            .contains(new ComandoRiconosciuto(scheda, null));
        assertThat(conCodici.riconosci(richiesta("POST", "/api/monitoraggio/schede/BANCO")))
            .contains(new ComandoRiconosciuto(scheda, null));
    }

    @Test
    @DisplayName("Un valore che non è un identificativo lascia la risorsa vuota ma il comando resta riconosciuto")
    void risorsaNonValida() {
        assertThat(percorsi.riconosci(richiesta("POST", "/api/opt/token-monouso-segreto/revoca")))
            .contains(new ComandoRiconosciuto(REVOCA, null));
    }

    @Test
    @DisplayName("Lo stesso comando dichiarato due volte ferma l'avvio")
    void comandoDuplicato() {
        assertThatIllegalStateException().isThrownBy(() -> new PercorsiTracciati(List.of(CREAZIONE, CREAZIONE)))
            .withMessageContaining("POST /api/opt");
    }

    @Test
    @DisplayName("Lo stesso codice con nome o gruppo diverso ferma l'avvio; con nome e gruppo uguali è ammesso")
    void codiciIncoerenti() {
        OperazioneTracciata altroNome = OperazioneTracciata.comando(GruppoOperazioni.ACCESSI, "ACCESSO",
            "Ingresso", HttpMethod.POST, "/api/auth/login");
        OperazioneTracciata altroGruppo = OperazioneTracciata.comando(GruppoOperazioni.UTENZE, "ACCESSO",
            "Accesso", HttpMethod.POST, "/api/auth/login");

        assertThatIllegalStateException().isThrownBy(() -> new PercorsiTracciati(List.of(LOGIN_FORM, altroNome)))
            .withMessageContaining("ACCESSO");
        assertThatIllegalStateException().isThrownBy(() -> new PercorsiTracciati(List.of(LOGIN_FORM, altroGruppo)))
            .withMessageContaining("ACCESSO");
        assertThat(new PercorsiTracciati(List.of(LOGIN_FORM, LOGIN_JSON)).codici()).containsExactly("ACCESSO");
    }

    @Test
    @DisplayName("Ogni codice compare una sola volta, con i codici di ciascun gruppo")
    void codici() {
        assertThat(percorsi.codici())
            .containsExactlyInAnyOrder("ACCESSO", "OPT_REVOCA", "MISURA_MODIFICA", "OPT_CREAZIONE",
                "FOTO_MODIFICA");
        assertThat(percorsi.codici(GruppoOperazioni.UTENZE))
            .containsExactlyInAnyOrder("OPT_REVOCA", "OPT_CREAZIONE", "FOTO_MODIFICA");
        assertThat(percorsi.codici(GruppoOperazioni.ACCESSI)).containsExactly("ACCESSO");
        assertThat(percorsi.codici(GruppoOperazioni.MONITORAGGIO)).isEmpty();
    }

    @Test
    @DisplayName("L'operazione si trova dal codice; un codice tolto dal catalogo non si trova")
    void operazionePerCodice() {
        assertThat(percorsi.operazione("OPT_REVOCA")).contains(REVOCA);
        assertThat(percorsi.operazione("CODICE_RITIRATO")).isEmpty();
    }

    @Test
    @DisplayName("Il catalogo divide le operazioni per gruppo, nell'ordine dei gruppi e per nome")
    void catalogo() {
        Map<GruppoOperazioni, List<OperazioneTracciata>> catalogo = percorsi.catalogo();

        assertThat(catalogo.keySet()).containsExactly(GruppoOperazioni.ACCESSI, GruppoOperazioni.UTENZE,
            GruppoOperazioni.CATALOGO);
        assertThat(catalogo.get(GruppoOperazioni.ACCESSI)).hasSize(1);
        assertThat(catalogo.get(GruppoOperazioni.UTENZE)).extracting(OperazioneTracciata::etichetta)
            .containsExactly("Creazione di un'OPT", "Modifica della foto", "Revoca di un'OPT");
        assertThat(Set.copyOf(catalogo.get(GruppoOperazioni.CATALOGO))).containsExactly(MISURA);
    }
}
