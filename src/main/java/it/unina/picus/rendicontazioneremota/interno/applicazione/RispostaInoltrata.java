package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Risposta del servizio da restituire al browser. Il corpo arriva mentre lo si copia: chi la riceve la chiude.
 *
 * @param stato stato HTTP
 * @param intestazioni intestazioni della risposta, per nome
 * @param corpo corpo della risposta, eventualmente vuoto
 */
public record RispostaInoltrata(int stato, Map<String, List<String>> intestazioni, InputStream corpo)
        implements Closeable {

    public RispostaInoltrata {
        intestazioni = Map.copyOf(intestazioni);
        Objects.requireNonNull(corpo, "corpo");
    }

    @Override
    public void close() throws IOException {
        corpo.close();
    }
}
