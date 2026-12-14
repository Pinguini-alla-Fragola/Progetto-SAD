package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.SceltaConsenso;

/**
 * Scelte dell'account della sessione sui testi (#262): i Termini accettati all'attivazione e la misurazione delle
 * aperture complessive delle email, attiva finché OPT e operatori non se ne escludono dal profilo.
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
     * Registra la scelta sulla misurazione. La riattivazione vale solo sull'informativa letta, che deve essere quella
     * in vigore; l'esclusione vale sempre e toglie l'immagine dalle email successive. Le email già spedite contano come
     * prima, perché la loro immagine è uguale per tutti i destinatari.
     *
     * @param account identità della sessione
     * @param consenso {@code true} per restare o tornare nella misurazione, {@code false} per escludersi
     * @param versioneLetta versione dell'informativa che la pagina ha mostrato; per l'esclusione non conta
     * @return le scelte dopo la registrazione
     * @throws it.unina.picus.shared.AccessoNegatoException se l'account non è un'OPT o un operatore
     * @throws TestiCambiatiException se la riattivazione arriva su un'informativa non più in vigore
     */
    StatoConsensi scegliMisurazione(IdentitaAutenticata account, boolean consenso, String versioneLetta);

    /**
     * Ultime scelte dell'account.
     *
     * @param termini accettazione dei Termini, vuota per un account attivato prima della #262
     * @param misurazione ultima scelta sulla misurazione, vuota se l'account non ha mai scelto
     */
    record StatoConsensi(Optional<SceltaConsenso> termini, Optional<SceltaConsenso> misurazione) {

        /** {@return {@code true} se la misurazione vale per le prossime email: l'account non se n'è escluso} */
        public boolean misurazioneAttiva() {
            return misurazioneNonEsclusa(misurazione);
        }

        /**
         * Regola dell'esclusione: senza scelte la misurazione vale; vale l'ultima scelta, su qualunque versione
         * dell'informativa.
         *
         * @param ultima ultima scelta dell'account sulla misurazione
         * @return {@code true} se l'ultima scelta non è un'esclusione
         */
        static boolean misurazioneNonEsclusa(Optional<SceltaConsenso> ultima) {
            return ultima.map(SceltaConsenso::accettato).orElse(true);
        }
    }
}
