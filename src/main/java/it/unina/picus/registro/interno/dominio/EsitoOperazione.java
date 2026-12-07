package it.unina.picus.registro.interno.dominio;

/** Esito di un'operazione annotata, ricavato dallo stato della risposta HTTP. */
public enum EsitoOperazione {
    RIUSCITA("Riuscita"),
    /** Senza permessi, con credenziali errate, sessione scaduta o troppi tentativi. */
    NEGATA("Negata"),
    NON_VALIDA("Dati non validi"),
    CONFLITTO("In conflitto"),
    ERRORE("Errore");

    private final String etichetta;

    EsitoOperazione(String etichetta) {
        this.etichetta = etichetta;
    }

    /** @return nome dell'esito da mostrare */
    public String etichetta() {
        return etichetta;
    }

    /**
     * Esito corrispondente allo stato della risposta: 401, 403 e 429 negano, 409 e 412 segnalano un conflitto, gli
     * altri 4xx dati non validi, i 5xx un errore del server.
     *
     * @param stato stato HTTP della risposta
     * @return esito dell'operazione
     */
    public static EsitoOperazione daStato(int stato) {
        if (stato >= 500) {
            return ERRORE;
        }
        if (stato < 400) {
            return RIUSCITA;
        }
        return switch (stato) {
            case 401, 403, 429 -> NEGATA;
            case 409, 412 -> CONFLITTO;
            default -> NON_VALIDA;
        };
    }
}
