package it.unina.picus.catalogo.api;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Tipi condivisi delle fasce di disponibilità che una OPT può pubblicare per le misure che offre (#264).
 * Non è un servizio: le operazioni sono in {@link GestioneFasceOptApi} e {@link CalendarioOffertaApi}.
 *
 * <p>La disponibilità è indicativa: un accordo confermato conserva i propri dati e non riferisce la fascia
 * usata per concordarlo, quindi modificarla o rimuoverla non lo altera.</p>
 */
public final class FasceOpt {

    private FasceOpt() {
    }

    /** Cadenza con cui una fascia si ripete a partire dalla data di inizio validità. */
    public enum Ricorrenza {
        /** Ogni giorno. */
        GIORNALIERA,
        /** Nei giorni della settimana indicati. */
        SETTIMANALE,
        /** Ogni mese nel giorno della data di inizio, o nell'ultimo giorno dei mesi più corti. */
        MENSILE,
        /** Ogni tre mesi nel giorno della data di inizio, o nell'ultimo giorno dei mesi più corti. */
        TRIMESTRALE
    }

    /** Modalità di erogazione indicata dalla fascia, con gli stessi nomi delle modalità dell'accordo. */
    public enum Modalita {
        /** Erogazione in presenza. */
        IN_PRESENZA,
        /** Erogazione a distanza. */
        A_DISTANZA
    }

    /**
     * Dati di una fascia indicati dalla OPT.
     *
     * @param ricorrenza cadenza della fascia
     * @param giorni giorni della settimana, solo per la cadenza settimanale; vuoto altrimenti
     * @param oraInizio orario di inizio, al minuto
     * @param oraFine orario di fine nello stesso giorno, successivo all'inizio
     * @param modalita modalità di erogazione
     * @param dal primo giorno di validità, che fissa il giorno delle cadenze mensile e trimestrale
     * @param al ultimo giorno di validità, oppure {@code null} se la fascia non scade
     */
    public record DatiFascia(Ricorrenza ricorrenza, Set<DayOfWeek> giorni, LocalTime oraInizio, LocalTime oraFine,
            Modalita modalita, LocalDate dal, LocalDate al) {

        /** Rende immutabile l'insieme dei giorni, vuoto se assente. */
        public DatiFascia {
            giorni = giorni == null ? Set.of() : Set.copyOf(giorni);
        }
    }

    /**
     * Fascia pubblicata da una OPT per una misura che offre.
     *
     * @param id identificativo della fascia
     * @param misuraId misura offerta a cui si riferisce
     * @param dati dati della fascia
     */
    public record Fascia(long id, long misuraId, DatiFascia dati) {}

    /**
     * Singola occorrenza di una fascia in un giorno del calendario, nel fuso di Roma.
     *
     * @param fasciaId fascia da cui deriva
     * @param misuraId misura offerta
     * @param ricorrenza cadenza della fascia
     * @param modalita modalità di erogazione
     * @param inizio inizio dell'occorrenza con lo scostamento di Roma di quel giorno
     * @param fine fine dell'occorrenza con lo scostamento di Roma di quel giorno, sempre successiva all'inizio
     */
    public record Occorrenza(long fasciaId, long misuraId, Ricorrenza ricorrenza, Modalita modalita,
            OffsetDateTime inizio, OffsetDateTime fine) {}

    /**
     * Periodo di consultazione del calendario, estremi compresi, lungo al più {@value #MASSIMO_GIORNI} giorni.
     *
     * @param dal primo giorno
     * @param al ultimo giorno, non precedente al primo
     */
    public record Periodo(LocalDate dal, LocalDate al) {

        /** Giorni consultabili in una sola richiesta: un trimestre. */
        public static final int MASSIMO_GIORNI = 92;

        /** Giorni del periodo predefinito, a partire dal primo: quattro settimane. */
        public static final int GIORNI_PREDEFINITI = 28;

        /** Ultimo anno accettato per gli estremi, come nel formato {@code AAAA-MM-GG}. */
        private static final int ANNO_MASSIMO = 9999;

        /**
         * Verifica gli estremi del periodo.
         *
         * @throws PeriodoNonValidoException se un estremo manca o è fuori dagli anni 1-{@value #ANNO_MASSIMO},
         *         l'ultimo giorno precede il primo o il periodo supera {@value #MASSIMO_GIORNI} giorni
         */
        public Periodo {
            if (dal == null || fuoriAnni(dal)) {
                throw new PeriodoNonValidoException(Map.of("dal", "Indica il primo giorno nel formato AAAA-MM-GG"));
            }
            if (al == null || fuoriAnni(al) || al.isBefore(dal)) {
                throw new PeriodoNonValidoException(Map.of("al",
                        "Indica un ultimo giorno nel formato AAAA-MM-GG, non precedente al primo"));
            }
            if (ChronoUnit.DAYS.between(dal, al) >= MASSIMO_GIORNI) {
                throw new PeriodoNonValidoException(Map.of("al",
                        "Consulta al massimo " + MASSIMO_GIORNI + " giorni alla volta"));
            }
        }

        /**
         * Completa gli estremi non indicati: da oggi, per {@value #GIORNI_PREDEFINITI} giorni.
         *
         * @param dal primo giorno, oppure {@code null} per oggi
         * @param al ultimo giorno, oppure {@code null} per il periodo predefinito
         * @param oggi data corrente nel fuso del calendario
         * @return periodo verificato
         * @throws PeriodoNonValidoException se gli estremi non formano un periodo valido
         */
        public static Periodo conPredefiniti(LocalDate dal, LocalDate al, LocalDate oggi) {
            LocalDate primo = dal == null ? oggi : dal;
            if (al != null || fuoriAnni(primo)) {
                return new Periodo(primo, al);
            }
            return new Periodo(primo, primo.plusDays(GIORNI_PREDEFINITI - 1L));
        }

        private static boolean fuoriAnni(LocalDate data) {
            return data.getYear() < 1 || data.getYear() > ANNO_MASSIMO;
        }

        /** {@return giorni del periodo in ordine, estremi compresi} */
        public Stream<LocalDate> giorni() {
            return dal.datesUntil(al.plusDays(1));
        }
    }
}
