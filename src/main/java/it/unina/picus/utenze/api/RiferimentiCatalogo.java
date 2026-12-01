package it.unina.picus.utenze.api;

import java.util.Optional;

/**
 * Porta con cui il modulo Utenze verifica i riferimenti al Catalogo, fornita dal modulo Catalogo.
 * Così Utenze non dipende dal Catalogo: è il Catalogo a implementarla, come per {@code DestinatariAvvisi}.
 */
public interface RiferimentiCatalogo {

    /**
     * Verifica che il comune scelto sia presente nel catalogo.
     *
     * @param codice codice del comune scelto
     * @return vero se il comune esiste nel catalogo
     */
    boolean comuneEsiste(String codice);

    /**
     * Risolve un riferimento al comune nel codice usato dalla persistenza.
     *
     * @param codice codice interno o codice ISTAT del comune
     * @return codice canonico del comune, se esiste
     */
    Optional<String> codiceComuneCanonico(String codice);

    /**
     * Verifica che la misura scelta esista e sia attiva. Una misura disattivata resta solo per lo storico.
     *
     * @param misuraId identificativo della misura scelta
     * @return vero se la misura esiste ed è attiva
     */
    boolean misuraAttiva(long misuraId);

    /**
     * Nome e provincia di un comune, con cui si cerca l'indirizzo della sede di un'OPT.
     *
     * @param codice codice del comune nel catalogo
     * @return luogo del comune, se esiste
     */
    Optional<LuogoComune> luogoComune(String codice);

    /**
     * Comune in cui cercare un indirizzo.
     *
     * @param nome denominazione ufficiale
     * @param provincia provincia o città metropolitana, se nota
     */
    record LuogoComune(String nome, String provincia) {}
}
