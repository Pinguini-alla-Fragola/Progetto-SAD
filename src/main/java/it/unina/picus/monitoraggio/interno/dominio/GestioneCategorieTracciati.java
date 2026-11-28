package it.unina.picus.monitoraggio.interno.dominio;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Porta applicativa per il ciclo di vita delle versioni di categorie (bozze e pubblicazione per trimestre)
 * dei tracciati di monitoraggio (#246, #172, #41).
 */
public interface GestioneCategorieTracciati {

    List<VersioneCategorie> elencaVersioni(TracciatoMonitoraggio tracciato);

    VersioneCategorie creaBozza(
        TracciatoMonitoraggio tracciato,
        String codiceVersione,
        String descrizione,
        Instant adesso,
        List<VoceCategoriaVersione> voci);

    VersioneCategorie aggiornaBozza(
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        String descrizione,
        List<VoceCategoriaVersione> voci);

    VersioneCategorie pubblicaEAssegna(
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        Trimestre trimestre,
        Instant adesso);
}
