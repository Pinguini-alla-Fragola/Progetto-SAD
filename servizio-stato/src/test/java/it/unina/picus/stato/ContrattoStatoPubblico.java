package it.unina.picus.stato;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.jayway.jsonpath.JsonPath;

/**
 * Contratto dei dati pubblici di {@code /stato/stato.json}, come descritto in {@code docs/altro/pagina-stato-servizi.md}:
 * ogni oggetto può avere solo i campi elencati e ogni stato solo i valori ammessi. Un campo in più, anche innocuo,
 * fa fallire il controllo: i dati pubblici si estendono aggiornando insieme la documentazione e questo elenco.
 * {@code componenti[].giorni} è facoltativo (storico di 90 giorni, #356): se manca il controllo non cambia, se c'è
 * se ne verificano date e stati. Nella radice, {@code incidentiDisponibili} e {@code manutenzioniDisponibili}
 * indicano la disponibilità dei rispettivi archivi. Gli snapshot precedenti possono omettere questi booleani.
 */
final class ContrattoStatoPubblico {
    static final Set<String> CAMPI_RADICE =
        Set.of("riepilogo", "ultimaRilevazione", "validoFinoA", "componenti", "incidenti", "manutenzioni");
    /** Indicatori di disponibilità che gli snapshot precedenti possono omettere. */
    static final Set<String> CAMPI_RADICE_FACOLTATIVI = Set.of("incidentiDisponibili", "manutenzioniDisponibili");
    static final Set<String> CAMPI_COMPONENTE = Set.of("id", "nome", "stato", "rilevatoIl", "giorni");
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

    /** Lo storico copre il giorno italiano del campione e gli 89 giorni precedenti. */
    static final int GIORNI_STORICO = 90;
    private static final ZoneId CALENDARIO = ZoneId.of("Europe/Rome");
    private static final String FORMATO_DATA = "\\d{4}-\\d{2}-\\d{2}";

    private ContrattoStatoPubblico() {
    }

    /** Verifica che il corpo rispetti il contratto e restituisce la radice già letta. */
    static Map<String, Object> verifica(String json) {
        Map<String, Object> radice = JsonPath.read(json, "$");
        assertThat(radice.keySet()).as("campi obbligatori della radice").containsAll(CAMPI_RADICE);
        assertThat(radice.keySet()).as("campi della radice").isSubsetOf(campiRadiceAmmessi());
        verificaDisponibilitaArchivio(radice, "incidenti");
        verificaDisponibilitaArchivio(radice, "manutenzioni");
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
            giorniOAssenti(componente);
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

    /**
     * {@code giorni} è facoltativo: la chiave può mancare, ma se c'è il valore è una mappa, mai {@code null}, da data
     * italiana {@code YYYY-MM-DD} a uno stato ammesso per il componente. Lo storico è datato dal campione: le date
     * stanno nella finestra che termina nel giorno italiano di {@code rilevatoIl} e comprende gli 89 giorni
     * precedenti, come la potatura dell'archivio, quindi al massimo 90 date. La finestra non dipende dal giorno in
     * cui si legge la risposta. Uno storico non vuoto richiede {@code rilevatoIl}.
     */
    @SuppressWarnings("unchecked")
    private static void giorniOAssenti(Map<String, Object> componente) {
        if (!componente.containsKey("giorni")) {
            return;
        }
        String id = String.valueOf(componente.get("id"));
        Object valore = componente.get("giorni");
        assertThat(valore).as("giorni di " + id + ", se presente, deve essere una mappa").isInstanceOf(Map.class);
        Map<String, Object> giorni = (Map<String, Object>) valore;
        assertThat(giorni).as("date nello storico di " + id).hasSizeLessThanOrEqualTo(GIORNI_STORICO);

        if (giorni.isEmpty()) {
            return;
        }

        LocalDate ultimo = giornoDelCampione(componente, id);
        LocalDate primo = ultimo.minusDays(GIORNI_STORICO - 1L);
        giorni.forEach((data, stato) -> {
            assertThat(data).as("data nello storico di " + id).matches(FORMATO_DATA);
            LocalDate giorno;
            try {
                giorno = LocalDate.parse(data);
            } catch (DateTimeParseException e) {
                throw new AssertionError("Data non valida nello storico di " + id + ": " + data, e);
            }
            assertThat(giorno).as("data %s nello storico di %s, campione del %s", data, id, ultimo)
                .isBetween(primo, ultimo);
            assertThat(stato).as("stato del %s nello storico di %s", data, id).isIn(STATI_COMPONENTE);
        });
    }

    /** Giorno civile italiano di {@code rilevatoIl}: l'ultimo giorno a cui lo storico del componente può arrivare. */
    private static LocalDate giornoDelCampione(Map<String, Object> componente, String id) {
        Object rilevato = componente.get("rilevatoIl");
        assertThat(rilevato).as("rilevatoIl di %s, che data lo storico", id).isInstanceOf(String.class);
        try {
            return Instant.parse((String) rilevato).atZone(CALENDARIO).toLocalDate();
        } catch (DateTimeParseException e) {
            throw new AssertionError("rilevatoIl non valido per " + id + ": " + rilevato, e);
        }
    }

    private static Set<String> campiRadiceAmmessi() {
        Set<String> ammessi = new HashSet<>(CAMPI_RADICE);
        ammessi.addAll(CAMPI_RADICE_FACOLTATIVI);
        return ammessi;
    }

    /** Un archivio si presume leggibile se manca il suo indicatore. Se l'indicatore è falso, l'elenco è vuoto. */
    private static void verificaDisponibilitaArchivio(Map<String, Object> radice, String elenco) {
        String indicatore = elenco + "Disponibili";
        if (!radice.containsKey(indicatore)) {
            return;
        }
        Object disponibili = radice.get(indicatore);
        assertThat(disponibili).as("%s, se presente, deve essere true o false", indicatore)
            .isInstanceOf(Boolean.class);
        if (Boolean.FALSE.equals(disponibili)) {
            assertThat(oggetti(radice, elenco)).as("%s con l'archivio non leggibile", elenco).isEmpty();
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
