package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.util.Optional;

/** Messaggi in attesa nella coda degli eventi del servizio e nella sua coda degli scartati. */
public interface CodaEventi {

    /** Nome della coda da cui PICUS legge gli eventi del servizio. */
    String CODA = "picus.rendicontazione";
    /** Coda dei messaggi scartati dopo 5 tentativi. */
    String SCARTATI = CODA + ".dlq";

    /**
     * Conteggio dei messaggi.
     *
     * @return messaggi pronti e scartati; vuoto se il broker non è configurato o non risponde
     */
    Optional<Conteggi> conteggi();

    /**
     * @param pronti messaggi in coda non ancora consegnati a PICUS
     * @param scartati messaggi nella coda degli scartati
     */
    record Conteggi(long pronti, long scartati) {}
}
