package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * Pratica conclusa letta dall'archivio degli esiti, con l'istante del suo esito attuale.
 *
 * @param richiesta pratica Confermata, Rifiutata o Annullata
 * @param esitoIl istante della transizione verso lo stato attuale; {@code null} per gli esiti precedenti allo
 *                storico delle transizioni, di cui la data non è nota
 */
public record EsitoArchiviato(RichiestaDiMisura richiesta, Instant esitoIl) {

    public EsitoArchiviato {
        Objects.requireNonNull(richiesta, "richiesta");
    }
}
