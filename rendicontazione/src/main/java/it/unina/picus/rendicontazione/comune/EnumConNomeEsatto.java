package it.unina.picus.rendicontazione.comune;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.ValueDeserializerModifier;
import tools.jackson.databind.deser.std.DelegatingDeserializer;

/**
 * Nei record letti da {@link LettoreJsonRigoroso} un valore enumerato vale solo se il testo è il nome esatto di una
 * costante, come con {@link Enum#valueOf}. Jackson cerca anche il testo senza spazi ai bordi: qui quel testo è un
 * errore di formato sul campo.
 */
final class EnumConNomeEsatto extends ValueDeserializerModifier {

    private static final long serialVersionUID = 1L;

    @Override
    public ValueDeserializer<?> modifyEnumDeserializer(DeserializationConfig config, JavaType tipo,
            BeanDescription.Supplier descrizione, ValueDeserializer<?> lettore) {
        return new LettoreNomeEsatto(lettore);
    }

    /** Lascia la lettura a Jackson e scarta la costante trovata se il testo ricevuto non è il suo nome. */
    private static final class LettoreNomeEsatto extends DelegatingDeserializer {

        LettoreNomeEsatto(ValueDeserializer<?> lettore) {
            super(lettore);
        }

        @Override
        protected ValueDeserializer<?> newDelegatingInstance(ValueDeserializer<?> lettore) {
            return new LettoreNomeEsatto(lettore);
        }

        @Override
        public Object deserialize(JsonParser parser, DeserializationContext contesto) {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                return super.deserialize(parser, contesto);
            }
            String testo = parser.getString();
            Object valore = super.deserialize(parser, contesto);
            if (valore instanceof Enum<?> costante && costante.name().equals(testo)) {
                return valore;
            }
            return contesto.handleWeirdStringValue(handledType(), testo, "atteso il nome esatto di una costante");
        }
    }
}
