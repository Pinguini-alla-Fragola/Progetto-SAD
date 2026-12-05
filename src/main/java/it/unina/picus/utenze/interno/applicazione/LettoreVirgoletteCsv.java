package it.unina.picus.utenze.interno.applicazione;

import java.io.FilterReader;
import java.io.IOException;
import java.io.Reader;

/**
 * Rifiuta le virgolette fuori posizione che Commons CSV tratterebbe come testo letterale: dentro un campo non
 * quotato oppure subito dopo la chiusura di un campo quotato.
 */
final class LettoreVirgoletteCsv extends FilterReader {

    private enum Stato {
        INIZIO_CAMPO, NON_QUOTATO, QUOTATO, DOPO_VIRGOLETTE
    }

    private final char delimitatore;
    private Stato stato = Stato.INIZIO_CAMPO;

    LettoreVirgoletteCsv(Reader lettore, char delimitatore) {
        super(lettore);
        this.delimitatore = delimitatore;
    }

    @Override
    public int read() throws IOException {
        int carattere = super.read();
        if (carattere != -1) {
            verifica(carattere);
        }
        return carattere;
    }

    @Override
    public int read(char[] buffer, int offset, int lunghezza) throws IOException {
        int letti = super.read(buffer, offset, lunghezza);
        for (int i = 0; i < letti; i++) {
            verifica(buffer[offset + i]);
        }
        return letti;
    }

    private void verifica(int carattere) throws IOException {
        boolean separatore = carattere == delimitatore || carattere == '\r' || carattere == '\n';
        boolean virgolette = carattere == '"';
        stato = switch (stato) {
            case INIZIO_CAMPO -> inizioCampo(virgolette, separatore);
            case NON_QUOTATO -> campoNonQuotato(virgolette, separatore);
            case QUOTATO -> virgolette ? Stato.DOPO_VIRGOLETTE : Stato.QUOTATO;
            case DOPO_VIRGOLETTE -> dopoVirgolette(virgolette, separatore);
        };
    }

    private static Stato inizioCampo(boolean virgolette, boolean separatore) {
        if (virgolette) {
            return Stato.QUOTATO;
        }
        return separatore ? Stato.INIZIO_CAMPO : Stato.NON_QUOTATO;
    }

    private static Stato campoNonQuotato(boolean virgolette, boolean separatore) throws IOException {
        if (virgolette) {
            throw new IOException("Virgolette in un campo non quotato");
        }
        return separatore ? Stato.INIZIO_CAMPO : Stato.NON_QUOTATO;
    }

    /** Dopo virgolette in un campo quotato: due virgolette di seguito sono un carattere, poi serve un separatore. */
    private static Stato dopoVirgolette(boolean virgolette, boolean separatore) throws IOException {
        if (virgolette) {
            return Stato.QUOTATO;
        }
        if (!separatore) {
            throw new IOException("Carattere dopo la chiusura del campo quotato");
        }
        return Stato.INIZIO_CAMPO;
    }
}
