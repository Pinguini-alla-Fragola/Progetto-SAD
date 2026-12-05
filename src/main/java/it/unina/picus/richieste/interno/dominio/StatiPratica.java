package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Associa a ogni valore persistito il suo stato concreto. Lo {@code switch} è esaustivo: un nuovo
 * valore di {@link StatoRichiesta} senza stato concreto non compila.
 */
public final class StatiPratica {
    private static final StatoPratica CREATA = new StatoCreata();
    private static final StatoPratica PRESA_IN_CARICO = new StatoPresaInCarico();
    private static final StatoPratica IN_PROGRAMMAZIONE = new StatoInProgrammazione();
    private static final StatoPratica CONFERMATA = new StatoConfermata();
    private static final StatoPratica RIFIUTATA = new StatoRifiutata();
    private static final StatoPratica ANNULLATA = new StatoAnnullata();

    private StatiPratica() {
    }

    /**
     * Restituisce lo stato concreto del valore persistito.
     *
     * @param codice valore persistito della pratica
     * @return stato concreto, con {@link StatoPratica#codice()} uguale a {@code codice}
     * @throws NullPointerException se il valore manca
     */
    public static StatoPratica di(StatoRichiesta codice) {
        return switch (Objects.requireNonNull(codice, "stato")) {
            case CREATA -> CREATA;
            case PRESA_IN_CARICO -> PRESA_IN_CARICO;
            case IN_PROGRAMMAZIONE -> IN_PROGRAMMAZIONE;
            case CONFERMATA -> CONFERMATA;
            case RIFIUTATA -> RIFIUTATA;
            case ANNULLATA -> ANNULLATA;
        };
    }

    /**
     * Ricava dalle proprietà degli stati l'insieme di valori persistiti da usare nelle query, così
     * che nessun elenco di stati venga scritto a mano fuori da qui.
     *
     * @param proprieta proprietà che lo stato deve avere, ad esempio {@link StatoPratica#inCodaBanco}
     * @return valori persistiti degli stati che hanno la proprietà, non modificabile
     */
    public static Set<StatoRichiesta> codici(Predicate<? super StatoPratica> proprieta) {
        Objects.requireNonNull(proprieta, "proprieta");
        var codici = EnumSet.noneOf(StatoRichiesta.class);
        for (var codice : StatoRichiesta.values()) {
            if (proprieta.test(di(codice))) {
                codici.add(codice);
            }
        }
        return Collections.unmodifiableSet(codici);
    }
}
