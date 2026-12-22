package it.unina.picus.richieste.interno.applicazione;

import java.util.Set;

import org.springframework.stereotype.Component;

import it.unina.picus.richieste.api.CicloRichiestaApi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.richieste.interno.dominio.StatoPratica;

/** Chiede agli stati della pratica a quale gruppo appartengono: un nuovo stato entra da solo in quello giusto. */
@Component
class CicloRichiesta implements CicloRichiestaApi {

    @Override
    public Set<StatoRichiesta> aperti() {
        return StatiPratica.codici(StatoPratica::inCodaBanco);
    }

    @Override
    public Set<StatoRichiesta> esiti() {
        return StatiPratica.codici(StatoPratica::esito);
    }
}
