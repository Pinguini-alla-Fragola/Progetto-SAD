package it.unina.picus.richieste.interno.dominio;

import java.util.OptionalInt;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Ricerca chiusa dal Banco per assenza di soluzioni praticabili.
 *
 * <p>Resta annullabile con motivo, come oggi (ADR-002: annullamento in qualsiasi stato). Se il team
 * deciderà che il rifiuto è terminale (ambiguità A-01), basterà ridefinire qui l'annullamento.
 */
record StatoRifiutata() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.RIFIUTATA;
    }

    /** Il rifiuto ferma la ricerca, oppure la programmazione se l'erogatore era già assegnato. */
    @Override
    public OptionalInt tappaRaggiunta(RichiestaDiMisura pratica) {
        return StatiPratica.di(pratica.erogatoreId() != null ? StatoRichiesta.IN_PROGRAMMAZIONE
                : StatoRichiesta.PRESA_IN_CARICO).tappa();
    }
}
