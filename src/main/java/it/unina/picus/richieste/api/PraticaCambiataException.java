package it.unina.picus.richieste.api;

/**
 * Il comando partiva da una versione della pratica, o dello scambio di proposte, che non è più quella attuale
 * (STATE-105). A differenza degli altri conflitti il client riceve un codice proprio: la pagina va ricaricata.
 */
public class PraticaCambiataException extends ConflittoRichiestaException {
    private static final long serialVersionUID = 1L;

    /** Codice della risposta 409, distinto dal conflitto generico. */
    public static final String CODICE = "PRATICA_CAMBIATA";

    /** Crea il conflitto con il messaggio {@link VersioneVista#PRATICA_CAMBIATA}. */
    public PraticaCambiataException() {
        super(VersioneVista.PRATICA_CAMBIATA);
    }
}
