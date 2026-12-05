package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.shared.Errori;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Rifiuta i caratteri di controllo, come il carattere nullo: il database non li accetta e senza questa regola
 * l'invio fallirebbe con un errore generico invece di indicare il campo da correggere. Nel testo restano ammessi
 * gli a capo e le tabulazioni, che servono a impaginare il messaggio; nell'oggetto non è ammesso nessuno.
 * È la prima regola, così le altre lavorano su testo pulito.
 */
public final class RegolaCaratteri implements RegolaComunicazione {

    @Override
    public void verifica(BozzaComunicazione bozza, Errori errori) {
        if (Testo.contieneCaratteriDiControllo(bozza.titolo(), Impaginazione.VIETATA)) {
            errori.aggiungi(CampoComunicazione.TITOLO, "L'oggetto contiene caratteri non ammessi");
        }
        if (Testo.contieneCaratteriDiControllo(bozza.contenuto(), Impaginazione.AMMESSA)) {
            errori.aggiungi(CampoComunicazione.CONTENUTO, "Il testo contiene caratteri non ammessi");
        }
    }
}
