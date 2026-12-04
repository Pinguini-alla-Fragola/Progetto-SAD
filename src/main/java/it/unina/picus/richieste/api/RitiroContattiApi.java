package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.UUID;

/** Comando con cui il Banco chiude un contatto rimasto in attesa di risposta (Q-19, #66). */
public interface RitiroContattiApi {

    /**
     * Ritira un contatto ancora in attesa lasciando la richiesta Presa in carico. Il contatto passa a
     * RITIRATO e il destinatario riceve un avviso CONTATTO_RITIRATO; una sua risposta successiva
     * riceve un conflitto e un avviso RISPOSTA_TARDIVA (#66). Un ritento restituisce il contatto
     * già ritirato.
     *
     * <p>L'erogatore ritirato è escluso dai candidati, dai nuovi contatti e dalle assegnazioni
     * della stessa pratica.</p>
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @param contattoId identificativo del contatto
     * @return contatto con l'esito RITIRATO
     * @throws SecurityException se l'attore non è il Banco
     * @throws RisorsaRichiesteNonTrovataException se la pratica non esiste o il contatto non le appartiene
     * @throws ConflittoRichiestaException se il contatto ha già una risposta o la pratica non è Presa in carico
     */
    ContattoDisponibilita ritiraContatto(IdentitaAutenticata attore, UUID richiestaId, UUID contattoId);
}
