package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.SceltaConsenso;

/**
 * Scelte dell'account della sessione sui testi (#262): i Termini accettati all'attivazione e il consenso facoltativo
 * alla misurazione delle aperture delle email, che OPT e operatori cambiano dal profilo.
 */
public interface ConsensiAccount {

    /**
     * Legge le scelte dell'account.
     *
     * @param account identità della sessione
     * @return le ultime scelte sui due testi
     * @throws it.unina.picus.shared.AccessoNegatoException se l'account non è un'OPT o un operatore
     */
    StatoConsensi stato(IdentitaAutenticata account);

    /**
     * Registra il consenso o la sua revoca sulla versione dell'informativa in vigore. La revoca rende subito
     * inutilizzabili le immagini delle email già spedite all'account.
     *
     * @param account identità della sessione
     * @param consenso {@code true} per acconsentire, {@code false} per revocare
     * @return le scelte dopo la registrazione
     * @throws it.unina.picus.shared.AccessoNegatoException se l'account non è un'OPT o un operatore
     */
    StatoConsensi scegliMisurazione(IdentitaAutenticata account, boolean consenso);

    /**
     * Ultime scelte dell'account.
     *
     * @param termini accettazione dei Termini, vuota per un account attivato prima della #262
     * @param misurazione ultima scelta sulla misurazione, vuota se l'account non ha mai scelto
     */
    record StatoConsensi(Optional<SceltaConsenso> termini, Optional<SceltaConsenso> misurazione) {

        /** {@return {@code true} se la misurazione vale per le prossime email: consenso sul testo in vigore} */
        public boolean misurazioneAttiva() {
            return misurazione.filter(SceltaConsenso::valida).isPresent();
        }
    }
}
