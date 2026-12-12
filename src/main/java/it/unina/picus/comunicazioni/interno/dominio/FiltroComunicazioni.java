package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Objects;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;

/**
 * Cosa cercare negli elenchi delle comunicazioni. Ricerca e filtri valgono su tutto lo storico, non solo sulla pagina
 * mostrata; la pagina arriva a parte ({@link it.unina.picus.shared.Paginazione}).
 *
 * @param testo parole da cercare in oggetto, testo e nomi degli allegati; vuoto per non filtrare
 * @param destinatari tipo di destinatari; {@code null} per tutti i tipi
 * @param allegati presenza di allegati
 * @param ricezione stato della conferma, solo per le comunicazioni ricevute
 * @param genere genere delle comunicazioni cercate; {@code null} per tutti i generi
 */
public record FiltroComunicazioni(String testo, TipoDestinatari destinatari, FiltroAllegati allegati,
        FiltroRicezione ricezione, GenereComunicazione genere) {

    public FiltroComunicazioni {
        Objects.requireNonNull(testo, "testo");
        Objects.requireNonNull(allegati, "allegati");
        Objects.requireNonNull(ricezione, "ricezione");
    }

    /** Filtro sulla presenza di allegati. */
    public enum FiltroAllegati { QUALSIASI, CON, SENZA }

    /** Filtro sulla conferma di ricezione di chi consulta. */
    public enum FiltroRicezione { QUALSIASI, CONFERMATA, DA_CONFERMARE }
}
