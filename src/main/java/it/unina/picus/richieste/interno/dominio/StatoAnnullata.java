package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/** Stato terminale: ogni comando è in conflitto, tranne la ripetizione dell'annullamento. */
record StatoAnnullata() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.ANNULLATA;
    }

    /** La ripetizione è idempotente: restituisce la pratica invariata e ignora il nuovo motivo. */
    @Override
    public RichiestaDiMisura annulla(RichiestaDiMisura pratica, String motivo) {
        return pratica;
    }

    @Override
    public boolean motivoAnnullamentoObbligatorio() {
        return false;
    }
}
