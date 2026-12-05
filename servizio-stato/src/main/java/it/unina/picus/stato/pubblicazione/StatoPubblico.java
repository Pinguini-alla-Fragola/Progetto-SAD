package it.unina.picus.stato.pubblicazione;

import java.time.Instant;
import java.util.List;

/**
 * Dati pubblici della pagina di stato, nel formato descritto in {@code docs/pagina-stato-servizi.md}.
 * Contiene solo informazioni sintetiche: niente log, indirizzi interni o dati delle pratiche.
 *
 * @param riepilogo         stato generale
 * @param ultimaRilevazione istante dell'ultima rilevazione, assente se non ce n'è ancora
 * @param validoFinoA       oltre questo istante la rilevazione è scaduta, assente se non ce n'è ancora
 * @param componenti        stato di ogni servizio, nell'ordine di configurazione
 * @param incidenti         incidenti attivi e risolti
 * @param manutenzioni      manutenzioni future, in corso e concluse
 */
public record StatoPubblico(
        RiepilogoStato riepilogo,
        Instant ultimaRilevazione,
        Instant validoFinoA,
        List<StatoComponente> componenti,
        List<Incidente> incidenti,
        List<Manutenzione> manutenzioni) {

    /** Stato generale di PICUS. */
    public enum RiepilogoStato {
        OPERATIVO, DEGRADATO, GUASTO_PARZIALE, INTERRUZIONE, MANUTENZIONE, RILEVAZIONE_SCADUTA
    }

    /** Stato di un singolo servizio. */
    public enum StatoServizio {
        OPERATIVO, DEGRADATO, NON_DISPONIBILE, IN_MANUTENZIONE, SCONOSCIUTO
    }

    /** Stato di un servizio all'ultima rilevazione. */
    public record StatoComponente(String id, String nome, StatoServizio stato, Instant rilevatoIl) {
    }

    /** Incidente pubblicato; sarà popolato con la gestione degli incidenti. */
    public record Incidente(String id, String titolo, String impatto, List<String> componenti, Instant iniziatoIl,
                            Instant risoltoIl, List<Aggiornamento> aggiornamenti) {
    }

    /** Manutenzione programmata; sarà popolata con la gestione delle manutenzioni. */
    public record Manutenzione(String id, String titolo, String motivo, List<String> componenti, Instant inizio,
                               Instant fine, String fusoOrario, String stato, List<Aggiornamento> aggiornamenti) {
    }

    /** Aggiornamento testuale di un incidente o di una manutenzione. */
    public record Aggiornamento(Instant pubblicatoIl, String testo) {
    }
}
