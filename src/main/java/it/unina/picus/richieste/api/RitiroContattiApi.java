package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.NoSuchElementException;
import java.util.UUID;

/** Comando con cui il Banco chiude un contatto rimasto in attesa di risposta. */
public interface RitiroContattiApi {

    /**
     * Ritira un contatto pendente lasciando la richiesta in carico al Banco. Il destinatario
     * riceve un avviso CONTATTO_RITIRATO. Un ritento restituisce l'esito già registrato.
     *
     * <p>Il caso d'uso di risposta rifiuta una risposta tardiva per conflitto di stato e
     * genera un avviso RISPOSTA_TARDIVA. L'erogatore ritirato è escluso dai candidati
     * e dalle assegnazioni successive della stessa pratica.</p>
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @param contattoId identificativo del contatto
     * @param motivo eventuale motivo del ritiro
     * @return contatto con l’esito RITIRATO
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il motivo fornito non è valido
     * @throws NoSuchElementException se la pratica non esiste o il contatto non le appartiene
     * @throws IllegalStateException se il contatto ha già ricevuto risposta o la pratica non consente il ritiro
     */
    ContattoDisponibilita ritiraContatto(IdentitaAutenticata attore, UUID richiestaId,
                                        UUID contattoId, String motivo);
}
