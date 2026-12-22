package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.ArchivioFotoOpt;
import it.unina.picus.utenze.interno.dominio.FotoOpt;

/** Foto profilo di un'OPT per la mappa degli erogatori, visibile al Banco e all'OPT stessa. */
@Service
public class LetturaFotoOpt {

    private final ArchivioFotoOpt archivio;
    private final Clock clock;

    LetturaFotoOpt(ArchivioFotoOpt archivio, Clock clock) {
        this.archivio = archivio;
        this.clock = clock;
    }

    /**
     * Legge la foto con la stessa regola di conservazione della scheda del Banco (#42).
     *
     * @param attore identità ricavata dal server
     * @param optId OPT di cui leggere la foto
     * @return foto, se l'OPT ne ha una e non è revocata oltre la conservazione
     */
    @Transactional(readOnly = true)
    public Optional<FotoOpt> leggi(IdentitaAutenticata attore, UUID optId) {
        boolean banco = attore != null && attore.ruolo() == RuoloUtente.BANCO;
        boolean stessa = attore != null && attore.ruolo() == RuoloUtente.OPT && attore.accountId().equals(optId);
        ControlloAccesso.richiedi(banco || stessa, "La foto di un'OPT è visibile al Banco e all'OPT stessa");
        return archivio.conservata(optId, clock.instant());
    }
}
