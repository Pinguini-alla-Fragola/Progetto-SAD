package it.unina.picus.comunicazioni.interno.dominio;

/**
 * Controlla che un allegato binario già riconosciuto sia completo e si possa aprire, non solo che inizi con i byte
 * del suo formato: un file troncato o rovinato viene rifiutato all'invio invece di arrivare ai destinatari. Il
 * testo semplice non passa di qui, perché lo controlla per intero {@link TipoAllegato#riconosci(byte[])}.
 */
@FunctionalInterface
public interface VerificaStrutturaAllegato {

    /**
     * Indica se il file si può aprire.
     *
     * @param tipo tipo riconosciuto dal contenuto
     * @param contenuto contenuto del file, già entro la dimensione massima
     * @return vero se la struttura del file è valida
     */
    boolean integro(TipoAllegato tipo, byte[] contenuto);
}
