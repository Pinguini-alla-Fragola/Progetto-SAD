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

    /** {@code GET /api/monitoraggio/tracciati/{tracciato}/versioni} risponde con 200 e le versioni del tracciato. */
    List<Versione> elenco(IdentitaAutenticata attore, String tracciato);

    /**
     * {@code POST /api/monitoraggio/tracciati/{tracciato}/versioni} restituisce 201 e una versione BOZZA.
     * Il corpo indica un'etichetta e almeno una voce, con nome e descrizione. Ogni voce ha un codice distinto.
     */
    Versione crea(IdentitaAutenticata attore, String tracciato, DatiBozza bozza);

    /**
     * {@code PUT /api/monitoraggio/tracciati/{tracciato}/versioni/{versioneId}} restituisce 200
     * con la bozza aggiornata e la nuova revisione. Il corpo aggiunge {@code versioneRecord}.
     * Una revisione superata o una versione immutabile ricevono 409.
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
     */
    Pubblicazione pubblica(IdentitaAutenticata attore, String tracciato, UUID versioneId, Trimestre trimestre);

    /**
     * {@code GET /api/monitoraggio/categorie?anno=...&trimestre=...} restituisce le categorie di TM-OPT-01
     * applicabili al periodo. Entrambi i parametri vanno forniti insieme. La consultazione senza periodo
     * conserva il contratto esistente. Il periodo senza configurazione dopo la prima pubblicazione riceve 409.
     */
    List<CategoriaVoce> categorieOpt(IdentitaAutenticata attore, Trimestre trimestre);

    enum StatoVersione { BOZZA, PUBBLICATA, LEGACY }

    /** Nome visibile, definizione e codice della categoria, facoltativo in ingresso. */
    record Voce(String nome, String descrizione, String codice) {}

    record DatiBozza(String etichetta, List<Voce> voci) {}

    record Versione(UUID id, String etichetta, String codiceVersione, StatoVersione stato,
                    long versioneRecord, List<Trimestre> trimestriAssegnati, List<Voce> voci) {}

    record Pubblicazione(String tracciato, int anno, int trimestre, UUID versioneId, Instant pubblicataIl) {}
}
