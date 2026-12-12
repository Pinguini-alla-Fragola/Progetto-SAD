package it.unina.picus.rendicontazione.comune;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;

/**
 * Lettura delle date e ore inserite nell'interfaccia, che indica sempre l'ora di Roma.
 *
 * <p>Il browser invia la data e l'ora così come sono state scritte, senza fuso: le converte il server, così l'istante
 * non dipende dal fuso del dispositivo. Un valore con fuso o con {@code Z} resta valido e si legge com'è.
 *
 * <p>Per l'ora che si ripete quando torna l'ora solare vale la prima occorrenza, ancora in ora legale, come in
 * {@link LocalDateTime#atZone}: l'interfaccia sceglie la stessa e reinvia con il fuso una scadenza salvata e non
 * modificata.
 */
public final class OraDiRoma {

    /** Fuso in cui l'interfaccia mostra e chiede date e orari. */
    public static final ZoneId FUSO = ZoneId.of("Europe/Rome");

    private OraDiRoma() {
    }

    /**
     * Legge un istante ISO-8601: con fuso o {@code Z} così com'è, senza fuso come ora di Roma.
     *
     * @param testo data e ora, per esempio {@code 2026-03-14T10:30} oppure {@code 2026-03-14T09:30:00Z}
     * @return l'istante corrispondente
     * @throws DateTimeParseException se il testo non è una data con orario, oppure se l'orario non esiste a Roma
     *         perché saltato dal passaggio all'ora legale
     */
    public static Instant leggi(String testo) {
        String valore = testo.strip();
        try {
            return OffsetDateTime.parse(valore).toInstant();
        } catch (DateTimeParseException senzaFuso) {
            LocalDateTime locale = LocalDateTime.parse(valore);
            ZonedDateTime aRoma = locale.atZone(FUSO);
            if (!aRoma.toLocalDateTime().equals(locale)) {
                throw new DateTimeParseException("Orario inesistente nel fuso di Roma", valore, 0);
            }
            return aRoma.toInstant();
        }
    }
}
