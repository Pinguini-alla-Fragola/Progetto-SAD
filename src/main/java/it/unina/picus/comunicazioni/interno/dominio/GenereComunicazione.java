package it.unina.picus.comunicazioni.interno.dominio;

/** Genere di una comunicazione del Banco, scelto dal modulo con cui la invia. */
public enum GenereComunicazione {
    /** Comunicazione con oggetto e testo scritti dal Banco. */
    COMUNICAZIONE,
    /** Promemoria di rendicontazione preparato dal modello della pagina. */
    PROMEMORIA
}
