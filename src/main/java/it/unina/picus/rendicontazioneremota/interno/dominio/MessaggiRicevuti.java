package it.unina.picus.rendicontazioneremota.interno.dominio;

import java.time.Instant;
import java.util.UUID;

/** Messaggi del servizio della rendicontazione già elaborati, per identificativo della busta. */
public interface MessaggiRicevuti {

    /**
     * Segna il messaggio come elaborato, nella transazione che lo elabora: se la transazione si annulla, il messaggio
     * torna da elaborare.
     *
     * @param idMessaggio identificativo della busta
     * @param istante istante di ricezione
     * @return {@code true} la prima volta, {@code false} se il messaggio era già stato elaborato
     */
    boolean primaVolta(UUID idMessaggio, Instant istante);

    /**
     * Dimentica i messaggi ricevuti prima dell'istante: il broker non li riconsegna più.
     *
     * @param limite istante oltre il quale si conservano
     * @return righe cancellate
     */
    int dimenticaPrimaDi(Instant limite);
}
