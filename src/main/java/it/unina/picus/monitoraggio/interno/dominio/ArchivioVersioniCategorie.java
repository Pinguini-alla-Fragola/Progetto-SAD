package it.unina.picus.monitoraggio.interno.dominio;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Porta applicativa per il ciclo di vita delle versioni di categorie (bozze e pubblicazione per trimestre)
 * dei tracciati di monitoraggio (#246, #172, #41).
 */
public interface ArchivioVersioniCategorie {

    /** Metadati della versione assegnata a un trimestre. */
    record Assegnazione(Trimestre periodo, UUID versioneId, String codiceVersione, String descrizione,
                        StatoVersioneCategorie stato) {}

    /** {@return assegnazioni di questo tracciato, ordinate per periodo} */
    List<Assegnazione> elencaAssegnazioni(TracciatoMonitoraggio tracciato);

    /** {@return periodi per cui sono già presenti invii di questo tracciato} */
    List<Trimestre> elencaPeriodiRendicontati(TracciatoMonitoraggio tracciato);

    List<VersioneCategorie> elencaVersioni(TracciatoMonitoraggio tracciato);

    /** {@return la versione se appartiene al tracciato richiesto} */
    Optional<VersioneCategorie> trovaVersione(TracciatoMonitoraggio tracciato, UUID versioneId);

    VersioneCategorie creaBozza(
        TracciatoMonitoraggio tracciato,
        String codiceVersione,
        String descrizione,
        Instant adesso,
        List<VoceCategoriaVersione> voci);

    /** Aggiorna una bozza soltanto se la sua revisione coincide con quella attesa. */
    VersioneCategorie aggiornaBozza(
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        long versioneAttesa,
        String descrizione,
        List<VoceCategoriaVersione> voci);

    /** Pubblica la versione per il trimestre soltanto se la sua revisione coincide con quella attesa. */
    VersioneCategorie pubblicaPerTrimestre(
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        Trimestre trimestre,
        long versioneAttesa,
        Instant adesso);
}
