package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.Objects;
import java.util.UUID;

/**
 * Avvisi email messi in coda nella transazione corrente: al commit {@link ConsegnaAvvisiEmail} parte subito invece di
 * aspettare il controllo periodico.
 *
 * @param comunicazioneId comunicazione degli avvisi
 */
record AvvisiEmailAccodati(UUID comunicazioneId) {

    AvvisiEmailAccodati {
        Objects.requireNonNull(comunicazioneId);
    }
}
