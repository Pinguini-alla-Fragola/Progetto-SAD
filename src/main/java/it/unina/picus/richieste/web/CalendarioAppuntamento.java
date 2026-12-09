package it.unina.picus.richieste.web;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;

/**
 * Evento iCalendar (RFC 5545) dell'appuntamento confermato, per «Aggiungi al calendario». Contiene solo quello che il
 * tagliando già mostra: misura, data e ora, luogo e referente, o il link dell'incontro a distanza. La durata non è
 * concordata: l'evento dura un'ora, come promemoria. Il file non dichiara {@code METHOD}: è un evento da importare, non
 * un messaggio iTIP (RFC 5546), che richiederebbe un organizzatore.
 */
final class CalendarioAppuntamento {

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);
    private static final Duration DURATA = Duration.ofHours(1);
    private static final int OTTETTI_PER_RIGA = 75;
    private static final String FINE_RIGA = "\r\n";

    private CalendarioAppuntamento() {
    }

    /**
     * @param richiestaId richiesta dell'appuntamento, che dà l'identificativo stabile dell'evento
     * @param nomeMisura misura erogata, nel titolo dell'evento
     * @param accordo accordo confermato dal Banco
     * @param adesso istante in cui il file viene creato
     * @return il file {@code .ics}, con le righe terminate da CRLF e piegate a 75 ottetti
     */
    static String evento(UUID richiestaId, String nomeMisura, DettagliAccordo accordo, Instant adesso) {
        var file = new StringBuilder();
        riga(file, "BEGIN:VCALENDAR");
        riga(file, "VERSION:2.0");
        riga(file, "PRODID:-//PICUS//Appuntamenti//IT");
        riga(file, "CALSCALE:GREGORIAN");
        riga(file, "BEGIN:VEVENT");
        riga(file, "UID:" + richiestaId + "@picus");
        riga(file, "DTSTAMP:" + UTC.format(adesso));
        switch (accordo) {
            case AccordoInPresenza presenza -> {
                orari(file, presenza.dataOra());
                riga(file, "SUMMARY:" + testo(nomeMisura));
                riga(file, "LOCATION:" + testo(presenza.luogo()));
                riga(file, "DESCRIPTION:" + testo("Referente sul posto: " + presenza.nomeReferente() + " "
                        + presenza.cognomeReferente() + ", telefono " + presenza.telefonoReferente()));
            }
            case AccordoADistanza distanza -> {
                orari(file, distanza.dataOra());
                riga(file, "SUMMARY:" + testo(nomeMisura));
                riga(file, "LOCATION:" + testo("A distanza"));
                riga(file, "DESCRIPTION:" + testo("Incontro a distanza: " + distanza.link()));
                riga(file, "URL:" + distanza.link().toASCIIString());
            }
        }
        riga(file, "END:VEVENT");
        riga(file, "END:VCALENDAR");
        return file.toString();
    }

    private static void orari(StringBuilder file, Instant inizio) {
        riga(file, "DTSTART:" + UTC.format(inizio));
        riga(file, "DTEND:" + UTC.format(inizio.plus(DURATA)));
    }

    /** Valore di tipo TEXT: barra rovescia, punto e virgola, virgola e a capo hanno la loro sequenza. */
    static String testo(String valore) {
        return valore.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n");
    }

    /** Aggiunge una riga piegata: oltre 75 ottetti continua sulla riga dopo, che comincia con uno spazio. */
    static void riga(StringBuilder file, String contenuto) {
        int ottetti = 0;
        // Lo spazio iniziale delle righe di continuazione conta: dopo la prima ne restano 74.
        int limite = OTTETTI_PER_RIGA;
        var caratteri = contenuto.codePoints().iterator();
        while (caratteri.hasNext()) {
            int carattere = caratteri.nextInt();
            int lunghezza = Character.toString(carattere).getBytes(StandardCharsets.UTF_8).length;
            if (ottetti + lunghezza > limite) {
                file.append(FINE_RIGA).append(' ');
                ottetti = 0;
                limite = OTTETTI_PER_RIGA - 1;
            }
            file.appendCodePoint(carattere);
            ottetti += lunghezza;
        }
        file.append(FINE_RIGA);
    }
}
