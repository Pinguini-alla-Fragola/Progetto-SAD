package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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

    @Test
    @DisplayName("Le letture e gli altri metodi sullo stesso percorso non sono tracciati")
    void lettureNonTracciate() {
        assertThat(percorsi.riconosci(richiesta("GET", "/api/opt"))).isEmpty();
        assertThat(percorsi.riconosci(richiesta("PUT", "/api/opt"))).isEmpty();
        assertThat(percorsi.riconosci(richiesta("POST", "/api/opt/elenco"))).isEmpty();
        assertThat(percorsi.riconosci(richiesta("POST", "/api/registro/operazioni"))).isEmpty();
    }

    @Test
    @DisplayName("Dice in fretta quali metodi possono essere tracciati")
    void metodi() {
        assertThat(percorsi.usa("POST")).isTrue();
        assertThat(percorsi.usa("PUT")).isTrue();
        assertThat(percorsi.usa("DELETE")).isTrue();
        assertThat(percorsi.usa("GET")).isFalse();
        assertThat(percorsi.usa("HEAD")).isFalse();
        assertThat(percorsi.usa("PATCH")).isFalse();
    }

    @Test
    @DisplayName("La risorsa UUID si legge dal percorso e si conserva in minuscolo con i trattini")
    void risorsaUuid() {
        String id = "7A1F0C52-3A5E-4B8C-9D21-0F6E2B1C4D55";

        assertThat(percorsi.riconosci(richiesta("POST", "/api/opt/" + id + "/revoca")))
            .map(ComandoRiconosciuto::risorsa).contains(id.toLowerCase());
    }

    @Test
    @DisplayName("La risorsa numerica si conserva in decimale; zero, negativi e testi lasciano la risorsa vuota")
    void risorsaNumerica() {
        assertThat(risorsa("PUT", "/api/catalogo/misure/00042")).isEqualTo("42");
        assertThat(risorsa("PUT", "/api/catalogo/misure/0")).isNull();
        assertThat(risorsa("PUT", "/api/catalogo/misure/-3")).isNull();
        assertThat(risorsa("PUT", "/api/catalogo/misure/mario.rossi@picus.test")).isNull();
    }

    @Test
    @DisplayName("Ai limiti del tipo: il massimo di long si conserva, oltre il massimo la risorsa è vuota ma il "
        + "comando resta riconosciuto")
    void risorsaAiLimitiDelTipo() {
        assertThat(risorsa("PUT", "/api/catalogo/misure/9223372036854775807")).isEqualTo("9223372036854775807");
        assertThat(risorsa("PUT", "/api/catalogo/misure/1")).isEqualTo("1");
        assertThat(percorsi.riconosci(richiesta("PUT", "/api/catalogo/misure/9223372036854775808")))
            .contains(new ComandoRiconosciuto(MISURA, null));
        assertThat(percorsi.riconosci(richiesta("PUT", "/api/catalogo/misure/0")))
            .contains(new ComandoRiconosciuto(MISURA, null));
    }

    @Test
    @DisplayName("Le altre scritture dello stesso numero si conservano nella forma canonica decimale")
    void risorsaNumericaCanonica() {
        assertThat(risorsa("PUT", "/api/catalogo/misure/+42")).isEqualTo("42");
        assertThat(risorsa("PUT", "/api/catalogo/misure/0x2A")).isEqualTo("42");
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

    private String risorsa(String metodo, String percorso) {
        return percorsi.riconosci(richiesta(metodo, percorso)).orElseThrow().risorsa();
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
