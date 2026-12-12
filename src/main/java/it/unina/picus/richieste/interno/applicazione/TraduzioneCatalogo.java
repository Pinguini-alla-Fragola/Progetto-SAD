package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.catalogo.api.CatalogoApi.ErogatoreCompatibile;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;

/**
 * Confine con il Catalogo: traduce le opzioni compatibili nei tipi delle richieste e viceversa. Dentro il modulo,
 * nelle tabelle e nel JSON circolano solo i tipi delle richieste; un'opzione nuova o rinominata nel Catalogo si
 * nota qui, alla compilazione, invece che leggendo dati già salvati.
 */
final class TraduzioneCatalogo {

    private TraduzioneCatalogo() {
    }

    static ErogatoreCandidato erogatore(ErogatoreCompatibile opzione) {
        return new ErogatoreCandidato(opzione.accountId(), opzione.nomeVisualizzato(), opzione.tipo(),
                opzione.comuneCodice(), ambito(opzione.ambito()), opzione.altriComuni());
    }

    static AmbitoContatto ambito(AmbitoErogazione ambito) {
        return switch (ambito) {
            case STESSO_COMUNE -> AmbitoContatto.STESSO_COMUNE;
            case COMUNE_LIMITROFO -> AmbitoContatto.COMUNE_LIMITROFO;
            case CENTRO_PICUS_A_DISTANZA -> AmbitoContatto.CENTRO_PICUS_A_DISTANZA;
        };
    }

    static AmbitoErogazione ambito(AmbitoContatto ambito) {
        return switch (ambito) {
            case STESSO_COMUNE -> AmbitoErogazione.STESSO_COMUNE;
            case COMUNE_LIMITROFO -> AmbitoErogazione.COMUNE_LIMITROFO;
            case CENTRO_PICUS_A_DISTANZA -> AmbitoErogazione.CENTRO_PICUS_A_DISTANZA;
        };
    }
}
