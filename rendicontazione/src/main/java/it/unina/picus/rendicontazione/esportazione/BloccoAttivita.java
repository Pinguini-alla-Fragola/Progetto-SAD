package it.unina.picus.rendicontazione.esportazione;

import java.util.Map;
import java.util.function.ToLongFunction;

import it.unina.picus.rendicontazione.dominio.Voce;
import it.unina.picus.rendicontazione.comune.MappaCompleta;

/**
 * Blocco dell'attività del modello del committente, uguale nei tre file: ogni voce sta a un numero fisso di righe da
 * quella del trimestre. Il blocco ha anche il numero dei destinatari finali e i due totali di controllo del modello,
 * donne più uomini e somma delle fasce d'età, che sono formule.
 */
final class BloccoAttivita {

    private static final Map<Voce, Integer> RIGHE = MappaCompleta.di(Voce.class, Map.ofEntries(
            Map.entry(Voce.NUCLEI_INCONTRATI, 3),
            Map.entry(Voce.DONNE, 7),
            Map.entry(Voce.UOMINI, 9),
            Map.entry(Voce.ETA_MINORI, 14),
            Map.entry(Voce.ETA_18_29, 16),
            Map.entry(Voce.ETA_30_64, 18),
            Map.entry(Voce.ETA_DA_65, 20),
            Map.entry(Voce.DISABILITA, 25),
            Map.entry(Voce.PAESI_TERZI, 27),
            Map.entry(Voce.STRANIERI_MINORANZE, 29),
            Map.entry(Voce.SENZA_DIMORA, 31),
            Map.entry(Voce.NUCLEI_SERVIZI_PUBBLICI, 34),
            Map.entry(Voce.NUCLEI_SERVIZI_PRIVATI, 36)));
    private static final int DESTINATARI = 5;
    private static final int TOTALE_SESSI = 11;
    private static final int TOTALE_ETA = 22;

    private BloccoAttivita() {
    }

    /**
     * @param compilazione file da compilare
     * @param colonna colonna dei valori
     * @param rigaTrimestre riga del trimestre nel modello
     * @param valori valore di ogni voce
     */
    static void scrivi(ModelloXlsx.Compilazione compilazione, String colonna, int rigaTrimestre,
            ToLongFunction<Voce> valori) {
        RIGHE.forEach((voce, scarto) -> compilazione.numero(colonna + (rigaTrimestre + scarto), valori.applyAsLong(voce)));
        long destinatari = valori.applyAsLong(Voce.DONNE) + valori.applyAsLong(Voce.UOMINI);
        long eta = valori.applyAsLong(Voce.ETA_MINORI) + valori.applyAsLong(Voce.ETA_18_29)
                + valori.applyAsLong(Voce.ETA_30_64) + valori.applyAsLong(Voce.ETA_DA_65);
        compilazione.numero(colonna + (rigaTrimestre + DESTINATARI), destinatari)
                .numero(colonna + (rigaTrimestre + TOTALE_SESSI), destinatari)
                .numero(colonna + (rigaTrimestre + TOTALE_ETA), eta);
    }
}
