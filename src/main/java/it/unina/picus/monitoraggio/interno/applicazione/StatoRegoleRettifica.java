package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Instant;

import it.unina.picus.monitoraggio.interno.persistenza.FinestraRettificaJpa;

/**
 * Regole di una finestra di rettifica per il Banco, con la revisione da rimandare al salvataggio.
 *
 * @param correzioniAbilitate rettifiche ammesse
 * @param scadenzaCorrezioni ultimo istante ammesso; {@code null} se non c'è
 * @param versioneRecord revisione delle regole lette
 */
public record StatoRegoleRettifica(boolean correzioniAbilitate, Instant scadenzaCorrezioni, long versioneRecord) {

    static StatoRegoleRettifica di(FinestraRettificaJpa regole) {
        return new StatoRegoleRettifica(regole.isCorrezioniAbilitate(), regole.getScadenzaCorrezioni(),
                regole.getVersioneRecord());
    }
}
