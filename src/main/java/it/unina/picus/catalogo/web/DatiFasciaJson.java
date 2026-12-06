package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Ricorrenza;
import it.unina.picus.catalogo.interno.dominio.DatiFasciaNonValidiException;
import it.unina.picus.shared.Errori;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Corpo JSON di una fascia. Giorni, orari e date restano testi fino alla conversione qui sotto, così un formato
 * sbagliato ha un messaggio proprio, distinto da un valore che non è un testo. Un campo assente o {@code null}
 * resta vuoto: lo segnalano le regole del dominio, che verificano anche la coerenza tra i campi.
 *
 * @param ricorrenza cadenza della fascia
 * @param giorni giorni della cadenza settimanale, da {@code LUNEDI} a {@code DOMENICA}
 * @param oraInizio orario di inizio {@code HH:mm}, in ora di Roma
 * @param oraFine orario di fine {@code HH:mm}, in ora di Roma
 * @param modalita modalità di erogazione
 * @param dal primo giorno di validità {@code AAAA-MM-GG}
 * @param al ultimo giorno di validità {@code AAAA-MM-GG}, facoltativo
 */
@JsonRigoroso(campo = "fascia", messaggio = "Usa soltanto i campi della fascia")
record DatiFasciaJson(
        @FormatoJson(DatiFasciaJson.MESSAGGIO_RICORRENZA) Ricorrenza ricorrenza,
        @FormatoJson(DatiFasciaJson.MESSAGGIO_GIORNI) List<String> giorni,
        @FormatoJson(DatiFasciaJson.MESSAGGIO_ORARIO) String oraInizio,
        @FormatoJson(DatiFasciaJson.MESSAGGIO_ORARIO) String oraFine,
        @FormatoJson(DatiFasciaJson.MESSAGGIO_MODALITA) Modalita modalita,
        @FormatoJson(DatiFasciaJson.MESSAGGIO_DATA) String dal,
        @FormatoJson(DatiFasciaJson.MESSAGGIO_DATA) String al) {

    static final String MESSAGGIO_RICORRENZA = "Scegli GIORNALIERA, SETTIMANALE, MENSILE o TRIMESTRALE";
    static final String MESSAGGIO_GIORNI = "Indica i giorni da LUNEDI a DOMENICA, senza ripetizioni";
    static final String MESSAGGIO_ORARIO = "Indica un orario nel formato HH:mm";
    static final String MESSAGGIO_MODALITA = "Scegli IN_PRESENZA o A_DISTANZA";
    static final String MESSAGGIO_DATA = "Indica una data esistente nel formato AAAA-MM-GG";

    private static final Pattern FORMATO_ORARIO = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final Pattern FORMATO_DATA = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    /**
     * Converte giorni, orari e date nei dati della fascia, da validare poi nel dominio.
     *
     * @return dati della fascia con i campi ricevuti
     * @throws DatiFasciaNonValidiException se giorni, orari o date non hanno il formato previsto
     */
    DatiFascia dati() {
        Errori errori = new Errori();
        DatiFascia dati = new DatiFascia(ricorrenza, giorniScelti(errori), orario("oraInizio", oraInizio, errori),
                orario("oraFine", oraFine, errori), modalita, data("dal", dal, errori), data("al", al, errori));
        if (!errori.vuoto()) {
            throw new DatiFasciaNonValidiException(errori.perCampo());
        }
        return dati;
    }

    private Set<DayOfWeek> giorniScelti(Errori errori) {
        Set<DayOfWeek> scelti = EnumSet.noneOf(DayOfWeek.class);
        if (giorni == null) {
            return scelti;
        }
        for (String nome : giorni) {
            Optional<DayOfWeek> giorno = FasciaJson.giorno(nome);
            if (giorno.isEmpty() || !scelti.add(giorno.get())) {
                errori.aggiungi("giorni", MESSAGGIO_GIORNI);
                return scelti;
            }
        }
        return scelti;
    }

    private static LocalTime orario(String campo, String valore, Errori errori) {
        if (valore == null) {
            return null;
        }
        if (!FORMATO_ORARIO.matcher(valore).matches()) {
            errori.aggiungi(campo, MESSAGGIO_ORARIO);
            return null;
        }
        return LocalTime.parse(valore, FasciaJson.ORARIO);
    }

    private static LocalDate data(String campo, String valore, Errori errori) {
        if (valore == null) {
            return null;
        }
        Optional<LocalDate> data = FORMATO_DATA.matcher(valore).matches() ? esistente(valore) : Optional.empty();
        if (data.isEmpty()) {
            errori.aggiungi(campo, MESSAGGIO_DATA);
        }
        return data.orElse(null);
    }

    /** Data nel formato giusto; vuota se non esiste nel calendario, per esempio il 30 febbraio. */
    private static Optional<LocalDate> esistente(String valore) {
        try {
            return Optional.of(LocalDate.parse(valore));
        } catch (DateTimeParseException ex) {
            return Optional.empty();
        }
    }
}
