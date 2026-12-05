package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Ricorrenza;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/**
 * Rappresentazione JSON di una fascia: giorni con i nomi italiani in ordine ISO e orari {@code HH:mm}.
 *
 * @param id identificativo della fascia
 * @param misuraId misura offerta
 * @param ricorrenza cadenza
 * @param giorni giorni della cadenza settimanale, vuoto per le altre
 * @param oraInizio orario di inizio {@code HH:mm}
 * @param oraFine orario di fine {@code HH:mm}
 * @param modalita modalità di erogazione
 * @param dal primo giorno di validità
 * @param al ultimo giorno di validità, oppure {@code null}
 */
record FasciaJson(long id, long misuraId, Ricorrenza ricorrenza, List<String> giorni, String oraInizio,
        String oraFine, Modalita modalita, LocalDate dal, LocalDate al) {

    /** Formato degli orari nel corpo e nella risposta. */
    static final DateTimeFormatter ORARIO = DateTimeFormatter.ofPattern("HH:mm");

    /** Nomi dei giorni nell'ordine di {@link DayOfWeek}, dal lunedì alla domenica. */
    private static final List<String> NOMI_GIORNI =
            List.of("LUNEDI", "MARTEDI", "MERCOLEDI", "GIOVEDI", "VENERDI", "SABATO", "DOMENICA");

    /**
     * Converte la fascia del contratto nella sua rappresentazione JSON.
     *
     * @param fascia fascia salvata
     * @return rappresentazione con giorni ordinati
     */
    static FasciaJson di(Fascia fascia) {
        DatiFascia dati = fascia.dati();
        return new FasciaJson(fascia.id(), fascia.misuraId(), dati.ricorrenza(),
                dati.giorni().stream().sorted().map(FasciaJson::nome).toList(),
                orario(dati.oraInizio()), orario(dati.oraFine()), dati.modalita(), dati.dal(), dati.al());
    }

    /**
     * Riconosce il nome di un giorno della settimana.
     *
     * @param nome nome italiano in maiuscolo e senza accenti, per esempio {@code LUNEDI}
     * @return giorno corrispondente, vuoto se il nome non è previsto
     */
    static Optional<DayOfWeek> giorno(String nome) {
        int indice = NOMI_GIORNI.indexOf(nome);
        return indice < 0 ? Optional.empty() : Optional.of(DayOfWeek.of(indice + 1));
    }

    private static String nome(DayOfWeek giorno) {
        return NOMI_GIORNI.get(giorno.getValue() - 1);
    }

    private static String orario(LocalTime orario) {
        return orario.format(ORARIO);
    }
}
