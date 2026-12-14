package it.unina.picus.utenze.interno.dominio;

import java.time.LocalDate;

/**
 * Testi che OPT e operatori leggono prima di attivare l'account (#262), con la versione registrata insieme alla
 * scelta. Finché il committente non approva i testi definitivi (#422) valgono versioni di prova, per sviluppo e
 * collaudo con dati sintetici: la pagina lo dice. Ogni scelta registra la versione letta; l'esclusione dalla
 * misurazione vale su qualunque versione.
 */
public enum TestoLegale {

    /** Termini e condizioni di PICUS: si accettano per attivare l'account. */
    TERMINI("Termini e condizioni di PICUS", "termini", "prova-2026-12-12-2", LocalDate.of(2026, 12, 12)),
    /** Informativa sulla misurazione delle aperture delle email: attiva per tutti, con l'esclusione dal profilo. */
    INFORMATIVA("Informativa sulla misurazione delle aperture delle email", "informativa", "prova-2026-12-12-2",
            LocalDate.of(2026, 12, 12));

    /** Percorso comune delle pagine dei testi, aperte anche senza accesso. */
    public static final String PERCORSO = "/legale/";

    private final String titolo;
    private final String nome;
    private final String versione;
    private final LocalDate data;

    TestoLegale(String titolo, String nome, String versione, LocalDate data) {
        this.titolo = titolo;
        this.nome = nome;
        this.versione = versione;
        this.data = data;
    }

    /** {@return titolo del testo} */
    public String titolo() {
        return titolo;
    }

    /** {@return ultimo segmento dell'indirizzo della pagina e nome del template} */
    public String nome() {
        return nome;
    }

    /** {@return versione in vigore, registrata con la scelta dell'account} */
    public String versione() {
        return versione;
    }

    /** {@return giorno dell'ultimo aggiornamento del testo} */
    public LocalDate data() {
        return data;
    }

    /** {@return indirizzo della pagina del testo} */
    public String indirizzo() {
        return PERCORSO + nome;
    }

    /** {@return {@code true} finché il testo è una versione di prova, non approvata dal committente} */
    public boolean diProva() {
        return versione.startsWith("prova-");
    }
}
