package it.unina.picus.catalogo.web;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Booleano facoltativo: se il campo manca vale {@code null} e il comando applica il proprio valore predefinito, ma se
 * è indicato deve essere {@code true} o {@code false}. Un {@code null} esplicito è un errore di formato sul campo,
 * come un testo o un numero.
 */
final class LettoreBooleanoFacoltativo extends ValueDeserializer<Boolean> {

    @Override
    public Boolean deserialize(JsonParser parser, DeserializationContext contesto) {
        if (parser.hasToken(JsonToken.VALUE_TRUE) || parser.hasToken(JsonToken.VALUE_FALSE)) {
            return parser.getBooleanValue();
        }
        return (Boolean) contesto.handleUnexpectedToken(Boolean.class, parser);
    }

    @Override
    public Object getNullValue(DeserializationContext contesto) {
        return contesto.reportInputMismatch(Boolean.class, "Valore null non ammesso");
    }

    @Override
    public Object getAbsentValue(DeserializationContext contesto) {
        return null;
    }
}
