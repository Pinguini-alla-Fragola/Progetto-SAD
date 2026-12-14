package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;

/**
 * Comunicazione già inviata, come la vede chi la consulta.
 *
 * @param id identificativo della comunicazione
 * @param titolo oggetto, se indicato
 * @param contenuto testo della comunicazione
 * @param formato come si legge il testo: semplice per lo storico e i promemoria, Markdown per quelle scritte con la
 *                barra di formattazione
 * @param tipo tipo di destinatari scelto
 * @param genere comunicazione scritta dal Banco o promemoria
 * @param inviataIl istante dell'invio
 * @param allegati allegati, senza il loro contenuto
 * @param destinatari numero di account che l'hanno ricevuta
 * @param confermataIl quando chi la consulta ne ha confermato la ricezione; vuoto se non l'ha ancora fatto
 *                     o se chi la consulta non è un destinatario
 * @param confermataAllApertura {@code true} se quella conferma è arrivata all'apertura, {@code false} se con il
 *                              pulsante o se non c'è
 * @param confermate quanti destinatari hanno confermato la ricezione: solo nell'elenco delle inviate, riservato
 *                   al Banco; altrimenti {@code null}
 */
public record ComunicazioneSalvata(UUID id, String titolo, String contenuto, FormatoTesto formato,
        TipoDestinatari tipo, GenereComunicazione genere, Instant inviataIl, List<InfoAllegato> allegati,
        int destinatari, Instant confermataIl, boolean confermataAllApertura, Integer confermate) {

    public ComunicazioneSalvata {
        allegati = List.copyOf(allegati);
    }
}
