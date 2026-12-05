package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Ricorrenza;
import it.unina.picus.catalogo.interno.dominio.DatiFasciaNonValidiException;
import tools.jackson.databind.JsonNode;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Legge il corpo JSON di una fascia. Controlla soltanto forma e tipo dei campi, con un messaggio per ciascuno e
 * senza riportare i valori ricevuti; un campo assente o {@code null} resta vuoto e lo segnalano le regole del
 * dominio, che verificano anche la coerenza tra i campi.
 */
final class LettoreFascia {
    private static final Set<String> CAMPI = Set.of("ricorrenza", "giorni", "oraInizio", "oraFine", "modalita",
            "dal", "al");
    private static final Pattern ORARIO = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final Pattern DATA = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final String MESSAGGIO_ORARIO = "Indica un orario nel formato HH:mm";
    private static final String MESSAGGIO_DATA = "Indica una data esistente nel formato AAAA-MM-GG";
    private static final String MESSAGGIO_GIORNI = "Indica i giorni da LUNEDI a DOMENICA, senza ripetizioni";

    private final JsonNode corpo;
    private final Map<String, String> errori = new LinkedHashMap<>();

    private LettoreFascia(JsonNode corpo) {
        this.corpo = corpo;
    }

    /**
     * Converte il corpo nei dati della fascia, da validare poi nel dominio.
     *
     * @param corpo albero JSON ricevuto, oppure {@code null} se il corpo era vuoto
     * @return dati con i campi riconosciuti
     * @throws DatiFasciaNonValidiException se il corpo non è un oggetto con i soli campi della fascia o un campo
     *         ha forma o tipo non validi
     */
    static DatiFascia leggi(JsonNode corpo) {
        if (corpo == null || !corpo.isObject() || !CAMPI.containsAll(corpo.propertyNames())) {
            throw new DatiFasciaNonValidiException(Map.of("fascia", "Usa soltanto i campi della fascia"));
        }
        return new LettoreFascia(corpo).dati();
    }

    private DatiFascia dati() {
        DatiFascia dati = new DatiFascia(
                scelta("ricorrenza", Ricorrenza.class, "Scegli GIORNALIERA, SETTIMANALE, MENSILE o TRIMESTRALE"),
                giorni(), orario("oraInizio"), orario("oraFine"),
                scelta("modalita", Modalita.class, "Scegli IN_PRESENZA o A_DISTANZA"),
                data("dal"), data("al"));
        if (!errori.isEmpty()) {
            throw new DatiFasciaNonValidiException(errori);
        }
        return dati;
    }

    private <E extends Enum<E>> E scelta(String campo, Class<E> tipo, String messaggio) {
        String valore = testo(campo, messaggio);
        if (valore == null) {
            return null;
        }
        try {
            return Enum.valueOf(tipo, valore);
        } catch (IllegalArgumentException ex) {
            errori.put(campo, messaggio);
            return null;
        }
    }

    private Set<DayOfWeek> giorni() {
        JsonNode nodo = corpo.path("giorni");
        Set<DayOfWeek> giorni = EnumSet.noneOf(DayOfWeek.class);
        if (nodo.isMissingNode() || nodo.isNull()) {
            return giorni;
        }
        if (!nodo.isArray()) {
            errori.put("giorni", MESSAGGIO_GIORNI);
            return giorni;
        }
        for (JsonNode elemento : nodo) {
            Optional<DayOfWeek> giorno = elemento.isString() ? FasciaJson.giorno(elemento.stringValue())
                    : Optional.empty();
            if (giorno.isEmpty() || !giorni.add(giorno.get())) {
                errori.put("giorni", MESSAGGIO_GIORNI);
                break;
            }
        }
        return giorni;
    }

    private LocalTime orario(String campo) {
        String valore = testo(campo, MESSAGGIO_ORARIO);
        if (valore == null) {
            return null;
        }
        if (!ORARIO.matcher(valore).matches()) {
            errori.put(campo, MESSAGGIO_ORARIO);
            return null;
        }
        return LocalTime.parse(valore, FasciaJson.ORARIO);
    }

    private LocalDate data(String campo) {
        String valore = testo(campo, MESSAGGIO_DATA);
        if (valore == null) {
            return null;
        }
        if (!DATA.matcher(valore).matches()) {
            errori.put(campo, MESSAGGIO_DATA);
            return null;
        }
        try {
            return LocalDate.parse(valore);
        } catch (DateTimeParseException ex) {
            errori.put(campo, MESSAGGIO_DATA);
            return null;
        }
    }

    /** Testo del campo; {@code null} se assente, nullo o di un altro tipo, registrando in quel caso l'errore. */
    private String testo(String campo, String messaggio) {
        JsonNode nodo = corpo.path(campo);
        if (nodo.isMissingNode() || nodo.isNull()) {
            return null;
        }
        if (!nodo.isString()) {
            errori.put(campo, messaggio);
            return null;
        }
        return nodo.stringValue();
    }
}
