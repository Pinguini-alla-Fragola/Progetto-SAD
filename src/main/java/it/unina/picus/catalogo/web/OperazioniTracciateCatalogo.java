package it.unina.picus.catalogo.web;

import static it.unina.picus.shared.operazioni.FormaRisorsa.numero;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.CATALOGO;
import static it.unina.picus.shared.operazioni.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.shared.operazioni.OperazioniTracciate;

/** Comandi del Catalogo annotati nel registro delle operazioni: misure del Banco e offerte delle OPT. */
@Component
class OperazioniTracciateCatalogo implements OperazioniTracciate {

    private static final String MISURA = "misuraId";
    private static final String OFFERTA = "/api/catalogo/offerte-opt/misure/{misuraId}";

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(CATALOGO, "MISURA_CREAZIONE", "Creazione di una misura", POST, "/api/catalogo/misure"),
                comando(CATALOGO, "MISURA_MODIFICA", "Modifica di una misura", PUT, "/api/catalogo/misure/{id}")
                        .conRisorsa("id", numero()),
                comando(CATALOGO, "MISURA_DISATTIVAZIONE", "Disattivazione di una misura", POST,
                        "/api/catalogo/misure/{id}/disattivazione").conRisorsa("id", numero()),
                comando(CATALOGO, "OFFERTA_DICHIARAZIONE", "Dichiarazione di un'offerta", PUT, OFFERTA)
                        .conRisorsa(MISURA, numero()),
                comando(CATALOGO, "OFFERTA_MODALITA", "Cambio della modalità di un'offerta", PUT,
                        OFFERTA + "/modalita").conRisorsa(MISURA, numero()),
                comando(CATALOGO, "OFFERTA_ORARI", "Modifica degli orari di un'offerta", PUT, OFFERTA + "/orari")
                        .conRisorsa(MISURA, numero()),
                comando(CATALOGO, "OFFERTA_DICHIARAZIONE_MULTIPLA", "Dichiarazione di più misure nell'offerta", PUT,
                        "/api/catalogo/offerte-opt/misure"),
                comando(CATALOGO, "OFFERTA_RITIRO", "Ritiro di un'offerta", DELETE, OFFERTA)
                        .conRisorsa(MISURA, numero()));
    }
}
