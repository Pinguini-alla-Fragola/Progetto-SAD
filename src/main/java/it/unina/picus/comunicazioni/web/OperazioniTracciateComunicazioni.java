package it.unina.picus.comunicazioni.web;

import static it.unina.picus.shared.operazioni.FormaRisorsa.uuid;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.COMUNICAZIONI;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.IMPOSTAZIONI;
import static it.unina.picus.shared.operazioni.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.shared.operazioni.OperazioniTracciate;

/**
 * Comandi di Comunicazioni annotati nel registro delle operazioni, e l'impostazione del Banco sulla conferma di
 * lettura. La voce indica la comunicazione, mai titolo, testo o allegati.
 */
@Component
class OperazioniTracciateComunicazioni implements OperazioniTracciate {

    private static final String RISORSA = "comunicazioneId";

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(COMUNICAZIONI, "COMUNICAZIONE_INVIO", "Invio di una comunicazione", POST,
                        "/api/comunicazioni"),
                comando(COMUNICAZIONI, "COMUNICAZIONE_RICEZIONE", "Conferma di lettura", POST,
                        "/api/comunicazioni/{comunicazioneId}/ricezione").conRisorsa(RISORSA, uuid()),
                comando(COMUNICAZIONI, "COMUNICAZIONE_AVVISI_EMAIL", "Nuovo invio degli avvisi email", POST,
                        "/api/comunicazioni/{comunicazioneId}/avvisi-email/ripetizione").conRisorsa(RISORSA, uuid()),
                comando(COMUNICAZIONI, "COMUNICAZIONE_SOLLECITO", "Promemoria a chi non ha letto", POST,
                        "/api/comunicazioni/{comunicazioneId}/sollecito").conRisorsa(RISORSA, uuid()),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_MISURAZIONE_APERTURE", "Misurazione delle aperture delle email",
                        PUT, MisurazioneApertureController.PERCORSO_IMPOSTAZIONE),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_LETTURA", "Modifica della conferma di lettura", PUT,
                        ImpostazioneLetturaController.PERCORSO));
    }
}
