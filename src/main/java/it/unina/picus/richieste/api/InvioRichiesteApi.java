package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import java.util.UUID;

/**
 * Invio della richiesta da parte della OPT, indipendente dai comandi di coordinamento. Elenchi, coda del Banco e
 * consultazioni sono in {@link ConsultazioneRichiesteApi}; i tipi scambiati sono in {@link RichiesteApi}.
 */
public interface InvioRichiesteApi {
    /**
     * Registra una richiesta della OPT autenticata. Il modulo attribuisce ID, data, titolare
     * e stato iniziale {@link RichiesteApi.StatoRichiesta#CREATA}. Nella descrizione salvata i dati personali
     * sono sostituiti da segnaposto numerati per categoria, per esempio {@code [Persona 1]} (#257). Un ritento
     * dello stesso invio della stessa OPT con uguale riferimento e dati restituisce la richiesta già registrata; la
     * descrizione si confronta prima della sostituzione, quindi due testi diversi restano dati diversi.
     *
     * <p>Il numero di persone del nucleo ({@code personeNucleo}, #256) è facoltativo e ammesso solo per un nucleo,
     * come intero non inferiore a 1; fa parte dei dati confrontati per riconoscere un ritento.</p>
     *
     * @param attore identità verificata della OPT richiedente
     * @param dati misura, destinatario, comune ed eventuale descrizione
     * @param riferimentoInvio identificativo del tentativo logico, oppure {@code null}
     *                        se il chiamante non richiede il riconoscimento dei ritenti
     * @return richiesta presente negli elenchi della OPT e del Banco
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws IllegalArgumentException se i dati sono incompleti, la misura non è richiedibile, il comune è
     *                                  sconosciuto o il numero di persone non è ammesso
     * @throws IllegalStateException se il riferimento di invio della OPT è già associato a dati diversi
     * @throws RichiestaNonRegistrataException se i dati personali della descrizione non possono essere sostituiti con
     *                                         segnaposto e nessuna richiesta della OPT ha lo stesso riferimento di
     *                                         invio, oppure se il riferimento è già stato chiuso da questo rifiuto:
     *                                         la richiesta non viene creata e il riferimento non ne creerà una
     * @throws OscuramentoNonDisponibileException se la descrizione non può essere oscurata ma il riferimento di invio
     *                                            appartiene a una richiesta già registrata: va ripetuto più tardi
     */
    RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio);
}
