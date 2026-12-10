package it.unina.picus.utenze.interno.dominio;

import java.util.Map;

/** Sede o foto dell'OPT da correggere: indica il campo e il motivo, mai il valore inserito. */
public class SedeOptNonValidaException extends RuntimeException implements ErroreDiCampo {
    /** Nome del campo da correggere, senza il valore inserito. */
    private final String campo;

    /**
     * Crea l'eccezione per il campo indicato.
     *
     * @param campo nome del campo da correggere
     * @param messaggio motivo da mostrare all'OPT
     */
    public SedeOptNonValidaException(String campo, String messaggio) {
        super(messaggio);
        this.campo = campo;
    }

    /**
     * Restituisce il campo da correggere.
     *
     * @return nome del campo
     */
    public String campo() {
        return campo;
    }

    @Override
    public Map<String, String> campi() {
        return Map.of(campo, getMessage());
    }
}
