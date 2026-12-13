package it.unina.picus.rendicontazione.comune;

import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractHttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotWritableException;

import java.io.IOException;

/**
 * Convertitore HTTP dei soli record annotati con {@link JsonRigoroso}: li legge con {@link LettoreJsonRigoroso}
 * sia da {@code @RequestBody} sia da {@code @RequestPart}. Non scrive risposte.
 */
final class ConvertitoreJsonRigoroso extends AbstractHttpMessageConverter<Object> {

    private final LettoreJsonRigoroso lettore;

    ConvertitoreJsonRigoroso(LettoreJsonRigoroso lettore) {
        super(MediaType.APPLICATION_JSON, new MediaType("application", "*+json"));
        this.lettore = lettore;
    }

    @Override
    protected boolean supports(Class<?> tipo) {
        return LettoreJsonRigoroso.gestisce(tipo);
    }

    @Override
    public boolean canWrite(Class<?> tipo, MediaType mediaType) {
        return false;
    }

    @Override
    protected Object readInternal(Class<?> tipo, HttpInputMessage input) throws IOException {
        return lettore.leggi(input.getBody(), tipo);
    }

    @Override
    protected void writeInternal(Object corpo, HttpOutputMessage output) {
        throw new HttpMessageNotWritableException("Tipo riservato all'ingresso HTTP");
    }
}
