package it.unina.picus.utenze.api;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Informazioni minime sugli account che servono agli altri moduli PICUS.
 * Il chiamante applica i controlli di titolarità, assegnazione o ricezione sulla propria risorsa.
 * Accesso, sessione e amministrazione degli account restano interni al modulo Utenze.
 */
public interface UtenzeApi {

    /**
     * Cerca i dati minimi di un account anche per visualizzare un riferimento storico.
     *
     * @param accountId identificativo dell'account da consultare
     * @return account sintetico, oppure vuoto se l'identificativo è sconosciuto
     */
    Optional<AccountSintetico> cercaAccount(UUID accountId);

    /**
     * Elenca gli account attivi di un ruolo per risolvere una selezione di destinatari.
     *
     * @param ruolo categoria degli account da cercare
     * @return account attivi della categoria, eventualmente nessuno
     */
    List<AccountSintetico> elencoAccountAttivi(RuoloUtente ruolo);

    /**
     * Legge in blocco i profili delle OPT attive della selezione con sede in uno dei comuni indicati.
     *
     * @param accountIds selezione di account organizzativi
     * @param comuni codici canonici dei comuni ammessi
     * @return soli profili OPT attivi con sede nei comuni indicati
     */
    List<ProfiloErogatore> elencoOptAttiveNeiComuni(Set<UUID> accountIds, Set<String> comuni);

    /**
     * Rilegge il profilo attivo e la competenza personale, bloccandoli fino al commit chiamante.
     * Richiede una transazione di scrittura già aperta. L'ordine è account, profilo, competenza;
     * la revoca o la modifica concorrente non può superare questa verifica prima del commit.
     * Per le OPT la dichiarazione di offerta è verificata dal Catalogo.
     * @param accountId account scelto dal Banco
     * @param misuraId competenza richiesta agli operatori
     * @return profilo corrente o vuoto se non abilitato
     */
    Optional<ProfiloErogatore> bloccaProfiloPerMisura(UUID accountId, long misuraId);

    /**
     * Blocca l'account fino al commit chiamante e indica se è ancora attivo.
     * Richiede una transazione di scrittura già aperta: una revoca concorrente attende il commit
     * del chiamante, oppure è già confermata e l'account risulta non attivo.
     * @param accountId account dell'erogatore assegnato
     * @return {@code true} se l'account esiste ed è attivo
     */
    boolean bloccaAccountAttivo(UUID accountId);

    /**
     * Elenca gli operatori attivi compatibili con la misura che operano in uno dei comuni indicati, con il comune
     * scelto dal Banco o con uno dei comuni di lavoro del profilo, più i centri PICUS quando richiesto.
     *
     * @param misuraId identificativo della misura di Catalogo
     * @param comuni codici canonici dei comuni ammessi
     * @param includiCentriPicus include i centri PICUS indipendentemente dal comune
     * @return profili compatibili, eventualmente nessuno
     */
    List<ProfiloErogatore> elencoOperatoriAttiviPerMisura(
            long misuraId, Set<String> comuni, boolean includiCentriPicus);

    /**
     * Account con dati oltre il periodo di conservazione dopo la revoca (#42), ciascuno con l'istante fino al quale,
     * compreso, i dati legati all'account sono scaduti e non devono più comparire. Per un account ancora revocato è
     * {@code istante}: tutti i suoi dati. Per un account riattivato dopo la conservazione è l'istante della
     * riattivazione, che resta anche dopo: i dati di prima non riappaiono, quelli nuovi restano visibili.
     *
     * @param istante momento di riferimento del calcolo
     * @return ultimo istante dei dati scaduti per account, eventualmente nessun account
     */
    Map<UUID, Instant> datiScadutiFinoA(Instant istante);

    /**
     * Riferimento minimo a un account, utilizzabile nelle selezioni e negli storici.
     *
     * @param id identificativo stabile dell'account
     * @param nomeVisualizzato nome utilizzato nelle liste
     * @param ruolo ruolo dell'account
     * @param stato stato corrente dell'utenza
     */
    record AccountSintetico(UUID id, String nomeVisualizzato, RuoloUtente ruolo, StatoUtenza stato) {}

    /**
     * Dati di profilo utilizzati dal Catalogo per individuare gli erogatori compatibili.
     *
     * @param accountId identificativo dell'OPT o dell'operatore
     * @param nomeVisualizzato nome dell'erogatore mostrato al Banco
     * @param tipo tipologia funzionale dell'erogatore
     * @param comuneCodice comune dell'OPT o comune dell'operatore scelto dal Banco
     * @param centroPicus indica l'appartenenza di un operatore al Centro PICUS
     * @param altriComuni comuni in cui l'operatore lavora oltre a quello scelto dal Banco, indicati nel profilo;
     *                    sempre vuoto per le OPT
     */
    record ProfiloErogatore(UUID accountId, String nomeVisualizzato, TipoErogatore tipo, String comuneCodice,
            boolean centroPicus, List<String> altriComuni) {

        /** Crea una copia immutabile degli altri comuni di lavoro. */
        public ProfiloErogatore {
            altriComuni = List.copyOf(altriComuni);
        }

        /**
         * Profilo con il solo comune scelto dal Banco, come quello di ogni OPT.
         *
         * @param accountId identificativo dell'OPT o dell'operatore
         * @param nomeVisualizzato nome dell'erogatore mostrato al Banco
         * @param tipo tipologia funzionale dell'erogatore
         * @param comuneCodice comune dell'OPT o comune dell'operatore scelto dal Banco
         * @param centroPicus indica l'appartenenza di un operatore al Centro PICUS
         */
        public ProfiloErogatore(UUID accountId, String nomeVisualizzato, TipoErogatore tipo, String comuneCodice,
                boolean centroPicus) {
            this(accountId, nomeVisualizzato, tipo, comuneCodice, centroPicus, List.of());
        }

        /**
         * Tutti i comuni in cui l'erogatore lavora.
         *
         * @return il comune scelto dal Banco seguito dagli altri comuni di lavoro, senza ripetizioni
         */
        public List<String> comuni() {
            var tutti = new LinkedHashSet<String>();
            tutti.add(comuneCodice);
            tutti.addAll(altriComuni);
            return List.copyOf(tutti);
        }
    }

    /** Stati di abilitazione dell'account, allineati alla persistenza di Utenze. */
    enum StatoUtenza {
        /** Utenza creata che deve ancora essere attivata. */
        IN_ATTESA_DI_ATTIVAZIONE,
        /** Utenza abilitata all'accesso. */
        ATTIVO,
        /** Utenza il cui accesso è stato revocato. */
        REVOCATO
    }

    /** Tipologie di erogatore rilevanti per la ricerca del Banco. */
    enum TipoErogatore {
        /** OPT, anche quando si avvale di un professionista. */
        OPT,
        /** Operatore interno del Banco. */
        INTERNO_BANCO,
        /** Operatore esterno pagato dal Banco. */
        ESTERNO_PAGATO_BANCO
    }
}
