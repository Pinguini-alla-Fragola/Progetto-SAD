package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAnnullamenti.ConteggiAnnullamenti;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAnnullamenti.FiltroAnnullamenti;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Elenco degli avvisi di annullamento dell'account, dal più recente, una pagina alla volta: Banco, OPT e operatore lo
 * consultano nella sezione Richieste. È un contratto interno del modulo, usato solo dalla sua pagina web.
 */
public interface ElencoAnnullamenti {

    /**
     * Legge una pagina degli avvisi di annullamento del solo account autenticato, con i nomi dei comuni già risolti e
     * i conteggi delle voci del filtro.
     *
     * @param attore identità verificata del destinatario
     * @param ricerca parole cercate, filtro e pagina
     * @return pagina richiesta e conteggi calcolati con le stesse parole, senza il filtro
     */
    PaginaAnnullamenti elenco(IdentitaAutenticata attore, RicercaAnnullamenti ricerca);

    /**
     * Ricerca nell'elenco.
     *
     * @param testo parole cercate nella misura, nel comune, nel destinatario e, per il Banco, nella OPT richiedente;
     *              vuoto per non filtrare
     * @param filtro voce del filtro, {@code null} per tutti gli avvisi
     * @param pagina pagina chiesta
     */
    record RicercaAnnullamenti(String testo, FiltroAnnullamenti filtro, Paginazione pagina) {}

    /**
     * Riga dell'elenco degli annullamenti.
     *
     * @param id avviso, lo stesso identificativo della notifica da segnare come letta
     * @param richiestaId richiesta annullata
     * @param nomeMisura misura richiesta, {@code null} se non più risolta
     * @param comune nome del comune, oppure il codice se il catalogo non lo risolve
     * @param destinatario persona o nucleo
     * @param inviataIl invio della richiesta
     * @param appuntamentoIl appuntamento saltato, {@code null} se non c'era
     * @param registratoIl annullamento
     * @param lettaIl prima apertura, {@code null} se da leggere
     */
    record RigaAnnullamento(UUID id, UUID richiestaId, String nomeMisura, String comune,
            DestinatarioMisura destinatario, Instant inviataIl, Instant appuntamentoIl, Instant registratoIl,
            Instant lettaIl) {}

    /**
     * Pagina dell'elenco con i conteggi delle voci del filtro.
     *
     * @param pagina righe della pagina, con il totale della voce scelta
     * @param conteggi conteggi di tutte le voci con le stesse parole cercate
     */
    record PaginaAnnullamenti(Pagina<RigaAnnullamento> pagina, ConteggiAnnullamenti conteggi) {}
}
