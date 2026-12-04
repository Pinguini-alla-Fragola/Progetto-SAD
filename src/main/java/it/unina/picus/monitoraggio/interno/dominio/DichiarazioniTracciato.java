package it.unina.picus.monitoraggio.interno.dominio;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

import java.util.List;

/**
 * Dichiarazioni già registrate con un tracciato: i periodi rendicontati e i codici di categoria usati. Ogni
 * tracciato ha la sua implementazione, così un tracciato nuovo non richiede di modificare l'archivio delle versioni.
 */
public interface DichiarazioniTracciato {

    /** {@return tracciato a cui appartengono le dichiarazioni} */
    TracciatoMonitoraggio tracciato();

    /** {@return periodi con almeno una dichiarazione, in ordine cronologico} */
    List<Trimestre> periodiRendicontati();

    /**
     * Codici di categoria già dichiarati nel trimestre, che una versione pubblicata su quel trimestre deve coprire.
     *
     * @param trimestre periodo di riferimento
     * @return codici distinti in ordine alfabetico
     */
    List<String> codiciDichiarati(Trimestre trimestre);
}
