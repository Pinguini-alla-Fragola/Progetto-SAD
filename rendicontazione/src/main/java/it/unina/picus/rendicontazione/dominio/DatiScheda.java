package it.unina.picus.rendicontazione.dominio;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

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

    /**
     * Confronta i valori dichiarati: gli importi valgono per il loro valore, senza contare gli zeri dopo la virgola
     * che il database aggiunge, così {@code 18.4} e {@code 18.40} sono la stessa dichiarazione. Il nome delle figure
     * non conta: il Banco lo può cambiare senza che la scheda cambi.
     *
     * @param altri dati da confrontare
     * @return se le due schede dichiarano gli stessi valori
     */
    public boolean stessiValori(DatiScheda altri) {
        return altri != null && stesseFigure(figure, altri.figure) && attivita.equals(altri.attivita)
                && stessoInquadramento(inquadramento, altri.inquadramento);
    }

    private static boolean stesseFigure(List<OreFigura> une, List<OreFigura> altre) {
        if (une.size() != altre.size()) {
            return false;
        }
        for (int indice = 0; indice < une.size(); indice++) {
            OreFigura una = une.get(indice);
            OreFigura altra = altre.get(indice);
            if (!una.figura().equals(altra.figura()) || !stessoImporto(una.ore(), altra.ore())) {
                return false;
            }
        }
        return true;
    }

    private static boolean stessoInquadramento(Inquadramento uno, Inquadramento due) {
        if (uno == null || due == null) {
            return uno == due;
        }
        return Objects.equals(uno.luogoNascita(), due.luogoNascita())
                && Objects.equals(uno.dataNascita(), due.dataNascita())
                && uno.contratto() == due.contratto()
                && uno.livello() == due.livello() && stessoImporto(uno.costoOrario(), due.costoOrario());
    }

    private static boolean stessoImporto(BigDecimal uno, BigDecimal due) {
        return uno == null || due == null ? uno == due : uno.compareTo(due) == 0;
    }
}
