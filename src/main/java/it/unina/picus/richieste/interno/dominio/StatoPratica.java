package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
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
     * Comandi che lo stato ammette, a prescindere da chi li esegue. Coincide con le transizioni
     * ridefinite dallo stato concreto; l'annullamento è ammesso ovunque tranne che in Annullata,
     * dove la ripetizione resta idempotente ma non viene proposta.
     *
     * @return comandi ammessi, non modificabile
     */
    default Set<AzioneRichiesta> azioniAmmesse() {
        return Set.of(AzioneRichiesta.ANNULLA);
    }

    /**
     * Stati in cui la pratica può passare da questo, cioè gli archi del ciclo di vita (ADR-002). Ogni transizione
     * salvata deve seguirne uno: {@link Transizione} lo verifica prima della scrittura. La ripetizione
     * dell'annullamento non cambia stato e non è un arco.
     *
     * @return stati di arrivo ammessi, non modificabile; per difetto solo Annullata
     */
    default Set<StatoRichiesta> successori() {
        return Set.of(StatoRichiesta.ANNULLATA);
    }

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
     * Impone uno stato che mostra al Banco gli erogatori compatibili.
     *
     * @param pratica pratica su cui si verifica la consultazione
     * @throws ConflittoRichiestaException se lo stato non mostra più gli erogatori compatibili
     */
    default void verificaCandidatiConsultabili(RichiestaDiMisura pratica) {
        if (!candidatiConsultabili()) {
            verificaRicercaAperta(pratica);
        }
    }

    /**
     * Verifica che l'erogatore si possa interpellare per l'opzione indicata: durante la ricerca, senza altri contatti in
     * attesa, con un'opzione compatibile e mai ritirata, e per il Centro PICUS a distanza solo dopo i locali.
     *
     * @param pratica pratica nello stato corrente
     * @param erogatoreId erogatore da interpellare
     * @param ambito opzione per cui lo si interpella
     * @param ricerca contatti e opzioni compatibili della pratica
     * @throws ConflittoRichiestaException se la pratica non è Presa in carico o la ricerca non lo consente
     * @throws DatiRichiestaNonValidiException se l'opzione non è compatibile con la pratica
     */
    default void verificaInterpello(RichiestaDiMisura pratica, UUID erogatoreId, AmbitoContatto ambito,
            RicercaPratica ricerca) {
        verificaRicercaAperta(pratica);
    }

    /**
     * Registra insieme assegnatario, ambito e passaggio In programmazione, verso l'erogatore che ha dato disponibilità.
     *
     * @param pratica pratica nello stato corrente
     * @param contatto contatto con cui l'erogatore ha dato disponibilità
     * @param ricerca contatti e opzioni compatibili della pratica
     * @return pratica In programmazione
     * @throws ConflittoRichiestaException se la pratica non è Presa in carico o la ricerca non consente l'assegnazione
     */
    default RichiestaDiMisura assegna(RichiestaDiMisura pratica, ContattoDisponibilita contatto,
            RicercaPratica ricerca) {
        throw new ConflittoRichiestaException("La richiesta non è Presa in carico");
    }

    /**
     * Conferma l'accordo con l'erogatore assegnato.
     *
     * @param pratica pratica nello stato corrente
     * @param dettagli accordo proposto
     * @param ora istante della conferma
     * @return pratica Confermata
     * @throws ConflittoRichiestaException se la pratica non è In programmazione con erogatore assegnato
     */
    default RichiestaDiMisura conferma(RichiestaDiMisura pratica, DettagliAccordo dettagli, Instant ora) {
        throw new ConflittoRichiestaException("Serve una richiesta In programmazione con erogatore assegnato");
    }

    /**
     * Chiude la pratica con il rifiuto definitivo del Banco.
     *
     * @param pratica pratica nello stato corrente
     * @param ricerca contatti e opzioni compatibili della pratica
     * @return pratica Rifiutata
     * @throws ConflittoRichiestaException se la pratica non è in ricerca o in programmazione, oppure se la ricerca
     *         non consente ancora il rifiuto
     */
    default RichiestaDiMisura rifiuta(RichiestaDiMisura pratica, RicercaPratica ricerca) {
        throw new ConflittoRichiestaException("Serve una richiesta Presa in carico o In programmazione");
    }

    /**
     * Perché il rifiuto, ammesso dallo stato, non è ancora possibile.
     *
     * @param ricerca contatti e opzioni compatibili della pratica
     * @return motivo del blocco; vuoto se il rifiuto è possibile o lo stato non lo ammette
     */
    default Optional<BloccoRicerca> bloccoRifiuto(RicercaPratica ricerca) {
        return Optional.empty();
    }

    /**
     * Annulla la pratica: l'annullamento è ammesso in qualsiasi stato (ADR-002) e conserva
     * assegnazione, accordo e stato di partenza. {@link StatoAnnullata} lo rende idempotente.
     *
     * @param pratica pratica nello stato corrente
     * @param motivo motivo indicato da chi annulla, scritto o già oscurato
     * @return pratica Annullata
     * @throws DatiRichiestaNonValidiException se il motivo è obbligatorio e assente, oppure non è valido
     */
    default RichiestaDiMisura annulla(RichiestaDiMisura pratica, MotivoAnnullamento motivo) {
        if (motivoAnnullamentoObbligatorio() && motivo.vuoto()) {
            throw new DatiRichiestaNonValidiException(Map.of("motivo", "Motivo obbligatorio"));
        }
        return pratica.annullata(motivo.daRegistrare());
    }

    /**
     * Annulla la pratica dopo la revoca dell'account dell'erogatore assegnato (#67), con il motivo fisso
     * {@link RegoleAnnullamento#MOTIVO_REVOCA_EROGATORE}.
     *
     * @param pratica pratica nello stato corrente
     * @return pratica Annullata; la stessa pratica se lo stato non si annulla per revoca
     */
    default RichiestaDiMisura annullaPerRevocaErogatore(RichiestaDiMisura pratica) {
        return annullabilePerRevocaErogatore() ? pratica.annullata(RegoleAnnullamento.MOTIVO_REVOCA_EROGATORE)
                : pratica;
    }

    /**
     * Impone lo stato in cui l'erogatore interpellato può rispondere al contatto (#51).
     *
     * @throws ConflittoRichiestaException se la pratica non è Presa in carico
     */
    default void verificaRispostaContatto() {
        if (!consenteRispostaAiContatti()) {
            throw new ConflittoRichiestaException("La richiesta non è Presa in carico");
        }
    }

    /**
     * Impone lo stato in cui Banco ed erogatore assegnato si scambiano le proposte di appuntamento (#398).
     *
     * @param pratica pratica nello stato corrente
     * @throws ConflittoRichiestaException se la pratica non è In programmazione con erogatore assegnato
     */
    default void verificaTrattativa(RichiestaDiMisura pratica) {
        if (!pratica.trattativaAperta()) {
            throw new ConflittoRichiestaException("Le proposte si scambiano solo con la richiesta In programmazione");
        }
    }

    /** {@return se per annullare partendo da questo stato serve un motivo} */
    default boolean motivoAnnullamentoObbligatorio() {
        return true;
    }

    /** {@return se la pratica è già annullata: ripetere l'annullamento non cambia nulla} */
    default boolean giaAnnullata() {
        return false;
    }

    /** {@return se la pratica è ancora in lavorazione e compare nella coda del Banco} */
    default boolean inCodaBanco() {
        return false;
    }

    /**
     * Gli erogatori compatibili si consultano finché la ricerca è aperta; lo stato Creata li mostra in sola lettura.
     *
     * @return se la pagina del Banco mostra la mappa e gli erogatori compatibili
     */
    default boolean candidatiConsultabili() {
        return false;
    }

    /** {@return se lo stato è l'esito della richiesta, cioè se la pratica è uscita dalla coda del Banco} */
    default boolean esito() {
        return !inCodaBanco();
    }

    /** {@return se Banco ed erogatore assegnato possono scambiarsi proposte di appuntamento (#398)} */
    default boolean consenteTrattativa() {
        return false;
    }

    /** {@return se l'appuntamento confermato vale ancora: entra nei calendari, nei carichi e nel file .ics} */
    default boolean appuntamentoInVigore() {
        return false;
    }

    /** {@return se la revoca dell'account dell'erogatore assegnato annulla la pratica} */
    default boolean annullabilePerRevocaErogatore() {
        return false;
    }

    /** {@return se l'erogatore interpellato può ancora rispondere al contatto di disponibilità} */
    default boolean consenteRispostaAiContatti() {
        return false;
    }

    /**
     * Posizione nella barra di avanzamento (Creata, Presa in carico, In programmazione, Confermata).
     *
     * @return indice della tappa a partire da 0; vuoto per gli stati di chiusura senza tappa
     */
    default OptionalInt tappa() {
        return OptionalInt.empty();
    }

    /**
     * Tappa a cui la pratica è arrivata, anche se si è chiusa senza appuntamento: per gli stati del percorso coincide
     * con {@link #tappa()}, gli stati di chiusura indicano dove la pratica si è fermata.
     *
     * @param pratica pratica in questo stato
     * @return indice della tappa raggiunta; vuoto se non è nota
     */
    default OptionalInt tappaRaggiunta(RichiestaDiMisura pratica) {
        return tappa();
    }
}
