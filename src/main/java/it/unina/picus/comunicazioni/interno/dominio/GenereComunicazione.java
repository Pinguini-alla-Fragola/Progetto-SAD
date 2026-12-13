package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;

/** Genere di una comunicazione del Banco, scelto dal modulo con cui la invia. */
public enum GenereComunicazione {
    /** Comunicazione con oggetto e testo scritti dal Banco. */
    COMUNICAZIONE,
    /** Promemoria di rendicontazione preparato dal modello della pagina. */
    PROMEMORIA;

    /**
     * Tipo della notifica in app che i destinatari ricevono per una comunicazione di questo genere.
     *
     * @return {@link TipoAvviso#PROMEMORIA_RICEVUTO} per i promemoria, altrimenti
     *         {@link TipoAvviso#COMUNICAZIONE_RICEVUTA}
     */
    public TipoAvviso tipoNotifica() {
        return this == PROMEMORIA ? TipoAvviso.PROMEMORIA_RICEVUTO : TipoAvviso.COMUNICAZIONE_RICEVUTA;
    }

    /**
     * Formato del testo inviato con questo genere: la comunicazione si scrive con la barra di formattazione, il
     * promemoria parte dal modello della pagina, in testo semplice.
     *
     * @return {@link FormatoTesto#TESTO} per i promemoria, altrimenti {@link FormatoTesto#MARKDOWN}
     */
    public FormatoTesto formatoTesto() {
        return this == PROMEMORIA ? FormatoTesto.TESTO : FormatoTesto.MARKDOWN;
    }
}
