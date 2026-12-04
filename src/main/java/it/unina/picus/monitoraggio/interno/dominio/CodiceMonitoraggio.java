package it.unina.picus.monitoraggio.interno.dominio;

import java.util.regex.Pattern;

/**
 * Formato dei codici del monitoraggio: codici di versione e codici delle voci di entrambi i tracciati.
 * Un codice ha da 1 a {@value #LUNGHEZZA_MASSIMA} caratteri, alfanumerico all'inizio e poi anche con punti,
 * trattini e underscore.
 */
public final class CodiceMonitoraggio {

    /** Caratteri massimi di un codice: le colonne {@code varchar(64)} di V23, V24 e V26. */
    public static final int LUNGHEZZA_MASSIMA = 64;

    private static final Pattern FORMATO =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0," + (LUNGHEZZA_MASSIMA - 1) + "}");

    private CodiceMonitoraggio() {
    }

    /**
     * Verifica il formato di un codice.
     *
     * @param codice codice da verificare, anche assente
     * @return {@code true} se il codice rispetta il formato
     */
    public static boolean valido(String codice) {
        return codice != null && FORMATO.matcher(codice).matches();
    }
}
