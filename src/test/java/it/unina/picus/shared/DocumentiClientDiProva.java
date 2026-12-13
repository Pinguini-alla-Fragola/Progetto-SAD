package it.unina.picus.shared;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import it.unina.picus.agenti.interno.applicazione.DocumentiClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;

/**
 * Documenti dei client degli assistenti, senza rete: rispondono solo quelli che i test pubblicano. Gli altri indirizzi
 * si comportano come un documento che non si legge.
 */
public class DocumentiClientDiProva implements DocumentiClient {

    private final Map<URI, DocumentoClient> pubblicati = new ConcurrentHashMap<>();

    /**
     * Pubblica il documento di un client al suo indirizzo.
     *
     * @param documento client descritto; l'indirizzo è il suo {@code client_id}
     */
    public void pubblica(DocumentoClient documento) {
        pubblicati.put(documento.clientId(), documento);
    }

    @Override
    public DocumentoClient leggi(URI clientId) {
        DocumentoClient documento = pubblicati.get(clientId);
        if (documento == null) {
            throw new DocumentoClientNonValidoException("documento di prova non pubblicato");
        }
        return documento;
    }
}
