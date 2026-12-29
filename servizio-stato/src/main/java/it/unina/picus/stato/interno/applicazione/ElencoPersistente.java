package it.unina.picus.stato.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import it.unina.picus.stato.interno.dominio.ConId;

/**
 * Elenco di elementi pubblicati dal team, conservato in un archivio. Ogni modifica viene salvata prima di diventare
 * pubblica: se il salvataggio fallisce l'elenco non cambia e la richiesta riceve un errore.
 * <p>
 * Un archivio illeggibile non ferma il servizio: la lettura pubblica non vede elementi, ogni scrittura riceve
 * l'errore di indisponibilità e il file originale non viene toccato. L'elenco riprova a leggerlo e riprende da
 * solo appena il file è valido.
 */
final class ElencoPersistente<T extends ConId> {
    private static final Logger LOG = LoggerFactory.getLogger(ElencoPersistente.class);

    private final String nome;
    private final ArchivioElenco<T> archivio;
    private final Comparator<T> ordine;
    private final BiPredicate<T, Instant> daConservare;
    private final Clock orologio;
    private final Supplier<RuntimeException> nonTrovato;
    private final Supplier<RuntimeException> nonDisponibile;
    /** Assente finché il file non è leggibile. */
    private volatile List<T> elementi;
    private boolean causaRegistrata;

    /**
     * @param nome           complemento per i messaggi di log, per esempio «incidenti»
     * @param daConservare   dice se un elemento va ancora conservato all'istante indicato
     */
    ElencoPersistente(String nome, ArchivioElenco<T> archivio, Comparator<T> ordine,
                      BiPredicate<T, Instant> daConservare, Clock orologio, Supplier<RuntimeException> nonTrovato,
                      Supplier<RuntimeException> nonDisponibile) {
        this.nome = nome;
        this.archivio = archivio;
        this.ordine = ordine;
        this.daConservare = daConservare;
        this.orologio = orologio;
        this.nonTrovato = nonTrovato;
        this.nonDisponibile = nonDisponibile;
        this.elementi = carica();
    }

    /** Una lettura coerente dell'elenco, assente se l'archivio non è leggibile. */
    Optional<List<T>> lettura() {
        return Optional.ofNullable(elementi);
    }

    /** Riprova a leggere l'archivio finché non è recuperabile; con l'archivio già letto non fa nulla. */
    synchronized void riprova() {
        if (elementi != null) return;
        elementi = carica();
        if (elementi != null) LOG.info("Archivio {} di nuovo leggibile", nome);
    }

    synchronized T aggiungi(T nuovo) {
        conferma(Stream.concat(elencoModificabile().stream(), Stream.of(nuovo)).toList());
        LOG.info("Elemento {} aggiunto ({})", nuovo.id(), nome);
        return nuovo;
    }

    /** Nel log va l'identificativo dell'elemento trovato, mai quello ricevuto nella richiesta. */
    synchronized T modifica(String id, UnaryOperator<T> operazione, String esito) {
        var elenco = elencoModificabile();
        var attuale = elenco.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow(nonTrovato);
        var modificato = operazione.apply(attuale);
        conferma(elenco.stream().map(e -> e == attuale ? modificato : e).toList());
        LOG.info("Elemento {} {} ({})", attuale.id(), esito, nome);
        return modificato;
    }

    /** La causa va nel log solo al primo tentativo: finché l'archivio resta illeggibile si ripete il solo messaggio. */
    private List<T> carica() {
        try {
            return archivio.carica().stream().sorted(ordine).toList();
        } catch (IllegalStateException e) {
            if (causaRegistrata) {
                LOG.warn("Archivio {} non disponibile: {}", nome, e.getMessage());
            } else {
                LOG.warn("Archivio {} non disponibile", nome, e);
                causaRegistrata = true;
            }
            return null;
        }
    }

    /** Elenco su cui scrivere. Prima di rifiutare prova a leggere di nuovo l'archivio. */
    private List<T> elencoModificabile() {
        riprova();
        var correnti = elementi;
        if (correnti == null) throw nonDisponibile.get();
        return correnti;
    }

    /** Salva l'elenco completo e solo dopo lo rende pubblico. */
    private void conferma(List<T> proposti) {
        var ora = orologio.instant();
        var aggiornato = proposti.stream().filter(e -> daConservare.test(e, ora)).sorted(ordine).toList();
        archivio.salva(aggiornato);
        elementi = aggiornato;
    }
}
