package it.unina.picus.parita;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * L'harness della parità non deve nascondere differenze né inventarne: normalizzazione di identificativi e istanti,
 * differenze ammesse da CONTRATTI §8 e rapporto sul primo passo diverso.
 */
@DisplayName("Parità della rendicontazione: normalizzazione e confronto")
class ConfrontoParitaTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final JsonNodeFactory NODI = JsonNodeFactory.instance;

    @Test
    @DisplayName("Account dello scenario per nome, altri identificativi in ordine di apparizione, istanti generati "
            + "sostituiti, date e valori dello scenario conservati, chiavi in ordine")
    void normalizzazione() {
        NormalizzatoreParita normalizzatore = new NormalizzatoreParita();
        UUID banco = UUID.randomUUID();
        UUID scheda = UUID.randomUUID();
        normalizzatore.nomina(banco, "banco");
        normalizzatore.conserva("2027-06-30T16:00:00Z");

        String corpo = """
                {"z":"%s","a":"/api/monitoraggio/schede/%s","inviataIl":"2026-12-11T23:40:01.123456Z",
                 "scadenza":"2027-06-30T16:00:00Z","dataNascita":"1980-01-01","altra":"%s"}"""
                .formatted(banco, scheda, scheda.toString().toUpperCase());

        assertThat(normalizzatore.json(JSON.readTree(corpo)).toString()).isEqualTo(
                "{\"a\":\"/api/monitoraggio/schede/<id-1>\",\"altra\":\"<id-1>\",\"dataNascita\":\"1980-01-01\","
                        + "\"inviataIl\":\"<istante>\",\"scadenza\":\"2027-06-30T16:00:00Z\",\"z\":\"banco\"}");
    }

    @Test
    @DisplayName("I campi aggiunti ammessi non contano")
    void differenzeAmmesse() {
        RisultatoParita servizio = risultato("{\"anagrafica\":null,\"anagraficaDisponibile\":true}",
                "{\"codice\":\"CONFLICT\",\"schedaRegistrata\":{\"id\":\"<id-1>\"}}", "stessa-impronta");
        RisultatoParita locale = risultato("{\"anagrafica\":null}", "{\"codice\":\"CONFLICT\"}", "stessa-impronta");

        assertThatCode(() -> ConfrontoParita.verifica(locale, servizio)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un file con gli stessi valori ma byte diversi non è alla pari")
    void fileByteDiversi() {
        RisultatoParita servizio = risultato("{}", "{}", "impronta-del-servizio");
        RisultatoParita locale = risultato("{}", "{}", "impronta-locale");

        assertThatThrownBy(() -> ConfrontoParita.verifica(locale, servizio))
                .hasMessageContaining("Primo passo diverso: n. 3 «file»")
                .hasMessageContaining("impronta-locale");
    }

    @Test
    @DisplayName("Al primo passo diverso il rapporto mostra il passo e i due valori")
    void primoPassoDiverso() {
        RisultatoParita locale = risultato("{\"anagrafica\":null}", "{\"codice\":\"CONFLICT\"}", "x");
        RisultatoParita servizio = risultato("{\"anagrafica\":null}", "{\"codice\":\"BAD_REQUEST\"}", "x");

        assertThatThrownBy(() -> ConfrontoParita.verifica(locale, servizio))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Primo passo diverso: n. 2 «secondo»")
                .hasMessageContaining("CONFLICT")
                .hasMessageContaining("BAD_REQUEST")
                .hasMessageNotContaining("Segnali SSE diversi");
    }

    @Test
    @DisplayName("Segnali o avvisi diversi fanno fallire anche con tutti i passi uguali")
    void segnaliEAvvisi() {
        RisultatoParita locale = risultato("{}", "{}", "x");
        RisultatoParita servizio = risultato("{}", "{}", "x");
        ArrayNode avvisi = NODI.arrayNode();
        avvisi.addObject().put("tipo", "SCHEDE_TRIMESTRE_COMPLETE").put("destinatario", "banco");
        servizio.completa(NODI.arrayNode(), avvisi);

        assertThatThrownBy(() -> ConfrontoParita.verifica(locale, servizio))
                .hasMessageContaining("Avvisi del trimestre diversi")
                .hasMessageNotContaining("Primo passo diverso");
    }

    private static RisultatoParita risultato(String primo, String secondo, String impronta) {
        RisultatoParita risultato = RisultatoParita.nuovo();
        risultato.aggiungiPasso(passo("primo", primo));
        risultato.aggiungiPasso(passo("secondo", secondo));
        ObjectNode file = passo("file", "{}");
        ((ObjectNode) file.get("corpo")).put("impronta", impronta);
        risultato.aggiungiPasso(file);
        return risultato;
    }

    private static ObjectNode passo(String nome, String corpo) {
        ObjectNode passo = NODI.objectNode();
        passo.put("passo", nome);
        passo.put("stato", 200);
        passo.set("corpo", JSON.readTree(corpo));
        return passo;
    }
}
