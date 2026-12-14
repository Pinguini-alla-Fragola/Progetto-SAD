package it.unina.picus.rendicontazione.dominio;

import java.util.UUID;

/**
 * Esito del primo invio se l'account ha già registrato una scheda nello stesso periodo. Il messaggio non espone i
 * dati della scheda registrata: la risposta la allega solo al suo titolare, che è chi l'ha inviata.
 */
public final class SchedaGiaInviataException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final UUID autoreId;
    private final transient Trimestre trimestre;

    /**
     * @param autoreId account che ha già inviato la scheda
     * @param trimestre trimestre della scheda già registrata
     */
    public SchedaGiaInviataException(UUID autoreId, Trimestre trimestre) {
        super("Hai già inviato la scheda di questo trimestre: aprila dall'elenco delle schede inviate.");
        this.autoreId = autoreId;
        this.trimestre = trimestre;
    }

    /** {@return l'account che ha già inviato la scheda} */
    public UUID autoreId() {
        return autoreId;
    }

    /** {@return il trimestre della scheda già registrata} */
    public Trimestre trimestre() {
        return trimestre;
    }
}
