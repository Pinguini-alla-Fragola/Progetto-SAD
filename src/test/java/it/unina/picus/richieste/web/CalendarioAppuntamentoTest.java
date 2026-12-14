package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;

/** File {@code .ics} di «Aggiungi al calendario»: campi dell'evento, sequenze di escape e righe piegate (RFC 5545). */
@Tag("unit")
@DisplayName("Evento di calendario dell'appuntamento confermato")
class CalendarioAppuntamentoTest {

    private static final UUID RICHIESTA = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");
    private static final Instant DATA = Instant.parse("2027-01-15T10:00:00Z");
    private static final Instant ADESSO = Instant.parse("2026-12-09T13:00:00Z");

    @Test
    @DisplayName("In presenza: orario di un'ora in UTC, luogo e referente come sul tagliando")
    void inPresenza() {
        String file = CalendarioAppuntamento.evento(RICHIESTA, "Sostegno psicologico",
                new AccordoInPresenza(DATA, "Sede di esempio, via Roma 10", "Nome", "Cognome", "+39 000 0000000"),
                ADESSO);

        assertThat(file).startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n")
                .endsWith("END:VEVENT\r\nEND:VCALENDAR\r\n")
                .contains("UID:" + RICHIESTA + "@picus\r\n",
                        "DTSTAMP:20261209T130000Z\r\n",
                        "DTSTART:20270115T100000Z\r\n",
                        "DTEND:20270115T110000Z\r\n",
                        "SUMMARY:Sostegno psicologico\r\n",
                        "LOCATION:Sede di esempio\\, via Roma 10\r\n",
                        "DESCRIPTION:Referente sul posto: Nome Cognome\\, telefono +39 000 0000000\r\n")
                .doesNotContain("URL:")
                .as("un evento da importare, non un messaggio iTIP senza organizzatore")
                .doesNotContain("METHOD:");
    }

    @Test
    @DisplayName("A distanza: il luogo dice «A distanza» e il link va nella descrizione e nell'URL")
    void aDistanza() {
        String file = CalendarioAppuntamento.evento(RICHIESTA, "Accoglienza",
                new AccordoADistanza(DATA, URI.create("https://incontri.example/stanza")), ADESSO);

        assertThat(file).contains("LOCATION:A distanza\r\n",
                        "DESCRIPTION:Incontro a distanza: https://incontri.example/stanza\r\n",
                        "URL:https://incontri.example/stanza\r\n")
                .doesNotContain("Referente");
    }

    @Test
    @DisplayName("Barra rovescia, punto e virgola, virgola e a capo diventano le sequenze del tipo TEXT")
    void escapeDelTesto() {
        assertThat(CalendarioAppuntamento.testo("a\\b;c,d\ne\r\nf")).isEqualTo("a\\\\b\\;c\\,d\\ne\\nf");
    }

    @Test
    @DisplayName("Le righe oltre 75 ottetti continuano con uno spazio, senza spezzare un carattere accentato")
    void righePiegate() {
        var file = new StringBuilder();
        String lungo = "DESCRIPTION:" + "è".repeat(60);

        CalendarioAppuntamento.riga(file, lungo);

        String[] righe = file.toString().split("\r\n");
        assertThat(righe).as("la riga è stata piegata").hasSizeGreaterThan(1);
        assertThat(Arrays.stream(righe).mapToInt(r -> r.getBytes(StandardCharsets.UTF_8).length))
                .allMatch(ottetti -> ottetti <= 75);
        assertThat(Arrays.stream(righe).skip(1)).allMatch(r -> r.startsWith(" "));
        assertThat(String.join("", Arrays.stream(righe).map(r -> r.startsWith(" ") ? r.substring(1) : r).toList()))
                .as("ricomposta, la riga è quella di partenza").isEqualTo(lungo);
    }
}
