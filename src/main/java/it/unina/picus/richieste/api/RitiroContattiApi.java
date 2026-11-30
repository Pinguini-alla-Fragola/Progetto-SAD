package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.UUID;

/** Comando con cui il Banco chiude un contatto rimasto in attesa di risposta. */
public interface RitiroContattiApi {

    /**
     * {@code POST /api/richieste/{id}/contatti/{contattoId}/ritiro}, riservata al Banco con CSRF.
     * Il corpo può mancare oppure contenere un {@code motivo} testuale facoltativo.
     * Restituisce 200 e il contatto in stato RITIRATO. La richiesta rimane PRESA_IN_CARICO e
     * il destinatario riceve un avviso CONTATTO_RITIRATO. Un ritento restituisce l'esito già registrato.
     * Risponde con 400 per il corpo non valido, 401 senza sessione, 403 per ruolo o CSRF,
     * 404 se il contatto non appartiene alla pratica e 409 se il contatto ha già ricevuto una risposta
     * o la pratica non consente il ritiro.
     *
     * <p>Una risposta tardiva del destinatario riceve 409 con codice CONTATTO_RITIRATO e
     * genera un avviso RISPOSTA_TARDIVA. L'erogatore ritirato è escluso dai candidati
     * e dalle assegnazioni successive della stessa pratica.</p>
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @param contattoId identificativo del contatto
     * @param motivo eventuale motivo del ritiro
     * @return contatto con l’esito RITIRATO
     */
    ContattoDisponibilita ritiraContatto(IdentitaAutenticata attore, UUID richiestaId,
                                        UUID contattoId, String motivo);
}
