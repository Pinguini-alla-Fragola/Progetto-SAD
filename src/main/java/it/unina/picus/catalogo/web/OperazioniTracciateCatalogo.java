package it.unina.picus.catalogo.web;

import static it.unina.picus.shared.FormaRisorsa.numero;
import static it.unina.picus.shared.GruppoOperazioni.CATALOGO;
import static it.unina.picus.shared.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.shared.OperazioneTracciata;
import it.unina.picus.shared.OperazioniTracciate;

/** Comandi del Catalogo annotati nel registro delle operazioni: misure del Banco, offerte e fasce delle OPT. */
@Component
class OperazioniTracciateCatalogo implements OperazioniTracciate {

    private static final String MISURA = "misuraId";
    private static final String FASCIA = "fasciaId";
    private static final String OFFERTA = "/api/catalogo/offerte-opt/misure/{misuraId}";
    private static final String FASCIA_OFFERTA = OFFERTA + "/fasce/{fasciaId}";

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
                comando(CATALOGO, "OFFERTA_RITIRO", "Ritiro di un'offerta", DELETE, OFFERTA)
                        .conRisorsa(MISURA, numero()),
                comando(CATALOGO, "FASCIA_CREAZIONE", "Creazione di una fascia di disponibilità", POST,
                        OFFERTA + "/fasce").conRisorsa(MISURA, numero()),
                comando(CATALOGO, "FASCIA_MODIFICA", "Modifica di una fascia di disponibilità", PUT, FASCIA_OFFERTA)
                        .conRisorsa(FASCIA, numero()),
                comando(CATALOGO, "FASCIA_ELIMINAZIONE", "Eliminazione di una fascia di disponibilità", DELETE,
                        FASCIA_OFFERTA).conRisorsa(FASCIA, numero()));
    }
}
