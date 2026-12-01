package it.unina.picus.monitoraggio.api;

import it.unina.picus.monitoraggio.api.ConteggiOptApi.CategoriaVoce;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Versioni delle categorie per i tracciati TM-OP-01 e TM-OPT-01.
 * La gestione è riservata al Banco.
 */
public interface GestioneCategorieApi {

    /**
     * Elenca le versioni disponibili per il tracciato richiesto.
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @return versioni del tracciato con i trimestri associati
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il tracciato non è valido
     */
    List<Versione> elenco(IdentitaAutenticata attore, String tracciato);

    /**
     * Crea una versione in bozza con un'etichetta e almeno una voce, con nome e descrizione.
     * Ogni voce della bozza restituita ha un codice distinto.
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @param bozza etichetta e categorie della nuova versione
     * @return versione nello stato BOZZA
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il tracciato o i dati della bozza non sono validi
     */
    Versione crea(IdentitaAutenticata attore, String tracciato, DatiBozza bozza);

    /**
     * Aggiorna una bozza se la sua revisione coincide con {@code versioneRecord}.
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @param versioneId identificativo della versione di categorie
     * @param bozza etichetta e categorie aggiornate
     * @param versioneRecord revisione della bozza da aggiornare
     * @return bozza aggiornata con la nuova revisione
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il tracciato o i dati della bozza non sono validi
     * @throws NoSuchElementException se la versione non esiste nel tracciato
     * @throws IllegalStateException se la revisione è superata o la versione è immutabile
     */
    Versione aggiorna(IdentitaAutenticata attore, String tracciato, UUID versioneId,
                     DatiBozza bozza, long versioneRecord);

    /**
     * Associa una versione al trimestre richiesto in modo atomico. La versione pubblicata
     * diventa immutabile e si può assegnare a ulteriori trimestri liberi.
     *
     * <p>Dopo la prima pubblicazione per un tracciato, modulo e nuovo invio dei trimestri
     * senza configurazione applicabile sono indisponibili. Le associazioni storiche restano valide.</p>
     *
     * @param attore identità verificata del Banco
     * @param tracciato codice del tracciato
     * @param versioneId identificativo della versione di categorie
     * @param trimestre periodo di rendicontazione
     * @return configurazione della versione per il trimestre richiesto
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il tracciato o il trimestre non sono validi
     * @throws NoSuchElementException se la versione non esiste nel tracciato
     * @throws IllegalStateException se il trimestre è già associato, anche in caso di pubblicazioni concorrenti
     */
    Pubblicazione pubblica(IdentitaAutenticata attore, String tracciato, UUID versioneId, Trimestre trimestre);

    /**
     * Restituisce le categorie di TM-OPT-01 applicabili al trimestre richiesto.
     *
     * @param attore identità verificata dalla sessione
     * @param trimestre periodo di rendicontazione
     * @return categorie OPT applicabili al trimestre
     * @throws SecurityException se l'attore non è autorizzato a consultare le categorie
     * @throws IllegalArgumentException se il trimestre è assente o non valido
     * @throws IllegalStateException se il trimestre è privo di configurazione dopo la prima pubblicazione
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
