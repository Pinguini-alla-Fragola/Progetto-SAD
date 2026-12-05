package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Duration;
import java.time.Instant;

import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.EsitoSpedizione;

/**
 * Quante volte e quando si riprova un avviso email non riuscito. Dopo un errore del server di posta l'avviso torna
 * in coda con un'attesa che raddoppia a ogni tentativo (1, 2, 4 e 8 minuti); al quinto errore diventa
 * {@link StatoAvvisoEmail#NON_RIUSCITO} e solo il Banco può rimetterlo in coda. Così un guasto breve si supera da
 * solo, e un guasto lungo non tiene occupato il lavoro di spedizione.
 */
public final class TentativiAvvisoEmail {

    /** Tentativi automatici per ogni giro, compreso il primo. */
    public static final int MASSIMO_TENTATIVI = 5;

    /**
     * Per quanto un avviso preso in carico resta riservato a chi lo spedisce. Supera di molto i tempi massimi del
     * server di posta: se il processo si ferma a metà, scaduta la riserva l'avviso torna disponibile.
     */
    public static final Duration DURATA_PRENOTAZIONE = Duration.ofMinutes(5);

    static final Duration PRIMA_ATTESA = Duration.ofMinutes(1);

    private TentativiAvvisoEmail() {
    }

    /**
     * Decide lo stato dell'avviso dopo un tentativo.
     *
     * @param spedizione esito della spedizione
     * @param tentativo numero del tentativo appena fatto, da 1
     * @param ora istante dell'esito
     * @return stato da registrare e, se l'avviso resta in coda, quando riprovarlo
     */
    public static EsitoAvvisoEmail dopo(EsitoSpedizione spedizione, int tentativo, Instant ora) {
        return switch (spedizione) {
            case INVIATA -> EsitoAvvisoEmail.definitivo(StatoAvvisoEmail.INVIATO);
            case SIMULATA -> EsitoAvvisoEmail.definitivo(StatoAvvisoEmail.SIMULATO);
            case NON_RIUSCITA -> dopoErrore(tentativo, ora);
        };
    }

    private static EsitoAvvisoEmail dopoErrore(int tentativo, Instant ora) {
        if (tentativo >= MASSIMO_TENTATIVI) {
            return EsitoAvvisoEmail.definitivo(StatoAvvisoEmail.NON_RIUSCITO);
        }
        Duration attesa = PRIMA_ATTESA.multipliedBy(1L << (Math.max(tentativo, 1) - 1));
        return new EsitoAvvisoEmail(StatoAvvisoEmail.IN_CODA, ora.plus(attesa));
    }
}
