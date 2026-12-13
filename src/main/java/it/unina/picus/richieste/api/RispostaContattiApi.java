package it.unina.picus.richieste.api;

import java.util.Optional;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Risposta del destinatario a una richiesta di disponibilità, per gli altri moduli, con gli stessi controlli della
 * pagina del contatto: la usano le azioni preparate dagli assistenti AI e confermate dall'utente in PICUS.
 */
public interface RispostaContattiApi {

    /**
     * Registra la risposta del destinatario; la richiesta resta Presa in carico.
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoId contatto a cui si risponde
     * @param disponibile {@code true} per dare disponibilità, {@code false} per rifiutare
     * @return contatto con l'esito registrato
     * @throws SecurityException se l'attore non è un erogatore o non è il destinatario
     * @throws java.util.NoSuchElementException se il contatto o la richiesta non esistono
     * @throws ConflittoRichiestaException se il contatto non è più in attesa, anche perché il Banco l'ha ritirato, o
     *         la richiesta non è Presa in carico
     */
    ContattoDisponibilita rispondiDisponibilita(IdentitaAutenticata attore, UUID contattoId, boolean disponibile);

    /**
     * Applica le stesse regole della pagina conservando l’avviso di risposta tardiva nella transazione chiamante.
     *
     * @param attore destinatario autenticato
     * @param contattoId contatto a cui si risponde
     * @param disponibile disponibilità indicata
     * @return risposta registrata, oppure vuoto quando il Banco ha già ritirato il contatto
     */
    Optional<ContattoDisponibilita> rispondiSeNonRitirato(IdentitaAutenticata attore, UUID contattoId,
            boolean disponibile);
}
