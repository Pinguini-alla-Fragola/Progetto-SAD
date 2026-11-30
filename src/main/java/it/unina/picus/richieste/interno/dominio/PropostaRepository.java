package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.ProposteAppuntamentoApi.PropostaAppuntamento;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Stato;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistenza delle proposte, aggiornata sotto il lock della richiesta. */
public interface PropostaRepository {
    List<PropostaAppuntamento> elenco(UUID richiestaId);
    Optional<PropostaAppuntamento> corrente(UUID richiestaId);
    void registra(UUID richiestaId, PropostaAppuntamento proposta);
    void aggiornaStato(UUID propostaId, Stato stato);
}
