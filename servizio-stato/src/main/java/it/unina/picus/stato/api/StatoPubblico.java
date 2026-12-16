package it.unina.picus.stato.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Dati pubblici della pagina di stato, nel formato descritto in {@code docs/altro/pagina-stato-servizi.md}.
 * Contiene solo informazioni sintetiche: niente log, indirizzi interni o dati delle pratiche.
 *
 * @param riepilogo         stato generale
 * @param ultimaRilevazione istante dell'ultima rilevazione, assente se non ce n'è ancora
 * @param validoFinoA       oltre questo istante la rilevazione è scaduta, assente se non ce n'è ancora
 * @param componenti        stato di ogni servizio, nell'ordine di configurazione
 * @param incidenti         incidenti attivi e risolti
 * @param incidentiDisponibili falso se l'archivio degli incidenti non è leggibile: in quel caso {@code incidenti} è
 *                          vuoto perché sconosciuto, non perché non ce ne siano
 * @param manutenzioni      manutenzioni future, in corso e concluse
 * @param manutenzioniDisponibili falso se l'archivio delle manutenzioni non è leggibile: {@code manutenzioni} è
 *                          allora vuoto perché sconosciuto
 */
public record StatoPubblico(
        RiepilogoStato riepilogo,
        Instant ultimaRilevazione,
        Instant validoFinoA,
        List<StatoComponente> componenti,
        List<Incidente> incidenti,
        boolean incidentiDisponibili,
        List<Manutenzione> manutenzioni,
        boolean manutenzioniDisponibili) {

    /** Dati con gli archivi di incidenti e manutenzioni leggibili. */
    public StatoPubblico(RiepilogoStato riepilogo, Instant ultimaRilevazione, Instant validoFinoA,
                         List<StatoComponente> componenti, List<Incidente> incidenti, List<Manutenzione> manutenzioni) {
        this(riepilogo, ultimaRilevazione, validoFinoA, componenti, incidenti, true, manutenzioni, true);
    }

    /** Stato generale di PICUS. */
    public enum RiepilogoStato {
        OPERATIVO, DEGRADATO, GUASTO_PARZIALE, INTERRUZIONE, MANUTENZIONE, RILEVAZIONE_SCADUTA
    }

    /** Gravità di un incidente, dichiarata dal team che lo pubblica. */
    public enum Impatto {
        MINORE, RILEVANTE, CRITICO
    }

    /** Stato temporale di una manutenzione, ricavato dal servizio dalla sua finestra. */
    public enum StatoManutenzione {
        PROGRAMMATA, IN_CORSO, CONCLUSA
    }

    /** Stato di un singolo servizio. */
    public enum StatoServizio {
        OPERATIVO, DEGRADATO, NON_DISPONIBILE, IN_MANUTENZIONE, SCONOSCIUTO
    }

    /** Stato attuale e peggior stato confermato per giorno civile italiano, per un massimo di 90 giorni. */
    public record StatoComponente(String id, String nome, StatoServizio stato, Instant rilevatoIl,
                                  Map<LocalDate, StatoServizio> giorni) {
        /** Componente per cui non è stato pubblicato uno storico. */
        public StatoComponente(String id, String nome, StatoServizio stato, Instant rilevatoIl) {
            this(id, nome, stato, rilevatoIl, Map.of());
        }
    }

    /**
     * Incidente pubblicato dal team o rilevato dalle sonde; {@code impatto} è uno dei valori di {@link Impatto}.
     * {@code intervalli} c'è solo per gli episodi rilevati dalle sonde: un episodio riaperto dopo un breve ripristino
     * ha più intervalli di disservizio, e la durata è la loro unione, non lo spazio da {@code iniziatoIl} a
     * {@code risoltoIl}. Senza intervalli l'incidente dura da {@code iniziatoIl} a {@code risoltoIl}.
     */
    public record Incidente(String id, String titolo, String impatto, List<String> componenti, Instant iniziatoIl,
                            Instant risoltoIl, List<Aggiornamento> aggiornamenti, List<Intervallo> intervalli) {
        /** Incidente che dura da {@code iniziatoIl} a {@code risoltoIl}, senza interruzioni. */
        public Incidente(String id, String titolo, String impatto, List<String> componenti, Instant iniziatoIl,
                         Instant risoltoIl, List<Aggiornamento> aggiornamenti) {
            this(id, titolo, impatto, componenti, iniziatoIl, risoltoIl, aggiornamenti, null);
        }
    }

    /**
     * Intervallo di disservizio di un episodio con la sua gravità, uno dei valori di {@link Impatto}: l'impatto
     * dell'episodio è il più grave dei suoi intervalli, mentre la durata dei disservizi rilevanti si misura sui soli
     * intervalli rilevanti o critici. {@code a} manca finché il disservizio è in corso.
     */
    public record Intervallo(Instant da, Instant a, String impatto) {
    }

    /**
     * Manutenzione programmata; {@code stato} è uno dei valori di {@link StatoManutenzione}.
     * Dopo {@code ripristinataIl} la finestra è solo informativa fino a {@code fine}.
     */
    public record Manutenzione(String id, String titolo, String motivo, List<String> componenti, Instant inizio,
                               Instant fine, String fusoOrario, String stato, List<Aggiornamento> aggiornamenti,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Instant ripristinataIl) {
    }

    /** Aggiornamento testuale di un incidente o di una manutenzione. */
    public record Aggiornamento(Instant pubblicatoIl, String testo) {
    }
}
