package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.richieste.api.ConflittoRichiestaException;

/**
 * Risposta arrivata dopo il ritiro del contatto (#66). Resta un conflitto per il client, ma la
 * transazione che l'ha respinta si conferma, così l'avviso di risposta tardiva resta registrato.
 */
final class RispostaDopoIlRitiroException extends ConflittoRichiestaException {
    private static final long serialVersionUID = 1L;

    RispostaDopoIlRitiroException() {
        super("Il Banco ha ritirato il contatto");
    }
}
