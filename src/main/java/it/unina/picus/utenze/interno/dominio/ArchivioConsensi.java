package it.unina.picus.utenze.interno.dominio;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Porta di persistenza delle scelte degli account sui testi (#262). Le scelte si aggiungono e non si modificano: vale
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

    /**
     * Dice se l'account è un'OPT o un operatore attivo e lo blocca in condivisione fino al termine della transazione:
     * un'esclusione dello stesso account aspetta il commit di chi spedisce.
     *
     * @param accountId account destinatario
     * @return {@code true} se l'account è un'OPT o un operatore attivo
     */
    boolean destinatarioAttivoBloccato(UUID accountId);

    /**
     * Conta gli account misurabili fra quelli indicati, senza bloccarli: OPT e operatori attivi la cui ultima scelta
     * sulla misurazione non è un'esclusione.
     *
     * @param accountIds account da contare, anche vuoto
     * @return quanti sono misurabili
     */
    int misurabili(Set<UUID> accountIds);

    /**
     * Blocca l'account fino al termine della transazione, prima di cambiare la sua scelta sulla misurazione: una
     * spedizione che sta leggendo la scelta finisce prima.
     *
     * @param accountId account della sessione
     */
    void bloccaAccount(UUID accountId);
}
