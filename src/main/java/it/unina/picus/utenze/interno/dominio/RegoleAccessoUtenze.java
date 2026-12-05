package it.unina.picus.utenze.interno.dominio;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Chi può gestire gli account di OPT e Operatori. */
public final class RegoleAccessoUtenze {

    private RegoleAccessoUtenze() {
    }

    public static void verificaBanco(IdentitaAutenticata attore) {
        boolean banco = attore != null && attore.accountId() != null && attore.ruolo() == RuoloUtente.BANCO;
        ControlloAccesso.richiedi(banco, "Gestione degli account riservata al Banco");
    }
}
