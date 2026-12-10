package it.unina.picus.shared.operazioni;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.springframework.http.HttpMethod;

/**
 * Un comando HTTP che il registro delle operazioni annota: metodo e percorso, codice e nome dell'operazione e, se
 * serve, la variabile del percorso con l'identificativo della risorsa coinvolta. Ogni modulo dichiara i propri comandi
 * con {@link OperazioniTracciate}; più comandi possono avere lo stesso codice, per esempio il login da modulo e quello
 * JSON.
 *
 * <p>La risorsa si indica solo per variabili che contengono identificativi, con la loro forma: un token o un link
 * monouso nel percorso non va mai indicato.</p>
 *
 * @param gruppo gruppo in cui l'operazione compare nel registro
 * @param codice codice stabile dell'operazione, in maiuscolo con trattini bassi
 * @param etichetta nome dell'operazione da mostrare
 * @param metodo metodo HTTP del comando
 * @param percorso modello del percorso, per esempio {@code /api/richieste/{id}/annullamento}
 * @param tracciamento quando e per chi la voce si scrive
 * @param risorsa variabile del percorso da annotare come risorsa, con la sua forma; {@code null} per nessuna
 */
public record OperazioneTracciata(GruppoOperazioni gruppo, String codice, String etichetta, HttpMethod metodo,
        String percorso, Tracciamento tracciamento, Risorsa risorsa) {

    private static final Pattern FORMA_CODICE = Pattern.compile("[A-Z][A-Z_]{1,59}");

    public OperazioneTracciata {
        Objects.requireNonNull(gruppo, "gruppo");
        Objects.requireNonNull(etichetta, "etichetta");
        Objects.requireNonNull(metodo, "metodo");
        Objects.requireNonNull(percorso, "percorso");
        Objects.requireNonNull(tracciamento, "tracciamento");
        if (codice == null || !FORMA_CODICE.matcher(codice).matches()) {
            throw new IllegalArgumentException("Codice dell'operazione non valido: " + codice);
        }
        if (risorsa != null && !percorso.contains("{" + risorsa.variabile() + "}")) {
            throw new IllegalArgumentException(
                    "La variabile " + risorsa.variabile() + " non è nel percorso " + percorso);
        }
    }

    /**
     * Comando di un utente autenticato: senza una sessione la richiesta viene respinta e non si annota.
     *
     * @param gruppo gruppo dell'operazione
     * @param codice codice stabile dell'operazione
     * @param etichetta nome da mostrare
     * @param metodo metodo HTTP
     * @param percorso modello del percorso
     * @return operazione senza risorsa
     */
    public static OperazioneTracciata comando(GruppoOperazioni gruppo, String codice, String etichetta,
            HttpMethod metodo, String percorso) {
        return new OperazioneTracciata(gruppo, codice, etichetta, metodo, percorso, Tracciamento.CON_SESSIONE, null);
    }

    /**
     * La stessa operazione con l'identificativo della risorsa letto dal percorso.
     *
     * @param variabile nome della variabile del percorso, che deve contenere solo un identificativo
     * @param forma forma dell'identificativo, la stessa che il controller accetta
     * @return copia dell'operazione con la risorsa
     */
    public OperazioneTracciata conRisorsa(String variabile, FormaRisorsa forma) {
        return new OperazioneTracciata(gruppo, codice, etichetta, metodo, percorso, tracciamento,
                new Risorsa(variabile, forma));
    }

    /**
     * Identificativo della risorsa coinvolta, letto dalle variabili del percorso.
     *
     * @param variabili variabili del percorso della richiesta
     * @return identificativo in forma canonica; {@code null} se l'operazione non indica risorse o se il valore non ha
     *         la forma dichiarata
     */
    public String risorsaDa(Map<String, String> variabili) {
        return risorsa == null ? null : risorsa.forma().normalizza(variabili.get(risorsa.variabile()));
    }

    /**
     * La stessa operazione annotata anche senza sessione, per i comandi pubblici: recupero della password e
     * attivazione. Questi percorsi hanno già un limite per indirizzo IP, così un'ondata di richieste anonime non
     * riempie il registro.
     *
     * @return copia dell'operazione
     */
    public OperazioneTracciata ancheSenzaSessione() {
        return new OperazioneTracciata(gruppo, codice, etichetta, metodo, percorso,
                Tracciamento.ANCHE_SENZA_SESSIONE, risorsa);
    }

    /**
     * La stessa operazione come accesso: riesce solo se la richiesta termina con una nuova autenticazione, e l'account
     * annotato è quello appena autenticato. Un accesso non riuscito non annota l'email digitata.
     *
     * @return copia dell'operazione
     */
    public OperazioneTracciata accesso() {
        return new OperazioneTracciata(gruppo, codice, etichetta, metodo, percorso, Tracciamento.ACCESSO, risorsa);
    }

    /**
     * Variabile del percorso che contiene l'identificativo della risorsa.
     *
     * @param variabile nome della variabile
     * @param forma forma dell'identificativo
     */
    public record Risorsa(String variabile, FormaRisorsa forma) {

        public Risorsa {
            Objects.requireNonNull(variabile, "variabile");
            Objects.requireNonNull(forma, "forma");
        }
    }

    /** Quando si scrive la voce e quale account indica. */
    public enum Tracciamento {
        /** Solo con un utente autenticato, che è l'account annotato. */
        CON_SESSIONE,
        /** Sempre; l'account è quello della sessione, se c'è. */
        ANCHE_SENZA_SESSIONE,
        /** Sempre; l'account è quello appena autenticato, se l'accesso riesce. */
        ACCESSO
    }
}
