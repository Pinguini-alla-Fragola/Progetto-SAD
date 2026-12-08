package it.unina.picus.comunicazioni.api;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import java.time.Instant;
import java.util.UUID;

/**
 * Elenco degli avvisi di annullamento dell'account, dal più recente, una pagina alla volta: Banco, OPT e operatore lo
 * consultano nella sezione Richieste.
 */
public interface ElencoAnnullamentiApi {

    /**
     * Legge una pagina degli avvisi di annullamento del solo account autenticato, con i conteggi delle voci del filtro.
     *
     * @param attore identità verificata del destinatario
     * @param ricerca parole cercate, filtro e pagina
     * @return pagina richiesta e conteggi calcolati con le stesse parole, senza il filtro
     */
    ElencoAnnullamenti elenco(IdentitaAutenticata attore, RicercaAnnullamenti ricerca);

    /**
     * Ricerca nell'elenco.
     *
     * @param testo parole cercate nella misura, nel comune, nel destinatario e, per il Banco, nella OPT richiedente;
     *              vuoto per non filtrare
     * @param filtro voce del filtro, {@code null} per tutti gli avvisi
     * @param pagina pagina chiesta
     */
    record RicercaAnnullamenti(String testo, FiltroAnnullamenti filtro, Paginazione pagina) {}

    /** Voci del filtro dell'elenco. */
    enum FiltroAnnullamenti {
        /** Avvisi non ancora aperti. */
        DA_LEGGERE,
        /** Richieste annullate quando avevano già un appuntamento concordato. */
        APPUNTAMENTO_PERSO
    }

    /**
     * Riga dell'elenco, con i riferimenti conservati nell'avviso.
     *
     * @param id identificativo dell'avviso, lo stesso della notifica
     * @param richiestaId richiesta annullata
     * @param nomeMisura nome della misura richiesta
     * @param comuneCodice codice del comune della richiesta
     * @param destinatario persona o nucleo
     * @param inviataIl istante di invio della richiesta
     * @param appuntamentoIl appuntamento saltato, {@code null} se non c'era
     * @param registratoIl istante dell'annullamento, quando l'avviso è arrivato
     * @param lettaIl istante della prima apertura, {@code null} se da leggere
     */
    record AvvisoAnnullamento(UUID id, UUID richiestaId, String nomeMisura, String comuneCodice,
            DestinatarioMisura destinatario, Instant inviataIl, Instant appuntamentoIl, Instant registratoIl,
            Instant lettaIl) {}

    /**
     * Quanti avvisi trova la ricerca, in tutto e per voce del filtro.
     *
     * @param tutti avvisi che rispettano le parole cercate
     * @param daLeggere di questi, quelli non ancora aperti
     * @param appuntamentoPerso di questi, quelli con un appuntamento saltato
     */
    record ConteggiAnnullamenti(long tutti, long daLeggere, long appuntamentoPerso) {

        /**
         * Avvisi della voce del filtro, il totale della pagina.
         *
         * @param filtro voce scelta, {@code null} per tutti
         * @return conteggio della voce
         */
        public long di(FiltroAnnullamenti filtro) {
            if (filtro == null) {
                return tutti;
            }
            return switch (filtro) {
                case DA_LEGGERE -> daLeggere;
                case APPUNTAMENTO_PERSO -> appuntamentoPerso;
            };
        }
    }

    /**
     * Pagina dell'elenco con i conteggi delle voci del filtro.
     *
     * @param pagina avvisi della pagina, con il totale della voce scelta
     * @param conteggi conteggi di tutte le voci con le stesse parole cercate
     */
    record ElencoAnnullamenti(Pagina<AvvisoAnnullamento> pagina, ConteggiAnnullamenti conteggi) {}
}
