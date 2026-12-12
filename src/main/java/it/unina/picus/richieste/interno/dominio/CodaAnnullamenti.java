package it.unina.picus.richieste.interno.dominio;

import java.util.List;
import java.util.UUID;

/**
 * Porta della coda degli erogatori revocati le cui pratiche assegnate restano da annullare (#67). La riga si scrive
 * nella transazione della revoca e si toglie solo insieme all'annullamento, quindi sopravvive a un tentativo fallito o
 * a un arresto dell'applicazione dopo il commit della revoca. Tutte le scritture richiedono una transazione già
 * aperta dal chiamante.
 */
public interface CodaAnnullamenti {

    /** Attesa massima fra due tentativi, in minuti: le attese raddoppiano da 1 fino a questo valore. */
    int ATTESA_MASSIMA_MINUTI = 60;

    /**
     * Registra l'erogatore nella transazione della revoca.
     *
     * @param erogatoreId account revocato
     */
    void accoda(UUID erogatoreId);

    /**
     * Blocca la riga dell'erogatore fino al commit, saltandola se un altro tentativo la sta elaborando.
     *
     * @param erogatoreId account revocato
     * @return {@code true} se la riga esiste e ora è di questa transazione
     */
    boolean prenota(UUID erogatoreId);

    /**
     * Toglie la riga nella stessa transazione che ha annullato le pratiche.
     *
     * @param erogatoreId account revocato
     */
    void completa(UUID erogatoreId);

    /**
     * Conta il tentativo fallito e rimanda il successivo, con attesa doppia a ogni fallimento.
     *
     * @param erogatoreId account revocato
     */
    void rinvia(UUID erogatoreId);

    /**
     * Elenca gli erogatori il cui tentativo è dovuto, dal più vecchio.
     *
     * @param limite numero massimo di erogatori
     * @return erogatori da riprendere
     */
    List<UUID> dovuti(int limite);
}
