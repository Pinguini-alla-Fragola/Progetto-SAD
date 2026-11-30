package it.unina.picus.monitoraggio.interno.dominio;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Conserva bozze e associazioni trimestrali delle versioni immutabili. */
public interface ArchivioVersioniCategorie {
    void creaBozza(VersioneCategorie versione);
    void aggiornaBozza(VersioneCategorie versione, long revisioneAttesa);
    void pubblicaPerTrimestre(TracciatoMonitoraggio tracciato, UUID id, Trimestre trimestre, Instant istante);
    List<Edizione> elencaVersioni(TracciatoMonitoraggio tracciato);
    Optional<Edizione> trovaVersione(TracciatoMonitoraggio tracciato, UUID id);

    record Edizione(VersioneCategorie versione, long revisione, List<Trimestre> trimestri) {}
}
