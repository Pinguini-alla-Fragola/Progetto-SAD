package it.unina.picus.rendicontazione.dominio;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Dati di una scheda, già controllati da {@link RegoleScheda}, del primo invio o di una rettifica. L'operatore ha
 * inquadramento, ore e attività; la OPT solo l'attività.
 *
 * @param inquadramento dati di nascita e inquadramento; assente per le OPT
 * @param ore ore prestate nel trimestre, con al massimo due decimali; assenti per le OPT
 * @param attivita numeri dell'attività
 */
public record DatiScheda(Inquadramento inquadramento, BigDecimal ore, Attivita attivita) {

    /**
     * Confronta i valori dichiarati: gli importi valgono per il loro valore, senza contare gli zeri dopo la virgola
     * che il database aggiunge, così {@code 18.4} e {@code 18.40} sono la stessa dichiarazione.
     *
     * @param altri dati da confrontare
     * @return se le due schede dichiarano gli stessi valori
     */
    public boolean stessiValori(DatiScheda altri) {
        return altri != null && stessoImporto(ore, altri.ore) && attivita.equals(altri.attivita)
                && stessoInquadramento(inquadramento, altri.inquadramento);
    }

    private static boolean stessoInquadramento(Inquadramento uno, Inquadramento due) {
        if (uno == null || due == null) {
            return uno == due;
        }
        return Objects.equals(uno.luogoNascita(), due.luogoNascita())
                && Objects.equals(uno.dataNascita(), due.dataNascita())
                && uno.tipologia() == due.tipologia() && uno.contratto() == due.contratto()
                && uno.livello() == due.livello() && stessoImporto(uno.costoOrario(), due.costoOrario());
    }

    private static boolean stessoImporto(BigDecimal uno, BigDecimal due) {
        return uno == null || due == null ? uno == due : uno.compareTo(due) == 0;
    }
}
