package it.unina.picus.monitoraggio.web;

import static it.unina.picus.shared.operazioni.FormaRisorsa.uuid;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.IMPOSTAZIONI;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.MONITORAGGIO;
import static it.unina.picus.shared.operazioni.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.shared.operazioni.OperazioniTracciate;

/**
 * Comandi del Monitoraggio annotati nel registro delle operazioni: invio e rettifica delle schede, regole sulle
 * rettifiche e figure professionali. La voce indica la scheda, mai i valori inviati.
 */
@Component
class OperazioniTracciateMonitoraggio implements OperazioniTracciate {

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(MONITORAGGIO, "SCHEDA_INVIO", "Invio di una scheda", POST, SchedeController.PERCORSO),
                comando(MONITORAGGIO, "SCHEDA_RETTIFICA", "Rettifica di una scheda", PUT,
                        SchedeController.PERCORSO + "/{id}").conRisorsa("id", uuid()),
                comando(IMPOSTAZIONI, "RETTIFICHE_REGOLE",
                        "Modifica delle regole sulle rettifiche delle schede delle OPT", PUT,
                        "/api/monitoraggio/configurazione-opt"),
                comando(IMPOSTAZIONI, "RETTIFICHE_SCHEDE_REGOLE",
                        "Modifica delle regole sulle rettifiche delle schede degli operatori", PUT,
                        "/api/monitoraggio/configurazione-schede"),
                comando(IMPOSTAZIONI, "FIGURE_PROFESSIONALI",
                        "Modifica delle figure professionali delle schede degli operatori", PUT,
                        FigureProfessionaliController.PERCORSO));
    }
}
