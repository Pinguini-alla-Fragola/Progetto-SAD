package it.unina.picus.richieste.api;

import java.util.Set;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Versione della pratica che l'utente vedeva quando ha avviato un comando. Il grafo degli stati non ha cicli, quindi lo
 * stato basta come versione della pratica; la revisione delle proposte distingue le versioni della trattativa. Un
 * comando con una versione superata non scrive nulla e risponde con un conflitto.
 *
 * @param stati stati in cui il comando è ammesso; vuoto se nessuno lo è (per esempio solo tag deboli in
 *              {@code If-Match}), {@code null} se il client non pone precondizioni
 * @param revisioneProposte revisione della trattativa vista; {@code null} se il client non la indica
 */
public record VersioneVista(Set<StatoRichiesta> stati, Integer revisioneProposte) {

    /** Nessuna versione indicata: il comando vale sulla pratica com'è, come per i client che non la inviano. */
    public static final VersioneVista QUALSIASI = new VersioneVista(null, null);

    /** Messaggio del conflitto per una versione superata. */
    public static final String PRATICA_CAMBIATA = "La pratica è cambiata: ricarica la pagina";

    /** Copia immutabile degli stati, se indicati. */
    public VersioneVista {
        stati = stati == null ? null : Set.copyOf(stati);
    }

    /**
     * Versione con il solo stato visto.
     *
     * @param stato stato visto; {@code null} se il client non lo indica
     * @return versione vista
     */
    public static VersioneVista stato(StatoRichiesta stato) {
        return new VersioneVista(stato == null ? null : Set.of(stato), null);
    }

    /**
     * Versione con i soli stati ammessi.
     *
     * @param stati stati ammessi; vuoto se nessuno lo è, {@code null} se il client non pone precondizioni
     * @return versione vista
     */
    public static VersioneVista stati(Set<StatoRichiesta> stati) {
        return new VersioneVista(stati, null);
    }
}
