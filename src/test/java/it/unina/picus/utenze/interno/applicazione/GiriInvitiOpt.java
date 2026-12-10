package it.unina.picus.utenze.interno.applicazione;

import org.springframework.context.ApplicationContext;

/**
 * Giri della consegna degli inviti OPT eseguiti dal test, nel suo thread, invece di aspettare il controllo periodico:
 * lo stesso codice del giro svegliato al commit.
 */
public final class GiriInvitiOpt {

    private GiriInvitiOpt() {
    }

    /**
     * Consegna gli inviti disponibili; se il giro si ferma al limite di inviti riparte, come fa il lavoro.
     *
     * @param contesto contesto dell'applicazione con la consegna degli inviti
     */
    public static void esegui(ApplicationContext contesto) {
        ConsegnaInvitiImportazioneOpt consegna = contesto.getBean(ConsegnaInvitiImportazioneOpt.class);
        while (consegna.consegnaInAttesa()) {
            // il giro si è fermato al limite di inviti: la coda può averne altri disponibili
        }
    }
}
