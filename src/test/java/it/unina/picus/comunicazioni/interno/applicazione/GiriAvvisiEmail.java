package it.unina.picus.comunicazioni.interno.applicazione;

import org.springframework.context.ApplicationContext;

/**
 * Giri del lavoro di consegna degli avvisi email eseguiti dal test, nel suo thread, invece di aspettare il controllo
 * periodico: lo stesso codice del giro svegliato al commit, con l'orologio del contesto.
 */
public final class GiriAvvisiEmail {

    private GiriAvvisiEmail() {
    }

    /**
     * Esegue un giro completo: se si ferma al limite di avvisi per ciclo riparte, come fa il lavoro.
     *
     * @param contesto contesto dell'applicazione con il lavoro di consegna
     */
    public static void esegui(ApplicationContext contesto) {
        ConsegnaAvvisiEmail consegna = contesto.getBean(ConsegnaAvvisiEmail.class);
        while (consegna.consegnaDovuti()) {
            // il giro si è fermato al limite di avvisi: la coda può averne altri dovuti
        }
    }
}
