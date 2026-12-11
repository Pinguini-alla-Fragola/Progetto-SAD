package it.unina.picus.utenze.interno.applicazione;

import org.springframework.context.ApplicationContext;

/**
 * Giri della consegna degli inviti OPT eseguiti dal test, nel suo thread, invece di aspettare il controllo periodico:
 * lo stesso codice del giro svegliato al commit.
 */
public final class GiriInvitiOpt {

    /** Molto oltre i giri che serve a qualunque test: oltre, il giro non avanza e il test deve fallire. */
    private static final int GIRI_MASSIMI = 1_000;

    private GiriInvitiOpt() {
    }

    /**
     * Consegna gli inviti disponibili; se il giro si ferma al limite di inviti riparte, come fa il lavoro.
     *
     * @param contesto contesto dell'applicazione con la consegna degli inviti
     */
    public static void esegui(ApplicationContext contesto) {
        ConsegnaInvitiImportazioneOpt consegna = contesto.getBean(ConsegnaInvitiImportazioneOpt.class);
        for (int giri = 1; consegna.consegnaInAttesa(); giri++) {
            // il giro si è fermato al limite di inviti: la coda può averne altri
            if (giri >= GIRI_MASSIMI) {
                throw new AssertionError("Dopo " + GIRI_MASSIMI + " giri la coda dice ancora di avere inviti da"
                        + " consegnare: il giro non avanza");
            }
        }
    }
}
