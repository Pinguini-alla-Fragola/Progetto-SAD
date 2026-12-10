package it.unina.picus.richieste.interno.dominio;

/**
 * Motivi per cui, durante la ricerca dell'erogatore, un comando non è ancora possibile. Ogni motivo ha il messaggio
 * del conflitto restituito al comando e il suggerimento mostrato accanto al comando disattivato.
 */
public enum BloccoRicerca {
    /** Un erogatore interpellato non ha ancora risposto. */
    CONTATTO_IN_ATTESA("Un contatto è ancora in attesa di risposta", "Attendi la risposta al contatto ancora aperto."),
    /** Almeno un'opzione compatibile, compresa quella a distanza, non ha come ultimo esito un diniego. */
    OPZIONI_DA_VALUTARE("Restano opzioni compatibili da valutare",
            "Valuta tutte le opzioni compatibili, comprese quelle a distanza, prima del rifiuto definitivo."),
    /** Il Centro PICUS a distanza si interpella solo dopo il diniego di tutti gli erogatori locali. */
    LOCALI_DA_VALUTARE("Valutare prima la disponibilità degli erogatori locali",
            "Si sblocca dopo aver sentito gli erogatori locali.");

    private final String messaggio;
    private final String suggerimento;

    BloccoRicerca(String messaggio, String suggerimento) {
        this.messaggio = messaggio;
        this.suggerimento = suggerimento;
    }

    /** {@return messaggio del conflitto restituito al comando} */
    public String messaggio() {
        return messaggio;
    }

    /** {@return frase mostrata a chi vede il comando disattivato} */
    public String suggerimento() {
        return suggerimento;
    }
}
