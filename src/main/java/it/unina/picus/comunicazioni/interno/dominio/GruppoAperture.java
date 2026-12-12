package it.unina.picus.comunicazioni.interno.dominio;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Gruppo del riepilogo delle aperture: mese d'invio nell'ora di Roma e genere della comunicazione. I solleciti
 * rientrano nel genere della comunicazione che ricordano.
 *
 * @param mese primo giorno del mese d'invio
 * @param genere comunicazione o promemoria
 */
public record GruppoAperture(LocalDate mese, GenereComunicazione genere) {

    public GruppoAperture {
        Objects.requireNonNull(genere, "genere");
        mese = Objects.requireNonNull(mese, "mese").withDayOfMonth(1);
    }
}
