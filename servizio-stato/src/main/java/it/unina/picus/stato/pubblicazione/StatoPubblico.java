package it.unina.picus.stato.pubblicazione;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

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

    /** Stato attuale e peggior stato osservato per giorno civile italiano, per un massimo di 90 giorni. */
    public record StatoComponente(String id, String nome, StatoServizio stato, Instant rilevatoIl,
                                  Map<LocalDate, StatoServizio> giorni) {
        /** Componente per cui non è stato pubblicato uno storico. */
        public StatoComponente(String id, String nome, StatoServizio stato, Instant rilevatoIl) {
            this(id, nome, stato, rilevatoIl, Map.of());
        }
    }

    /** Incidente rilevato, aperto fino al primo successivo campione operativo. */
    public record Incidente(String id, String titolo, String impatto, List<String> componenti, Instant iniziatoIl,
                            Instant risoltoIl, List<Aggiornamento> aggiornamenti) {
    }

    /** Finestra annunciata dall'operatore. Lo stato dipende da inizio, fine e ora di rilevazione. */
    public record Manutenzione(String id, String titolo, String motivo, List<String> componenti, Instant inizio,
                               Instant fine, String fusoOrario, String stato, List<Aggiornamento> aggiornamenti) {
    }

    /** Aggiornamento testuale di un incidente o di una manutenzione. */
    public record Aggiornamento(Instant pubblicatoIl, String testo) {
    }
}
