package it.unina.picus.monitoraggio.web;

import java.math.BigInteger;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Legge un conteggio intero. I client JavaScript possono inviare come testo i conteggi oltre la propria precisione
 * intera: un testo è accettato solo in quel caso, come numero decimale senza zeri iniziali che sta in un
 * {@code long}. Numeri con decimali, booleani e altri testi sono errori di formato.
 */
final class LettoreConteggio extends ValueDeserializer<Long> {

    /** Intero più grande che un client JavaScript rappresenta senza perdere precisione. */
    static final long MASSIMO_INTERO_SICURO_JS = 9_007_199_254_740_991L;

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext contesto) {
        if (parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
            return parser.getLongValue();
        }
        if (parser.hasToken(JsonToken.VALUE_STRING) && oltreLaPrecisioneJs(parser.getString())) {
            return Long.valueOf(parser.getString());
        }
        return (Long) contesto.handleUnexpectedToken(Long.class, parser);
    }

    private static boolean oltreLaPrecisioneJs(String testo) {
        return testo.matches("[1-9]\\d{15,18}") && new BigInteger(testo).bitLength() < Long.SIZE
                && Long.parseLong(testo) > MASSIMO_INTERO_SICURO_JS;
    }
}
