package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/** Pratica ricevuta e in attesa della presa in carico del Banco. */
record StatoCreata() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.CREATA;
    }

    @Override
    public RichiestaDiMisura prendiInCarico(RichiestaDiMisura pratica) {
        return pratica.transita(StatoRichiesta.PRESA_IN_CARICO, pratica.erogatoreId(), pratica.erogatoreAmbito(),
                pratica.accordo());
    }

    /** Il motivo è facoltativo: nessuno ha ancora lavorato la pratica. */
    @Override
    public boolean motivoAnnullamentoObbligatorio() {
        return false;
    }
}
