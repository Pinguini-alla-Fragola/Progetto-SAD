package it.unina.picus.utenze.interno.dominio;

import java.time.LocalDate;
import java.util.Set;

/**
 * Dati di un Operatore da creare, già ripuliti: spazi tolti, codice fiscale e sesso in maiuscolo, email in minuscolo.
 * Un testo mancante o vuoto vale {@code null}; sta alle regole di {@link RegolaDatiOperatore} segnalarlo.
 */
public record DatiOperatore(String nome, String cognome, String codiceFiscale, String dataNascita,
        String luogoNascitaCodice, String sesso, String email, String telefono, String comuneCodice,
        String tipologia, Set<Long> misure, boolean centroPicus) {

    public DatiOperatore {
        misure = Set.copyOf(misure);
    }

    /** La data di nascita come data, per chi la salva dopo i controlli. */
    public LocalDate data() {
        return LocalDate.parse(dataNascita);
    }

    public String nomeVisualizzato() {
        return nome + " " + cognome;
    }
}
