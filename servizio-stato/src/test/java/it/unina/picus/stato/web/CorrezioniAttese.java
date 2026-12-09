package it.unina.picus.stato.web;

import org.junit.jupiter.api.Assumptions;

/**
 * US-295 · Correzioni decise sulla #295 e non ancora consegnate su {@code main}, sul modello di {@code Capacita}.
 *
 * <p>Una correzione <b>non consegnata</b> sospende i soli casi che la verificano: l'atteso resta quello deciso e la CI
 * non fallisce per un difetto già segnalato. Quando il dev integra la correzione basta impostare qui
 * {@code consegnata = true}: da quel momento il caso viene eseguito e un'eventuale regressione lo fa fallire.
 * La sospensione va presa con {@link #richiedi()} come prima istruzione del test, prima di preparare i dati.</p>
 */
enum CorrezioniAttese {

    /** Decisione 3 della #295: per l'id {@code oscuratore} il nome pubblico è «Oscuramento dati personali (RizzoPII)». */
    NOME_PUBBLICO_RIZZOPII("#301", "nome pubblico di RizzoPII in stato.json", false);

    private final String issue;
    private final String descrizione;
    private final boolean consegnata;

    CorrezioniAttese(String issue, String descrizione, boolean consegnata) {
        this.issue = issue;
        this.descrizione = descrizione;
        this.consegnata = consegnata;
    }

    /** Issue che porta la correzione. */
    String issue() {
        return issue;
    }

    /** Indica se la correzione è già su {@code main}: da lì la sua assenza è una regressione. */
    boolean consegnata() {
        return consegnata;
    }

    /** Sospende il caso finché la correzione non è consegnata. */
    void richiedi() {
        Assumptions.assumeTrue(consegnata,
                () -> "In attesa della correzione " + issue + " (" + descrizione + "): " + name());
    }
}
