package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.util.List;

import it.unina.picus.registro.api.AnnotazioniApi;

/** Crea {@link StrumentiAssistenti} fuori dal suo package, per provarli con il filtro e il server MCP. */
public final class StrumentiDiProva {

    private StrumentiDiProva() {
    }

    public static StrumentiAssistenti crea(List<StrumentoAssistente> strumenti, AnnotazioniApi registro,
            Clock orologio, ConfermaAzioni conferme) {
        return new StrumentiAssistenti(strumenti, registro, orologio, conferme);
    }
}
