package it.unina.picus.utenze.web;

import java.text.ListFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Locale;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import it.unina.picus.utenze.interno.applicazione.AccessiPersistenti;

/** Login, manuale e informative mostrano la stessa durata usata per emettere il cookie del dispositivo. */
@ControllerAdvice(assignableTypes = {AreaController.class, AiutoController.class})
class DurataAccessoPersistente {

    private final String testo;

    DurataAccessoPersistente(AccessiPersistenti accessi) {
        testo = inItaliano(accessi.durata());
    }

    @ModelAttribute("durataAccessoPersistente")
    String testo() {
        return testo;
    }

    /** Il Max-Age del cookie è espresso in secondi interi. Usiamo i giorni solo per multipli di 24 ore. */
    static String inItaliano(Duration durata) {
        if (durata.getSeconds() == 0) {
            return "meno di un secondo";
        }
        if (durata.getSeconds() % Duration.ofDays(1).getSeconds() == 0) {
            return durata.toDays() == 1 ? "1 giorno" : durata.toDays() + " giorni";
        }
        var parti = new ArrayList<String>();
        if (durata.toHours() > 0) {
            parti.add(durata.toHours() == 1 ? "1 ora" : durata.toHours() + " ore");
        }
        if (durata.toMinutesPart() > 0) {
            parti.add(durata.toMinutesPart() == 1 ? "1 minuto" : durata.toMinutesPart() + " minuti");
        }
        if (durata.toSecondsPart() > 0) {
            parti.add(durata.toSecondsPart() == 1 ? "1 secondo" : durata.toSecondsPart() + " secondi");
        }
        return ListFormat.getInstance(Locale.ITALIAN, ListFormat.Type.STANDARD, ListFormat.Style.FULL).format(parti);
    }
}
