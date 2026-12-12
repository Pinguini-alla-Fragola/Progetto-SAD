package it.unina.picus.utenze.interno.dominio;

import java.util.Arrays;
import java.util.Optional;

/**
 * Temi dell'interfaccia che un account può scegliere: i colori di PICUS. Ogni tema si vede chiaro, scuro o automatico
 * secondo l'{@link AspettoInterfaccia}, scelto a parte. È l'unico elenco dei temi: API e pagine lo leggono da qui e il
 * database controlla solo la forma del codice, quindi un tema nuovo si aggiunge con una costante e con i suoi colori
 * nei fogli di stile.
 */
public enum TemaInterfaccia {

    /** Tema predefinito, blu e arancio: i colori storici di PICUS. */
    PINGUINI_ALLA_FRAGOLA("Pinguini alla Fragola"),
    /** Verde e arancio, i colori del Banco Alimentare della Campania, senza il suo logo. */
    BANCO_ALIMENTARE("Banco Alimentare della Campania");

    /** Tema di chi non ne ha scelto uno. */
    public static final TemaInterfaccia PREDEFINITO = PINGUINI_ALLA_FRAGOLA;

    private final String etichetta;

    TemaInterfaccia(String etichetta) {
        this.etichetta = etichetta;
    }

    /** @return nome del tema mostrato all'utente */
    public String etichetta() {
        return etichetta;
    }

    /**
     * Tema con questo codice esatto: maiuscole e minuscole contano, come per gli altri codici delle API.
     *
     * @param codice codice ricevuto, anche {@code null}
     * @return il tema, oppure vuoto se il codice non è nell'elenco
     */
    public static Optional<TemaInterfaccia> conCodice(String codice) {
        return Arrays.stream(values()).filter(tema -> tema.name().equals(codice)).findFirst();
    }
}
