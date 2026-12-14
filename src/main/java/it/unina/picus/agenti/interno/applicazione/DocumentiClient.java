package it.unina.picus.agenti.interno.applicazione;

import java.net.URI;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;

/** Lettura del documento pubblicato da un client al suo {@code client_id}. */
public interface DocumentiClient {

    /**
     * Legge il documento del client.
     *
     * @param clientId indirizzo HTTPS del documento, già ammesso dal Banco
     * @param ammessi domini ammessi dal Banco, controllati di nuovo subito prima della richiesta
     * @return il client descritto
     * @throws it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException se il dominio non è ammesso, se
     *         il documento non si legge o non descrive un client pubblico utilizzabile
     */
    DocumentoClient leggi(URI clientId, DominiAmmessi ammessi);
}
