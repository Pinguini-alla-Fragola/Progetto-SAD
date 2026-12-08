package it.unina.picus.utenze.interno.applicazione;

/**
 * Esito negativo di un'operazione sulle passkey. Il motivo dice come rispondere al client; il messaggio non
 * contiene mai dati della richiesta, della credenziale né dello stato dell'account.
 */
public class PasskeyException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Motivo del rifiuto. */
    public enum Motivo {
        /** Accesso con passkey non riuscito, per qualunque causa: la risposta non distingue i casi. */
        ACCESSO_NON_RIUSCITO,
        /** La password di conferma non è corretta. */
        CONFERMA_IDENTITA,
        /** La risposta del dispositivo non ha superato la verifica di registrazione. */
        REGISTRAZIONE_NON_RIUSCITA,
        /** La sfida di registrazione manca, è scaduta o appartiene a un altro account. */
        SFIDA_NON_VALIDA,
        /** Il nome della passkey manca: serve per riconoscerla nell'elenco. */
        ETICHETTA_MANCANTE,
        /** Il nome della passkey non è ammesso. */
        ETICHETTA_NON_VALIDA,
        /** L'account ha già il numero massimo di passkey. */
        LIMITE_RAGGIUNTO,
        /** La passkey non esiste o non appartiene all'account. */
        NON_TROVATA,
        /** Le credenziali dell'account sono cambiate dopo l'apertura della sessione, che non è più valida. */
        SESSIONE_NON_VALIDA,
        /** Troppe conferme con la password in poco tempo. */
        TROPPI_TENTATIVI
    }

    private final Motivo motivo;

    /**
     * Crea l'eccezione.
     *
     * @param motivo motivo del rifiuto
     */
    public PasskeyException(Motivo motivo) {
        super(motivo.name(), null, false, false);
        this.motivo = motivo;
    }

    /** @return il motivo del rifiuto */
    public Motivo motivo() {
        return motivo;
    }
}
