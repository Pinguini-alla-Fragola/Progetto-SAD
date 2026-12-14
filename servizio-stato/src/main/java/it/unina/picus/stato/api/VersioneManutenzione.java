package it.unina.picus.stato.api;

import java.time.Instant;
import java.util.List;

/**
 * I dati di una manutenzione come li ha letti chi la modifica. Con la modifica permettono al servizio di rifiutare
 * un salvataggio fatto su una versione superata, invece di cancellare in silenzio la modifica di un altro.
 *
 * @param titolo     titolo letto
 * @param motivo     motivo letto
 * @param componenti servizi letti, nello stesso ordine
 * @param inizio     inizio letto
 * @param fine       fine letta
 */
public record VersioneManutenzione(String titolo, String motivo, List<String> componenti, Instant inizio,
                                   Instant fine) {
}
