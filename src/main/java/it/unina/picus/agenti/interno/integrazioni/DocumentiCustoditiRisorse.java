package it.unina.picus.agenti.interno.integrazioni;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.DocumentiCustoditi;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Documenti custoditi letti all'avvio dai file JSON in {@value #PERCORSO}, uno per assistente, con lo stesso formato e
 * gli stessi controlli dei documenti pubblicati dai client. Un file non valido ferma l'avvio: un errore di
 * configurazione si vede subito, non al primo collegamento.
 */
@Component
class DocumentiCustoditiRisorse implements DocumentiCustoditi {

    static final String PERCORSO = "classpath*:agenti/documenti-custoditi/*.json";
    /** Campo proprio di PICUS: le origini a cui l'assistente rimanda il browser dopo il ritorno. */
    static final String ORIGINI_COMPLETAMENTO = "origini_completamento";
    private static final TypeReference<Map<String, Object>> OGGETTO = new TypeReference<>() {
    };

    private final Map<URI, DocumentoClient> documenti;

    DocumentiCustoditiRisorse(ResourcePatternResolver risorse) throws IOException {
        JsonMapper json = JsonMapper.builder().build();
        Map<URI, DocumentoClient> letti = new HashMap<>();
        for (Resource risorsa : risorse.getResources(PERCORSO)) {
            DocumentoClient documento = leggi(risorsa, json);
            if (letti.putIfAbsent(documento.clientId(), documento) != null) {
                throw new IllegalStateException("client_id ripetuto nei documenti custoditi: " + documento.clientId());
            }
        }
        documenti = Map.copyOf(letti);
    }

    @Override
    public Optional<DocumentoClient> documento(URI clientId) {
        return Optional.ofNullable(documenti.get(clientId));
    }

    private static DocumentoClient leggi(Resource risorsa, JsonMapper json) {
        try (InputStream corpo = risorsa.getInputStream()) {
            Map<String, Object> campi = json.readValue(corpo, OGGETTO);
            if (!(campi.get("client_id") instanceof String clientId)
                    || !DominiAmmessi.indirizzoDocumento(URI.create(clientId))) {
                throw new DocumentoClientNonValidoException("client_id non è un indirizzo HTTPS");
            }
            return DocumentoClient.leggi(URI.create(clientId), campi)
                    .conOriginiCompletamento(campi.get(ORIGINI_COMPLETAMENTO));
        } catch (IOException | JacksonException | IllegalArgumentException | DocumentoClientNonValidoException e) {
            throw new IllegalStateException("Documento custodito non leggibile: " + risorsa.getDescription(), e);
        }
    }
}
