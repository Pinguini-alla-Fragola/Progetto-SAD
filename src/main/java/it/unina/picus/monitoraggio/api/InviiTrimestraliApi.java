package it.unina.picus.monitoraggio.api;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.RettificheApi.TipoInvio;

import java.util.Set;
import java.util.UUID;

/** Account che hanno già rendicontato per tipo e trimestre. */
public interface InviiTrimestraliApi {
    Set<UUID> accountConInvio(TipoInvio tipo, Trimestre trimestre);
}
