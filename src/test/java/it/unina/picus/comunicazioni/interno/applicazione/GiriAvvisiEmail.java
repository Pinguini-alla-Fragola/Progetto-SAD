package it.unina.picus.comunicazioni.interno.applicazione;

import org.springframework.context.ApplicationContext;

/**
 * Giri del lavoro di consegna degli avvisi email eseguiti dal test, nel suo thread, invece di aspettare il controllo
 * periodico: lo stesso codice del giro svegliato al commit, con l'orologio del contesto.
 */
public final class GiriAvvisiEmail {

    /** Molto oltre i giri che serve a qualunque test: oltre, il giro non avanza e il test deve fallire. */
    private static final int GIRI_MASSIMI = 1_000;

    private GiriAvvisiEmail() {
    }

    /**
     * Esegue un giro completo: se si ferma al limite di avvisi per ciclo riparte, come fa il lavoro.
     *
     * @param contesto contesto dell'applicazione con il lavoro di consegna
     */
    public static void esegui(ApplicationContext contesto) {
        ConsegnaAvvisiEmail consegna = contesto.getBean(ConsegnaAvvisiEmail.class);
        for (int giri = 1; consegna.consegnaDovuti(); giri++) {
            // il giro si è fermato al limite di avvisi: la coda può averne altri
            if (giri >= GIRI_MASSIMI) {
                throw new AssertionError("Dopo " + GIRI_MASSIMI + " giri la coda dice ancora di avere avvisi da"
                        + " consegnare: il giro non avanza");
            }
        }
    }
}
