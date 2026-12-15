package it.unina.picus.agenti.interno.applicazione;

import java.net.URI;
import java.util.Optional;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;

/**
 * Documenti dei client che PICUS custodisce per gli assistenti che non ne pubblicano uno e non sanno registrarsi da
 * soli: la persona scrive a mano il loro {@code client_id}. Valgono le stesse regole dei documenti letti dalla rete:
 * il client si collega solo se il Banco ha ammesso il dominio del {@code client_id}.
 */
public interface DocumentiCustoditi {

    /**
     * Documento custodito per questo identificativo.
     *
     * @param clientId identificativo del client
     * @return il client descritto; vuoto se PICUS non custodisce un documento per questo identificativo
     */
    Optional<DocumentoClient> documento(URI clientId);
}
