package it.unina.picus.catalogo.api;

import it.unina.picus.catalogo.api.CatalogoApi.ErogatoreCompatibile;
import java.util.List;
import java.util.UUID;
import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;

/** Capacità di ricerca dell'offerta, separata dai comandi di amministrazione del catalogo. */
public interface RicercaErogatoriApi {
    /**
     * Combina le offerte delle OPT con i profili degli operatori attivi che erogano la misura.
     * Considera lo stesso comune e i limitrofi, e include l'opzione Centro PICUS a distanza
     * se la misura la consente. Un account compatibile in più modalità può comparire per ciascuna
     * opzione. Richieste determina l'ordine finale e verifica la disponibilità per la singola pratica.
     *
     * @param misuraId riferimento alla misura richiesta
     * @param comuneCodice codice del comune della richiesta
     * @return opzioni nello stesso comune, limitrofe o Centro PICUS a distanza; lista vuota se non ce ne sono
     * @throws RiferimentoCatalogoNonTrovatoException se misura o comune non esistono
     */
    List<ErogatoreCompatibile> cercaErogatoriCompatibili(long misuraId, String comuneCodice);

    /**
     * Verifica l'opzione corrente mantenendo le abilitazioni bloccate fino al commit chiamante.
     * Richiede una transazione di scrittura. Ordine: misura, account/profilo/competenza, offerta,
     * adiacenza; ciascun modulo blocca esclusivamente i dati di propria competenza. L'ambito vale solo se è quello
     * che la ricerca darebbe adesso: chi lavora anche nel comune della pratica non è più un'opzione da comune
     * limitrofo. L'opzione a distanza resta indipendente. Come nella ricerca, una misura disattivata dopo l'apertura
     * della pratica non la rende incompatibile (Q-20).
     *
     * @param misuraId misura della pratica
     * @param comuneCodice comune della pratica
     * @param accountId erogatore scelto
     * @param ambito opzione del contatto positivo
     * @return vero se ancora compatibile e abilitato
     */
    boolean bloccaCompatibilita(long misuraId, String comuneCodice, UUID accountId, AmbitoErogazione ambito);

    /**
     * Verifica se la misura ammette l'erogazione a distanza e la mantiene bloccata fino al commit.
     * La verifica richiede una transazione di scrittura già aperta.
     *
     * @param misuraId identificativo della misura già assegnata
     * @return vero se la misura esiste e ammette l'erogazione a distanza
     */
    boolean bloccaAbilitazioneADistanza(long misuraId);
}
