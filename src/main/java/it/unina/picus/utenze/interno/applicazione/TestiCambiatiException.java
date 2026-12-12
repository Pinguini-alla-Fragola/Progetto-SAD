package it.unina.picus.utenze.interno.applicazione;

/**
 * Un consenso è arrivato su una versione dei testi diversa da quella in vigore (#262): la pagina era aperta su testi
 * poi cambiati. Il consenso non si registra; chi sceglie rilegge i testi e sceglie di nuovo.
 */
public class TestiCambiatiException extends RuntimeException {

    /** Codice dell'errore nelle risposte delle API. */
    public static final String CODICE = "TESTI_CAMBIATI";

    /** Messaggio per chi sceglie. */
    public static final String MESSAGGIO = "I testi sono cambiati da quando hai aperto la pagina: rileggili e scegli "
            + "di nuovo.";

    public TestiCambiatiException() {
        super(MESSAGGIO);
    }
}
