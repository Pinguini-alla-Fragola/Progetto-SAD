package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/** Accordo confermato dal Banco: resta ammesso solo l'annullamento. */
record StatoConfermata() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.CONFERMATA;
    }
}
