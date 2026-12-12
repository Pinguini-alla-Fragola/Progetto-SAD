package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.shared.Errori;
import it.unina.picus.shared.Testo;

/**
 * Controlla oggetto, testo e genere: l'oggetto è facoltativo, il testo è obbligatorio. I limiti contano i caratteri
 * Unicode, come il modulo e la colonna del database: un'emoji vale uno, non due unità UTF-16.
 */
public final class RegolaContenuto implements RegolaComunicazione {

    static final int LUNGHEZZA_MAX_TITOLO = 150;
    public static final int LUNGHEZZA_MAX_CONTENUTO = 10_000;
    public static final String MESSAGGIO_TESTO_LUNGO = "Il testo può avere al massimo " + LUNGHEZZA_MAX_CONTENUTO
            + " caratteri";
    static final String MESSAGGIO_TESTO_INVISIBILE = "Una volta formattato il testo non mostra niente da leggere:"
            + " scrivi qualcosa oltre ai segni della formattazione";

    @Override
    public void verifica(BozzaComunicazione bozza, Errori errori) {
        if (bozza.titolo() != null && Testo.lunghezza(bozza.titolo()) > LUNGHEZZA_MAX_TITOLO) {
            errori.aggiungi(CampoComunicazione.TITOLO,
                    "L'oggetto può avere al massimo " + LUNGHEZZA_MAX_TITOLO + " caratteri");
        }
        if (bozza.contenuto() == null) {
            errori.aggiungi(CampoComunicazione.CONTENUTO, "Scrivi il testo della comunicazione");
        } else if (Testo.lunghezza(bozza.contenuto()) > LUNGHEZZA_MAX_CONTENUTO) {
            errori.aggiungi(CampoComunicazione.CONTENUTO, MESSAGGIO_TESTO_LUNGO);
        } else if (bozza.genere() != null && bozza.genere().formatoTesto() == FormatoTesto.MARKDOWN
                && !TestoComunicazione.leggibile(bozza.contenuto())) {
            errori.aggiungi(CampoComunicazione.CONTENUTO, MESSAGGIO_TESTO_INVISIBILE);
        }
        if (bozza.genere() == null) {
            errori.aggiungi(CampoComunicazione.GENERE, "Scegli se inviare una comunicazione o un promemoria");
        }
    }
}
