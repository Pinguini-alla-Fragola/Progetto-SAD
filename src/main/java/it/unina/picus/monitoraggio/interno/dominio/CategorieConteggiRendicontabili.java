package it.unina.picus.monitoraggio.interno.dominio;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

/** Configurazione delle categorie del tracciato dei conteggi OPT. */
public interface CategorieConteggiRendicontabili {
    ConfigurazioneTrimestre perConteggiOpt(Trimestre trimestre);
}
