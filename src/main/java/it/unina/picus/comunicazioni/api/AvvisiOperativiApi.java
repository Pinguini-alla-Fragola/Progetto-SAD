package it.unina.picus.comunicazioni.api;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import java.util.List;
import java.util.UUID;

/**
 * Avvisi in-app degli eventi della pratica, indipendenti dalle comunicazioni generali del Banco: il centro notifiche li
 * mostra come notifiche. Ogni scrittura usa la transazione del comando che produce l'evento.
 */
public interface AvvisiOperativiApi {
    /**
     * Registra un avviso idempotente nella transazione che crea il contatto.
     * @param richiestaId pratica associata
     * @param contattoId contatto da aprire per rispondere
     * @param destinatarioId unico account interpellato
     */
    void avvisaDisponibilita(UUID richiestaId, UUID contattoId, UUID destinatarioId);

    /**
     * Avvisa il destinatario che il contatto è stato ritirato e non attende più risposta. Va chiamato
     * nella transazione che ritira il contatto; più chiamate per lo stesso contatto producono un solo avviso.
     * @param richiestaId pratica associata
     * @param contattoId contatto ritirato
     * @param destinatarioId account interpellato con il contatto
     * @throws IllegalArgumentException se i riferimenti mancano o non corrispondono al contatto
     */
    void avvisaRitiro(UUID richiestaId, UUID contattoId, UUID destinatarioId);

    /**
     * Avvisa il destinatario che la sua risposta è arrivata dopo il ritiro del contatto ed è stata
     * respinta. Va chiamato nella transazione che respinge la risposta; i ritenti dello stesso
     * destinatario producono un solo avviso.
     * @param richiestaId pratica associata
     * @param contattoId contatto ritirato
     * @param destinatarioId account interpellato con il contatto
     * @throws IllegalArgumentException se i riferimenti mancano o non corrispondono al contatto
     */
    void avvisaRispostaTardiva(UUID richiestaId, UUID contattoId, UUID destinatarioId);

    /**
     * Notifica a ogni account attivo del Banco la risposta dell'erogatore al contatto di disponibilità. Va chiamato
     * nella transazione che registra la risposta, che avviene una sola volta per contatto.
     * @param pratica pratica del contatto
     * @param disponibile {@code true} se l'erogatore è disponibile
     */
    void avvisaRisposta(RiferimentoPratica pratica, boolean disponibile);

    /**
     * Notifica alla OPT richiedente il rifiuto della richiesta. Va chiamato nella transazione del rifiuto; più
     * chiamate per la stessa pratica producono una sola notifica.
     * @param pratica pratica rifiutata
     * @param titolareId OPT che ha inviato la richiesta
     */
    void avvisaRifiuto(RiferimentoPratica pratica, UUID titolareId);

    /**
     * Notifica alla OPT richiedente e all'erogatore assegnato la conferma dell'accordo. Va chiamato nella transazione
     * della conferma; più chiamate per la stessa pratica producono una sola notifica per account.
     * @param pratica pratica confermata
     * @param titolareId OPT che ha inviato la richiesta
     * @param erogatoreId erogatore assegnato
     */
    void avvisaAccordo(RiferimentoPratica pratica, UUID titolareId, UUID erogatoreId);

    /**
     * Notifica a ogni account attivo del Banco la proposta o l'assenso dell'erogatore assegnato (#398). Va chiamato
     * nella transazione che registra l'evento; ogni proposta e ogni assenso producono una notifica.
     * @param evento proposta o assenso
     * @param pratica pratica dello scambio
     */
    void avvisaTrattativaAlBanco(EventoTrattativa evento, RiferimentoPratica pratica);

    /**
     * Notifica all'erogatore assegnato la proposta o l'assenso del Banco (#398). Va chiamato nella transazione che
     * registra l'evento; ogni proposta e ogni assenso producono una notifica.
     * @param evento proposta o assenso
     * @param pratica pratica dello scambio
     * @param erogatoreId erogatore assegnato
     */
    void avvisaTrattativaAllErogatore(EventoTrattativa evento, RiferimentoPratica pratica, UUID erogatoreId);

    /**
     * Elenca gli avvisi del solo account autenticato, in ordine di registrazione e al massimo i 500 più recenti, più le
     * richieste di disponibilità ancora in attesa di risposta rimaste fuori dal tetto: sono le più vecchie e vengono
     * prima. Gli annullamenti non ci sono: hanno il loro elenco paginato.
     * @param attore identità verificata del destinatario
     * @return avvisi di disponibilità, ritiro e risposta tardiva, senza dati della pratica
     */
    List<AvvisoOperativo> elencoAvvisiOperativi(IdentitaAutenticata attore);

    /** Eventi dello scambio di proposte di appuntamento notificati all'altra parte. */
    enum EventoTrattativa {
        /** Nuova proposta che sostituisce quella corrente. */
        PROPOSTA(TipoAvviso.PROPOSTA_APPUNTAMENTO),
        /** Assenso alla proposta corrente. */
        ASSENSO(TipoAvviso.PROPOSTA_ACCETTATA);

        private final TipoAvviso tipo;

        EventoTrattativa(TipoAvviso tipo) {
            this.tipo = tipo;
        }

        /** {@return tipo della notifica registrata} */
        public TipoAvviso tipo() {
            return tipo;
        }
    }
}
