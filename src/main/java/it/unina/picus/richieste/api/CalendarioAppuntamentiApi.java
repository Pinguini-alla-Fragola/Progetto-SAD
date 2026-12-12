package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Calendario degli appuntamenti di operatori e OPT. L'erogatore vede gli appuntamenti confermati dal Banco delle
 * richieste a lui assegnate e le date della proposta corrente delle richieste In programmazione. La OPT vede anche
 * gli appuntamenti confermati delle richieste che ha inviato, senza le proposte, a cui non partecipa (#38).
 */
public interface CalendarioAppuntamentiApi {

    /** Giorni che una consultazione può coprire al massimo: un mese visto per settimane intere e il successivo. */
    int GIORNI_MASSIMI = 92;

    /**
     * Legge gli appuntamenti dell'attore in un periodo di giorni interi a Roma, primo e ultimo compresi.
     *
     * @param attore identità verificata di una OPT o di un operatore
     * @param dal primo giorno
     * @param al ultimo giorno, non precedente a {@code dal} e al massimo {@link #GIORNI_MASSIMI} giorni dopo
     * @return appuntamenti in ordine di data e ora; per la stessa richiesta un solo appuntamento
     * @throws SecurityException se l'attore non è una OPT o un operatore
     * @throws DatiRichiestaNonValidiException se il periodo non è valido o troppo lungo
     */
    List<Appuntamento> appuntamenti(IdentitaAutenticata attore, LocalDate dal, LocalDate al);

    /** Perché l'appuntamento è nel calendario dell'attore. */
    enum Ruolo {
        /** L'attore è l'erogatore assegnato: l'appuntamento è suo da erogare. */
        EROGATORE,
        /** L'attore è la OPT che ha inviato la richiesta: la persona va dall'erogatore assegnato. */
        RICHIEDENTE
    }

    /** A che punto è l'appuntamento. */
    enum Stato {
        /** Confermato dal Banco con l'accordo: la richiesta è Confermata. */
        CONFERMATO,
        /** Proposta del Banco in attesa della risposta dell'erogatore. */
        PROPOSTA_DEL_BANCO,
        /** Proposta dell'erogatore, o proposta già accettata, che aspetta il Banco. */
        IN_ATTESA_DEL_BANCO
    }

    /**
     * Appuntamento nel calendario. Non contiene la descrizione né altri dati sulle persone assistite.
     *
     * @param richiestaId richiesta a cui si riferisce
     * @param ruolo perché è nel calendario dell'attore
     * @param stato confermato o ancora proposto
     * @param dataOra data e ora dell'accordo o della proposta corrente
     * @param modalita in presenza o a distanza
     * @param misuraId misura della richiesta
     * @param nomeMisura denominazione della misura
     * @param tipoDestinatario persona o nucleo
     * @param comuneCodice comune della richiesta
     * @param luogo luogo dell'incontro in presenza, {@code null} a distanza
     * @param erogatoreId erogatore assegnato, solo per la OPT richiedente; {@code null} per l'erogatore
     * @param referente referente dell'appuntamento in presenza, solo per la OPT richiedente; altrimenti {@code null}
     */
    record Appuntamento(UUID richiestaId, Ruolo ruolo, Stato stato, Instant dataOra, Modalita modalita,
            long misuraId, String nomeMisura, TipoDestinatario tipoDestinatario, String comuneCodice, String luogo,
            UUID erogatoreId, Referente referente) {}

    /**
     * Referente dell'appuntamento in presenza, come lo vede la OPT richiedente nella pagina della richiesta.
     *
     * @param nome nome
     * @param cognome cognome
     * @param telefono recapito telefonico
     */
    record Referente(String nome, String cognome, String telefono) {}
}
