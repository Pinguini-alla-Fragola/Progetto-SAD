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
     * Registra il consenso o la sua revoca. Il consenso vale solo sull'informativa letta, che deve essere quella in
     * vigore; la revoca vale sempre e rende subito inutilizzabili le immagini delle email già spedite all'account.
     *
     * @param account identità della sessione
     * @param consenso {@code true} per acconsentire, {@code false} per revocare
     * @param versioneLetta versione dell'informativa che la pagina ha mostrato; per la revoca non conta
     * @return le scelte dopo la registrazione
     * @throws it.unina.picus.shared.AccessoNegatoException se l'account non è un'OPT o un operatore
     * @throws TestiCambiatiException se il consenso arriva su un'informativa non più in vigore
     */
    StatoConsensi scegliMisurazione(IdentitaAutenticata account, boolean consenso, String versioneLetta);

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
