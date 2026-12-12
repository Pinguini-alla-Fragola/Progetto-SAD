package it.unina.picus.comunicazioni.interno.dominio;

/**
 * Come si legge il testo di una comunicazione. Si registra all'invio e non si deduce mai dal testo: una comunicazione
 * scritta prima della barra di formattazione resta testo semplice anche se contiene segni come «1.» o «[Turno]:».
 */
public enum FormatoTesto {

    /** Testo semplice: paragrafi e a capo come sono scritti, nessun segno interpretato. */
    TESTO,

    /** Markdown scritto con la barra di formattazione del modulo delle comunicazioni. */
    MARKDOWN
}
