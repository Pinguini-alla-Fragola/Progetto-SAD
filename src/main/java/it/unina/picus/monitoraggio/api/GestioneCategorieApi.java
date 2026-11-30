package it.unina.picus.monitoraggio.api;

import it.unina.picus.monitoraggio.api.ConteggiOptApi.CategoriaVoce;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Versioni di categorie per tracciato. I percorsi di gestione sono riservati al Banco e
 * richiedono CSRF per le scritture. I tracciati ammessi sono TM-OP-01 e TM-OPT-01.
 * Le API rispondono con 401 per una sessione assente, 403 per un ruolo non ammesso,
 * 400 per dati non validi e 404 per una versione assente nel tracciato.
 */
public interface GestioneCategorieApi {

    /**
     * {@code GET /api/monitoraggio/tracciati/{tracciato}/versioni} risponde con 200 e le versioni del tracciato.
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @return versioni del tracciato con i trimestri associati
     */
    List<Versione> elenco(IdentitaAutenticata attore, String tracciato);

    /**
     * {@code POST /api/monitoraggio/tracciati/{tracciato}/versioni} restituisce 201 e una versione BOZZA.
     * Il corpo indica un'etichetta e almeno una voce, con nome e descrizione. Ogni voce ha un codice distinto.
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @param bozza etichetta e categorie della nuova versione
     * @return versione nello stato BOZZA
     */
    Versione crea(IdentitaAutenticata attore, String tracciato, DatiBozza bozza);

    /**
     * {@code PUT /api/monitoraggio/tracciati/{tracciato}/versioni/{versioneId}} restituisce 200
     * con la bozza aggiornata e la nuova revisione. Il corpo aggiunge {@code versioneRecord}.
     * Una revisione superata o una versione immutabile ricevono 409.
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @param versioneId identificativo della versione di categorie
     * @param bozza etichetta e categorie aggiornate
     * @param versioneRecord revisione della bozza da aggiornare
     * @return bozza aggiornata con la nuova revisione
     */
    Versione aggiorna(IdentitaAutenticata attore, String tracciato, UUID versioneId,
                     DatiBozza bozza, long versioneRecord);

    /**
     * {@code POST /api/monitoraggio/tracciati/{tracciato}/versioni/{versioneId}/pubblicazione}
     * riceve {@code anno} e {@code trimestre} da 1 a 4. Risponde con 200 e l'associazione richiesta.
     * La versione pubblicata diventa immutabile e si può assegnare a ulteriori trimestri liberi.
     * Un trimestre già associato riceve 409, anche in caso di pubblicazioni concorrenti.
     *
     * <p>Dopo la prima pubblicazione per un tracciato, modulo e nuovo invio dei trimestri
     * senza configurazione applicabile ricevono 409. Le associazioni storiche restano valide.</p>
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @param versioneId identificativo della versione di categorie
     * @param trimestre periodo di rendicontazione
     * @return configurazione della versione per il trimestre richiesto
     */
    Pubblicazione pubblica(IdentitaAutenticata attore, String tracciato, UUID versioneId, Trimestre trimestre);

    /**
     * {@code GET /api/monitoraggio/categorie?anno=...&trimestre=...} restituisce le categorie di TM-OPT-01
     * applicabili al periodo. Entrambi i parametri vanno forniti insieme. La consultazione senza periodo
     * conserva il contratto esistente. Il periodo senza configurazione dopo la prima pubblicazione riceve 409.
     *
     * @param attore identità verificata dalla sessione
     * @param trimestre periodo di rendicontazione
     * @return categorie OPT applicabili al trimestre
     */
    List<CategoriaVoce> categorieOpt(IdentitaAutenticata attore, Trimestre trimestre);

    /** Stato della versione delle categorie. */
    enum StatoVersione {
        /** Versione modificabile dal Banco. */
        BOZZA,
        /** Versione immutabile assegnata alla rendicontazione. */
        PUBBLICATA,
        /** Versione storica dei periodi già configurati prima della pubblicazione. */
        LEGACY
    }

    /**
     * Nome visibile, definizione e codice della categoria, facoltativo in ingresso.
     *
     * @param nome nome della categoria mostrato nel modulo
     * @param descrizione definizione operativa della categoria
     * @param codice codice della categoria, facoltativo in ingresso
     */
    record Voce(String nome, String descrizione, String codice) {}

    /**
     * Dati per creare o modificare una bozza.
     *
     * @param etichetta nome della versione mostrato al Banco
     * @param voci categorie previste dalla versione
     */
    record DatiBozza(String etichetta, List<Voce> voci) {}

    /**
     * Versione delle categorie di un tracciato.
     *
     * @param id identificativo della versione di categorie
     * @param etichetta nome della versione mostrato al Banco
     * @param codiceVersione codice che identifica la versione nel tracciato
     * @param stato stato corrente della versione
     * @param versioneRecord revisione usata per controllare gli aggiornamenti concorrenti
     * @param trimestriAssegnati periodi per cui la versione è configurata
     * @param voci categorie previste dalla versione
     */
    record Versione(UUID id, String etichetta, String codiceVersione, StatoVersione stato,
                    long versioneRecord, List<Trimestre> trimestriAssegnati, List<Voce> voci) {}

    /**
     * Associazione di una versione a un trimestre.
     *
     * @param tracciato codice del tracciato
     * @param anno anno di rendicontazione
     * @param trimestre numero del trimestre da 1 a 4
     * @param versioneId identificativo della versione di categorie
     * @param pubblicataIl istante di pubblicazione per il trimestre
     */
    record Pubblicazione(String tracciato, int anno, int trimestre, UUID versioneId, Instant pubblicataIl) {}
}
