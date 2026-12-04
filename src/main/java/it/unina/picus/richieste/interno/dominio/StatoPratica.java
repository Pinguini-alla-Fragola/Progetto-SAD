package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.util.Map;
import java.util.UUID;

/**
 * Comportamento della pratica nello stato persistito (pattern <em>State</em>).
 *
 * <p>Ogni stato concreto ridefinisce solo le transizioni che ammette; le altre conservano il
 * conflitto predefinito, con lo stesso messaggio per ogni stato di partenza. {@link RichiestaDiMisura}
 * resta il contesto: delega allo stato restituito da {@link StatiPratica#di} e ne applica il risultato.
 * Gli stati non conoscono i ruoli: chi può eseguire un comando lo decide {@link RegoleAccessoRichiesta}.
 */
public sealed interface StatoPratica permits StatoCreata, StatoPresaInCarico, StatoInProgrammazione,
        StatoConfermata, StatoRifiutata, StatoAnnullata {

    /** {@return valore persistito che corrisponde a questo stato} */
    StatoRichiesta codice();

    /**
     * Esegue la presa in carico esplicita del Banco.
     *
     * @param pratica pratica nello stato corrente
     * @return pratica Presa in carico
     * @throws ConflittoRichiestaException se la pratica non è Creata
     */
    default RichiestaDiMisura prendiInCarico(RichiestaDiMisura pratica) {
        throw new ConflittoRichiestaException("La richiesta non è Creata");
    }

    /**
     * Impone lo stato in cui si cercano, si interpellano e si assegnano gli erogatori.
     *
     * @param pratica pratica nello stato corrente
     * @throws ConflittoRichiestaException se la pratica non è Presa in carico
     */
    default void verificaRicercaAperta(RichiestaDiMisura pratica) {
        throw new ConflittoRichiestaException("La richiesta non è Presa in carico");
    }

    /**
     * Registra insieme assegnatario, ambito e passaggio In programmazione.
     *
     * @param pratica pratica nello stato corrente
     * @param accountId account dell'erogatore assegnato
     * @param ambito ambito dell'assegnazione
     * @return pratica In programmazione
     * @throws ConflittoRichiestaException se la pratica non è Presa in carico
     */
    default RichiestaDiMisura assegna(RichiestaDiMisura pratica, UUID accountId, AmbitoErogazione ambito) {
        throw new ConflittoRichiestaException("La richiesta non è Presa in carico");
    }

    /**
     * Conferma l'accordo con l'erogatore assegnato.
     *
     * @param pratica pratica nello stato corrente
     * @param dettagli accordo proposto
     * @return pratica Confermata
     * @throws ConflittoRichiestaException se la pratica non è In programmazione con erogatore assegnato
     */
    default RichiestaDiMisura conferma(RichiestaDiMisura pratica, DettagliAccordo dettagli) {
        throw new ConflittoRichiestaException("Serve una richiesta In programmazione con erogatore assegnato");
    }

    /**
     * Chiude la pratica con il rifiuto definitivo del Banco.
     *
     * @param pratica pratica nello stato corrente
     * @return pratica Rifiutata
     * @throws ConflittoRichiestaException se la pratica non è in ricerca o in programmazione
     */
    default RichiestaDiMisura rifiuta(RichiestaDiMisura pratica) {
        throw new ConflittoRichiestaException("Serve una richiesta Presa in carico o In programmazione");
    }

    /**
     * Annulla la pratica: l'annullamento è ammesso in qualsiasi stato (ADR-002) e conserva
     * assegnazione, accordo e stato di partenza. {@link StatoAnnullata} lo rende idempotente.
     *
     * @param pratica pratica nello stato corrente
     * @param motivo testo indicato da chi annulla
     * @return pratica Annullata
     * @throws DatiRichiestaNonValidiException se il motivo è obbligatorio e assente, oppure non è valido
     */
    default RichiestaDiMisura annulla(RichiestaDiMisura pratica, String motivo) {
        if (motivoAnnullamentoObbligatorio() && RegoleAnnullamento.eVuoto(motivo)) {
            throw new DatiRichiestaNonValidiException(Map.of("motivo", "Motivo obbligatorio"));
        }
        return pratica.annullata(RegoleAnnullamento.motivoDaRegistrare(motivo));
    }

    /** {@return se per annullare partendo da questo stato serve un motivo} */
    default boolean motivoAnnullamentoObbligatorio() {
        return true;
    }
}
