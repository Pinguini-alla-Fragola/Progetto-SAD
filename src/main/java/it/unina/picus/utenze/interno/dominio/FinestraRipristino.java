package it.unina.picus.utenze.interno.dominio;

import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Periodo, contato dalla revoca, in cui PICUS conserva i dati di un account revocato (#42): cinque anni. Entro il
 * periodo un'OPT riattivata ritrova il proprio profilo; dopo, i dati sono scaduti e riparte da un profilo vuoto (#65).
 *
 * <p>La regola è una sola: i dati sono conservati fino alla {@link #scadenza} esclusa. La usano la scheda del Banco,
 * la riattivazione e la ricerca degli account con dati scaduti, così danno lo stesso esito anche per una revoca del
 * 29 febbraio, che scade il 28 febbraio dell'anno di scadenza.</p>
 */
public final class FinestraRipristino {

    private final Period durata;

    /**
     * @param durata periodo di conservazione dopo la revoca, positivo
     * @throws IllegalArgumentException se il periodo è zero o negativo
     */
    public FinestraRipristino(Period durata) {
        Objects.requireNonNull(durata, "durata obbligatoria");
        if (durata.isZero() || durata.isNegative()) {
            throw new IllegalArgumentException("La conservazione dopo la revoca deve durare più di zero giorni");
        }
        this.durata = durata;
    }

    /**
     * Istante in cui finisce la conservazione dei dati di un account revocato, mostrato anche al Banco.
     *
     * @param revocatoIl istante della revoca
     * @return primo istante in cui i dati sono scaduti
     */
    public Instant scadenza(Instant revocatoIl) {
        return revocatoIl.atOffset(ZoneOffset.UTC).plus(durata).toInstant();
    }

    /**
     * Dice se i dati di un account sono ancora conservati. Un account senza data di revoca non è revocato: i suoi dati
     * restano conservati.
     *
     * @param revocatoIl istante della revoca, oppure {@code null} per un account non revocato
     * @param ora istante di riferimento
     * @return {@code true} prima della scadenza, {@code false} dalla scadenza in poi
     */
    public boolean datiConservati(Instant revocatoIl, Instant ora) {
        return revocatoIl == null || ora.isBefore(scadenza(revocatoIl));
    }
}
