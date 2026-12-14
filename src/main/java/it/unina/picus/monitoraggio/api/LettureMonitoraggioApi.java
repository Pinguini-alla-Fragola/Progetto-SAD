package it.unina.picus.monitoraggio.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Letture del monitoraggio trimestrale per gli altri moduli, con gli stessi controlli delle pagine. Le risposte
 * contengono solo stati, date e numeri: mai anagrafica, inquadramento, ore o costo di una singola scheda, e mai i nomi
 * degli operatori.
 */
public interface LettureMonitoraggioApi {

    /**
     * Avanzamento e totali di un trimestre, come nella pagina Monitoraggio del Banco.
     *
     * @param attore identità verificata del Banco
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @return schede ricevute e attese e somme delle voci, per operatori e OPT, più ore e costo complessivi
     * @throws SecurityException se l'attore non è il Banco
     */
    QuadroTrimestre quadro(IdentitaAutenticata attore, int anno, int trimestre);

    /**
     * Chi deve ancora inviare la scheda di un trimestre.
     *
     * @param attore identità verificata del Banco
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @return nomi delle OPT che non hanno inviato, al massimo {@value #OPT_MANCANTI_MASSIME}, e numero degli operatori
     *         che non hanno inviato
     * @throws SecurityException se l'attore non è il Banco
     */
    InviiMancanti mancanti(IdentitaAutenticata attore, int anno, int trimestre);

    /**
     * Stato della scheda dell'account per un trimestre, come nella pagina Compila.
     *
     * @param attore identità verificata di una OPT o di un operatore
     * @param anno anno del trimestre; {@code null} insieme a {@code trimestre} per l'ultimo trimestre concluso
     * @param trimestre numero del trimestre; {@code null} insieme ad {@code anno} per l'ultimo concluso
     * @return se la scheda è stata inviata, la sua versione, i numeri dell'attività e la finestra delle rettifiche
     * @throws SecurityException se l'attore non compila schede
     */
    StatoScheda scheda(IdentitaAutenticata attore, Integer anno, Integer trimestre);

    /** Numero massimo di OPT elencate per nome in {@link InviiMancanti}. */
    int OPT_MANCANTI_MASSIME = 100;

    /**
     * Un trimestre.
     *
     * @param anno anno
     * @param numero numero del trimestre, da 1 a 4
     */
    record Periodo(int anno, int numero) {}

    /**
     * Schede di un tipo in un trimestre.
     *
     * @param ricevute schede inviate
     * @param attese account attivi che devono inviare
     * @param voci somma di ciascuna voce dell'attività, per nome della voce
     * @param destinatari donne più uomini
     */
    record Avanzamento(long ricevute, long attese, Map<String, Long> voci, long destinatari) {
        public Avanzamento {
            voci = Map.copyOf(voci);
        }
    }

    /**
     * Ore e costo di tutte le schede degli operatori.
     *
     * @param schede schede sommate
     * @param ore ore complessive
     * @param costo costo complessivo
     */
    record OreECosto(long schede, BigDecimal ore, BigDecimal costo) {}

    /**
     * Quadro di un trimestre.
     *
     * @param periodo trimestre
     * @param operatori schede degli operatori
     * @param opt schede delle OPT
     * @param complessive ore e costo complessivi degli operatori
     */
    record QuadroTrimestre(Periodo periodo, Avanzamento operatori, Avanzamento opt, OreECosto complessive) {}

    /**
     * Chi manca in un trimestre.
     *
     * @param periodo trimestre
     * @param opt nomi delle OPT che non hanno inviato, in ordine alfabetico
     * @param optMancanti numero delle OPT che non hanno inviato
     * @param operatoriMancanti numero degli operatori che non hanno inviato
     */
    record InviiMancanti(Periodo periodo, List<String> opt, long optMancanti, long operatoriMancanti) {
        public InviiMancanti {
            opt = List.copyOf(opt);
        }
    }

    /**
     * Stato della scheda di un account in un trimestre.
     *
     * @param periodo trimestre
     * @param inviata {@code true} se la scheda è stata inviata
     * @param versione versione in vigore; {@code null} se non inviata
     * @param inviataIl istante del primo invio; {@code null} se non inviata
     * @param rettificataIl istante dell'ultima rettifica; {@code null} se mai rettificata
     * @param attivita numeri dell'attività della scheda inviata, per nome; vuota se non inviata
     * @param rettifiche stato della finestra delle rettifiche: {@code APERTA}, {@code CHIUSA} o {@code SCADUTA}
     * @param scadenzaRettifiche fine della finestra delle rettifiche; {@code null} se non prevista
     * @param ultimoConcluso trimestre che si compila adesso
     * @param inviati trimestri per cui l'account ha già inviato la scheda
     */
    record StatoScheda(Periodo periodo, boolean inviata, Integer versione, Instant inviataIl, Instant rettificataIl,
            Map<String, Integer> attivita, String rettifiche, Instant scadenzaRettifiche, Periodo ultimoConcluso,
            List<Periodo> inviati) {
        public StatoScheda {
            attivita = Map.copyOf(attivita);
            inviati = List.copyOf(inviati);
        }
    }
}
