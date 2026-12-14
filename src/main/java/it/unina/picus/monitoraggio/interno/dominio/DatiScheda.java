package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.util.List;

/**
 * Dati di una scheda, già controllati da {@link RegoleScheda}, del primo invio o di una rettifica. L'operatore ha
 * inquadramento, figure professionali con le loro ore e attività; la OPT solo l'attività.
 *
 * @param inquadramento dati di nascita e inquadramento; assente per le OPT
 * @param figure figure professionali dell'operatore con le ore di ciascuna, nell'ordine dell'elenco del Banco; vuote
 *        per le OPT
 * @param attivita numeri dell'attività
 */
public record DatiScheda(Inquadramento inquadramento, List<OreFigura> figure, Attivita attivita) {

    /**
     * @param inquadramento dati di nascita e inquadramento; assente per le OPT
     * @param figure figure professionali con le loro ore; {@code null} vale come nessuna
     * @param attivita numeri dell'attività
     */
    public DatiScheda {
        figure = figure == null ? List.of() : List.copyOf(figure);
    }

    /** {@return le ore prestate nel trimestre, somma delle ore delle figure, con due decimali; assenti per le OPT} */
    public BigDecimal ore() {
        if (inquadramento == null) {
            return null;
        }
        return figure.stream().map(OreFigura::ore).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
    }
}
