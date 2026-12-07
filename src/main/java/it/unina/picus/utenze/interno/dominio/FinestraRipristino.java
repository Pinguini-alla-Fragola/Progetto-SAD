package it.unina.picus.utenze.interno.dominio;

import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Periodo, contato dalla revoca, in cui PICUS conserva i dati di un account revocato (#42): cinque anni. Entro il
 * periodo un'OPT riattivata ritrova il proprio profilo; dopo, i dati sono scaduti e riparte da un profilo vuoto (#65).
 *
 * <p>Il confronto usa sempre {@link #limiteRevoche}: i dati di un account revocato a quell'istante, o prima, sono
 * scaduti. Così la riattivazione e chi cerca gli account scaduti decidono allo stesso modo, anche il 29 febbraio.</p>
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
     * Istante di revoca oltre il quale, andando indietro nel tempo, i dati sono scaduti a una certa data.
     *
     * @param ora istante di riferimento
     * @return i dati degli account revocati a questo istante o prima sono scaduti
     */
    public Instant limiteRevoche(Instant ora) {
        return ora.atOffset(ZoneOffset.UTC).minus(durata).toInstant();
    }

    /**
     * Dice se il profilo di un account revocato è ancora conservato. Un account revocato prima che PICUS
     * registrasse la data di revoca non ha una data: i suoi dati si considerano conservati.
     *
     * @param revocatoIl istante della revoca, oppure {@code null} se non registrato
     * @param ora istante di riferimento
     * @return {@code true} se il profilo si può ancora ripristinare
     */
    public boolean profiloConservato(Instant revocatoIl, Instant ora) {
        return revocatoIl == null || revocatoIl.isAfter(limiteRevoche(ora));
    }

    /**
     * Ultimo giorno indicativo della conservazione, da mostrare al Banco.
     *
     * @param revocatoIl istante della revoca
     * @return istante in cui il periodo di conservazione termina
     */
    public Instant scadenza(Instant revocatoIl) {
        return revocatoIl.atOffset(ZoneOffset.UTC).plus(durata).toInstant();
    }
}
