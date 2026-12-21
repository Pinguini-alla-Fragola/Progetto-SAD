package it.unina.picus.catalogo.web;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Testo facoltativo: se il campo manca vale {@code null} e il comando applica il proprio valore predefinito, ma se è
 * indicato deve essere un testo. Un {@code null} esplicito è un errore di formato sul campo, come un numero.
 */
final class LettoreTestoFacoltativo extends ValueDeserializer<String> {

    @Override
    public String deserialize(JsonParser parser, DeserializationContext contesto) {
        if (parser.hasToken(JsonToken.VALUE_STRING)) {
            return parser.getString();
        }
        return (String) contesto.handleUnexpectedToken(String.class, parser);
    }

    @Override
    public Object getNullValue(DeserializationContext contesto) {
        return contesto.reportInputMismatch(String.class, "Valore null non ammesso");
    }

    @Override
    public Object getAbsentValue(DeserializationContext contesto) {
        return null;
    }
}
