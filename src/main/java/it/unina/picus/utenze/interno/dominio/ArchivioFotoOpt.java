package it.unina.picus.utenze.interno.dominio;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Dove si conservano le foto profilo delle OPT. Partecipa alla transazione di chi lo chiama. */
public interface ArchivioFotoOpt {

    /**
     * Foto dell'OPT, finché dura la conservazione dopo la revoca (#42).
     *
     * @param optId OPT di cui leggere la foto
     * @param ora istante di riferimento per la conservazione
     * @return la foto, vuota se l'OPT non ne ha una o è revocata oltre la conservazione
     */
    Optional<FotoOpt> conservata(UUID optId, Instant ora);
}
