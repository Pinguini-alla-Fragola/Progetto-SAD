package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.Collection;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Capacità di invio e consultazione della richiesta, indipendente dai comandi di coordinamento.
 * I tipi scambiati sono in {@link RichiesteApi}.
 */
public interface InvioRichiesteApi {
    /**
     * Registra una richiesta della OPT autenticata. Il modulo attribuisce ID, data, titolare
     * e stato iniziale {@link RichiesteApi.StatoRichiesta#CREATA}. Nella descrizione salvata i dati personali
     * sono sostituiti da segnaposto numerati per categoria, per esempio {@code [Persona 1]} (#257). Un ritento dello stesso invio della stessa OPT
     * con uguale riferimento e dati restituisce la richiesta già registrata.
     *
     * <p>Il supporto di {@code personeNucleo} è previsto da BE-06 (#256). L'implementazione
     * attuale ignora il conteggio. BE-06 lo renderà facoltativo per un nucleo e lo includerà
     * nel confronto dei ritenti. Un valore inferiore a 1 o un valore fornito per una persona
     * saranno respinti con {@link IllegalArgumentException}.</p>
     *
     * @param attore identità verificata della OPT richiedente
     * @param dati misura, destinatario, comune ed eventuale descrizione
     * @param riferimentoInvio identificativo del tentativo logico, oppure {@code null}
     *                        se il chiamante non richiede il riconoscimento dei ritenti
     * @return richiesta presente negli elenchi della OPT e del Banco
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws IllegalArgumentException se i dati sono incompleti, la misura non è richiedibile
     *                                  o il comune è sconosciuto
     * @throws IllegalStateException se il riferimento di invio della OPT è già associato a dati diversi
     * @throws RichiestaNonRegistrataException se i dati personali della descrizione non possono essere sostituiti con
     *                                         segnaposto: la richiesta non viene creata e nessuna richiesta della OPT
     *                                         ha lo stesso riferimento di invio
     * @throws OscuramentoNonDisponibileException se la descrizione non può essere oscurata ma il riferimento di invio
     *                                            appartiene a una richiesta già registrata: va ripetuto più tardi
     */
    RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio);

    /**
     * Elenca le richieste inviate dalla OPT autenticata.
     *
     * @param attore identità verificata della OPT titolare
     * @return richieste proprie, eventualmente nessuna
     * @throws SecurityException se l'attore non è una OPT autorizzata
     */
    List<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore);

    /**
     * Elenca le richieste aperte in ordine cronologico di invio.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @return coda con richieste Creata, Presa in carico e In programmazione
     * @throws SecurityException se l'attore non è il Banco
     */
    List<RichiestaSintesi> codaBanco(IdentitaAutenticata attore);

    /**
     * Elenca la coda del Banco con i riferimenti necessari alla sua presentazione, letti nella stessa
     * consultazione invece che con un dettaglio per riga.
     * @param attore identità verificata del Banco
     * @return voci della coda nello stesso ordine di {@link #codaBanco(IdentitaAutenticata)}
     * @throws SecurityException se l'attore non è il Banco
     */
    List<VoceCodaBanco> codaBancoConRiferimenti(IdentitaAutenticata attore);

    /**
     * Voce della coda del Banco con OPT titolare e comune della richiesta.
     * @param richiesta sintesi della richiesta
     * @param titolareId account della OPT richiedente
     * @param comuneCodice codice del comune indicato nella richiesta
     */
    record VoceCodaBanco(RichiestaSintesi richiesta, UUID titolareId, String comuneCodice) {}

    /**
     * Consulta la pratica con i soli dati visibili al Banco, alla OPT titolare o all'erogatore
     * assegnato. Una consultazione conserva lo stato corrente.
     *
     * <p>L'implementazione attuale restituisce {@code null} come conteggio del nucleo.
     * BE-06 (#256) renderà il conteggio, quando registrato, visibile al Banco e alla OPT titolare.</p>
     *
     * @param attore identità verificata del richiedente
     * @param richiestaId identificativo della pratica
     * @return dettaglio filtrato per il richiedente
     * @throws SecurityException se l'attore non ha accesso alla pratica
     * @throws NoSuchElementException se la pratica non esiste
     */
    RichiestaDettaglio consultaRichiesta(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Consulta più pratiche in una sola lettura, con le stesse regole di
     * {@link #consultaRichiesta(IdentitaAutenticata, UUID)} applicate a ciascuna.
     * Le pratiche inesistenti o non consultabili dall'attore sono omesse.
     * @param attore identità verificata
     * @param richiestaIds identificativi delle pratiche
     * @return dettagli consultabili, nell'ordine degli identificativi richiesti
     */
    List<RichiestaDettaglio> consultaRichieste(IdentitaAutenticata attore, Collection<UUID> richiestaIds);
}
