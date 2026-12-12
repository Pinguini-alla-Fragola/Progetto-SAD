package it.unina.picus.monitoraggio.interno.dominio;

import java.time.Instant;
import java.util.UUID;

/**
 * Riferimenti di una scheda, senza i dati: bastano agli elenchi.
 *
 * @param id identificativo della scheda
 * @param autoreId account che l'ha inviata, titolare della scheda
 * @param tipo scheda di un operatore o di una OPT
 * @param trimestre trimestre rendicontato
 * @param inviataIl istante del primo invio
 * @param versione versione in vigore
 */
public record SchedaSintesi(UUID id, UUID autoreId, TipoScheda tipo, Trimestre trimestre, Instant inviataIl,
        VersioneScheda versione) {}
