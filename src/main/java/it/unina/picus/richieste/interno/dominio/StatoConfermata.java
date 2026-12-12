package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.util.OptionalInt;

/** Accordo confermato dal Banco: resta ammesso solo l'annullamento. */
record StatoConfermata() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.CONFERMATA;
    }

    @Override
    public boolean appuntamentoInVigore() {
        return true;
    }

    @Override
    public boolean annullabilePerRevocaErogatore() {
        return true;
    }

    @Override
    public OptionalInt tappa() {
        return OptionalInt.of(3);
    }
}
