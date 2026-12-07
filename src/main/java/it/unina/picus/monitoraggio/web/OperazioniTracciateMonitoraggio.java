package it.unina.picus.monitoraggio.web;

import static it.unina.picus.shared.FormaRisorsa.codice;
import static it.unina.picus.shared.FormaRisorsa.uuid;
import static it.unina.picus.shared.GruppoOperazioni.IMPOSTAZIONI;
import static it.unina.picus.shared.GruppoOperazioni.MONITORAGGIO;
import static it.unina.picus.shared.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.shared.FormaRisorsa;
import it.unina.picus.shared.OperazioneTracciata;
import it.unina.picus.shared.OperazioniTracciate;

/**
 * Comandi del Monitoraggio annotati nel registro delle operazioni: schede e loro rettifiche, conteggi, categorie del
 * trimestre e regole sulle rettifiche. La voce indica la scheda o la versione delle categorie, mai i valori inviati.
 */
@Component
class OperazioniTracciateMonitoraggio implements OperazioniTracciate {

    private static final String VERSIONE = "versioneId";
    private static final String TRACCIATI = "/api/monitoraggio/tracciati/{tracciato}";
    private static final FormaRisorsa TRACCIATO =
            codice(Arrays.stream(TracciatoMonitoraggio.values()).map(TracciatoMonitoraggio::codice).toList());

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(MONITORAGGIO, "SCHEDA_INVIO", "Invio di una scheda", POST, SchedeOperatoreController.PERCORSO),
                comando(MONITORAGGIO, "SCHEDA_RETTIFICA", "Rettifica di una scheda", PUT,
                        SchedeOperatoreController.PERCORSO + "/{id}").conRisorsa("id", uuid()),
                comando(MONITORAGGIO, "CONTEGGI_INVIO", "Invio dei conteggi", POST, "/api/monitoraggio/conteggi-opt"),
                comando(MONITORAGGIO, "CATEGORIE_BOZZA", "Nuova bozza delle categorie", POST, TRACCIATI + "/bozze")
                        .conRisorsa("tracciato", TRACCIATO),
                comando(MONITORAGGIO, "CATEGORIE_MODIFICA", "Modifica di una bozza delle categorie", PUT,
                        TRACCIATI + "/bozze/{versioneId}").conRisorsa(VERSIONE, uuid()),
                comando(MONITORAGGIO, "CATEGORIE_PUBBLICAZIONE", "Pubblicazione delle categorie", POST,
                        TRACCIATI + "/versioni/{versioneId}/pubblica").conRisorsa(VERSIONE, uuid()),
                comando(IMPOSTAZIONI, "RETTIFICHE_REGOLE", "Modifica delle regole sulle rettifiche dei conteggi", PUT,
                        "/api/monitoraggio/configurazione-opt"),
                comando(IMPOSTAZIONI, "RETTIFICHE_SCHEDE_REGOLE", "Modifica delle regole sulle rettifiche delle schede",
                        PUT, "/api/monitoraggio/configurazione-schede"));
    }
}
