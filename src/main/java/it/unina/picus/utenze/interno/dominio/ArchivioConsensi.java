package it.unina.picus.utenze.interno.dominio;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Porta di persistenza delle scelte degli account sui testi (#262): oggi solo l'accettazione dei Termini. Le scelte si aggiungono e non si modificano: vale
 * l'ultima del tipo, e le precedenti restano come prova di ciò che l'account ha scelto e quando.
 */
public interface ArchivioConsensi {

    /**
     * Aggiunge una scelta dell'account.
     *
     * @param accountId account che sceglie
     * @param tipo testo e scelta
     * @param accettato {@code true} per accettare o acconsentire
     * @param versione versione del testo letto
     * @param istante istante della scelta
     */
    void registra(UUID accountId, TipoConsenso tipo, boolean accettato, String versione, Instant istante);

    /**
     * Ultima scelta dell'account sul testo.
     *
     * @param accountId account
     * @param tipo testo e scelta
     * @return la scelta, vuota se l'account non ha mai scelto
     */
    Optional<SceltaConsenso> ultima(UUID accountId, TipoConsenso tipo);
}
