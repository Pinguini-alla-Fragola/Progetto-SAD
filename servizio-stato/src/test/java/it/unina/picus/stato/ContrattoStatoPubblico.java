package it.unina.picus.stato;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.jayway.jsonpath.JsonPath;

/**
 * Contratto dei dati pubblici di {@code /stato/stato.json}, come descritto in {@code docs/pagina-stato-servizi.md}:
 * ogni oggetto può avere solo i campi elencati e ogni stato solo i valori ammessi. Un campo in più, anche innocuo,
 * fa fallire il controllo: i dati pubblici si estendono aggiornando insieme la documentazione e questo elenco.
 */
final class ContrattoStatoPubblico {
    static final Set<String> CAMPI_RADICE =
        Set.of("riepilogo", "ultimaRilevazione", "validoFinoA", "componenti", "incidenti", "manutenzioni");
    static final Set<String> CAMPI_COMPONENTE = Set.of("id", "nome", "stato", "rilevatoIl");
    static final Set<String> CAMPI_INCIDENTE =
        Set.of("id", "titolo", "impatto", "componenti", "iniziatoIl", "risoltoIl", "aggiornamenti");
    static final Set<String> CAMPI_MANUTENZIONE = Set.of("id", "titolo", "motivo", "componenti", "inizio", "fine",
        "fusoOrario", "stato", "aggiornamenti");
    static final Set<String> CAMPI_AGGIORNAMENTO = Set.of("pubblicatoIl", "testo");

    static final Set<String> RIEPILOGHI = Set.of("OPERATIVO", "DEGRADATO", "GUASTO_PARZIALE", "INTERRUZIONE",
        "MANUTENZIONE", "RILEVAZIONE_SCADUTA");
    static final Set<String> STATI_COMPONENTE =
        Set.of("OPERATIVO", "DEGRADATO", "NON_DISPONIBILE", "IN_MANUTENZIONE", "SCONOSCIUTO");
    static final Set<String> IMPATTI = Set.of("MINORE", "RILEVANTE", "CRITICO");
    static final Set<String> STATI_MANUTENZIONE = Set.of("PROGRAMMATA", "IN_CORSO", "CONCLUSA");

    private ContrattoStatoPubblico() {
    }

    /** Verifica che il corpo rispetti il contratto e restituisce la radice già letta. */
    static Map<String, Object> verifica(String json) {
        Map<String, Object> radice = JsonPath.read(json, "$");
        assertThat(radice.keySet()).as("campi della radice").containsExactlyInAnyOrderElementsOf(CAMPI_RADICE);
        assertThat(radice.get("riepilogo")).as("riepilogo").isIn(RIEPILOGHI);
        istanteOAssente(radice, "ultimaRilevazione");
        istanteOAssente(radice, "validoFinoA");

        for (Map<String, Object> componente : oggetti(radice, "componenti")) {
            assertThat(componente.keySet()).as("campi di un componente").isSubsetOf(CAMPI_COMPONENTE)
                .contains("id", "nome", "stato");
            assertThat(componente.get("id")).as("id del componente").asString().matches("[a-z0-9]+(-[a-z0-9]+)*");
            assertThat(componente.get("nome")).as("nome del componente").asString().isNotBlank();
            assertThat(componente.get("stato")).as("stato del componente").isIn(STATI_COMPONENTE);
            istanteOAssente(componente, "rilevatoIl");
        }
        for (Map<String, Object> incidente : oggetti(radice, "incidenti")) {
            assertThat(incidente.keySet()).as("campi di un incidente").isSubsetOf(CAMPI_INCIDENTE);
            assertThat(incidente.get("impatto")).as("impatto dell'incidente").isIn(IMPATTI);
            aggiornamenti(incidente);
        }
        for (Map<String, Object> manutenzione : oggetti(radice, "manutenzioni")) {
            assertThat(manutenzione.keySet()).as("campi di una manutenzione").isSubsetOf(CAMPI_MANUTENZIONE);
            assertThat(manutenzione.get("stato")).as("stato della manutenzione").isIn(STATI_MANUTENZIONE);
            aggiornamenti(manutenzione);
        }
        return radice;
    }

    /** Elenco degli oggetti di un campo che deve essere un array, anche vuoto. */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> oggetti(Map<String, Object> oggetto, String campo) {
        assertThat(oggetto.get(campo)).as(campo + " deve essere un elenco").isInstanceOf(List.class);
        List<Object> elementi = (List<Object>) oggetto.get(campo);
        assertThat(elementi).as("elementi di " + campo).allSatisfy(e -> assertThat(e).isInstanceOf(Map.class));
        return elementi.stream().map(e -> (Map<String, Object>) e).toList();
    }

    private static void aggiornamenti(Map<String, Object> evento) {
        if (evento.containsKey("aggiornamenti")) {
            for (Map<String, Object> aggiornamento : oggetti(evento, "aggiornamenti")) {
                assertThat(aggiornamento.keySet()).as("campi di un aggiornamento").isSubsetOf(CAMPI_AGGIORNAMENTO);
            }
        }
    }

    private static void istanteOAssente(Map<String, Object> oggetto, String campo) {
        Object valore = oggetto.get(campo);
        if (valore == null) {
            return;
        }
        assertThat(valore).as(campo).isInstanceOf(String.class);
        try {
            Instant.parse((String) valore);
        } catch (DateTimeParseException e) {
            throw new AssertionError(campo + " non è un istante ISO 8601: " + valore, e);
        }
    }
}
