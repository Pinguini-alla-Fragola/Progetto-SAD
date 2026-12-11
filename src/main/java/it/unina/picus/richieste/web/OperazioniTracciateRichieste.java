package it.unina.picus.richieste.web;

import static it.unina.picus.shared.operazioni.FormaRisorsa.uuid;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.IMPOSTAZIONI;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.RICHIESTE;
import static it.unina.picus.shared.operazioni.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.shared.operazioni.OperazioniTracciate;

/**
 * Comandi di Richieste annotati nel registro delle operazioni, dall'invio alla chiusura, e l'impostazione del Banco
 * sull'oscuramento. La voce indica la richiesta o il contatto coinvolto, mai la descrizione.
 */
@Component
class OperazioniTracciateRichieste implements OperazioniTracciate {

    private static final String RISORSA = "id";

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(RICHIESTE, "RICHIESTA_INVIO", "Invio di una richiesta", POST, "/api/richieste"),
                comando(RICHIESTE, "RICHIESTA_PRESA_IN_CARICO", "Presa in carico", POST,
                        "/api/richieste/{id}/presa-in-carico").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_DISPONIBILITA", "Richiesta di disponibilità", POST,
                        "/api/richieste/{id}/contatti").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_RITIRO_CONTATTO", "Ritiro del contatto", POST,
                        "/api/richieste/{id}/contatti/{contattoId}/ritiro").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_RISPOSTA", "Risposta alla richiesta di disponibilità", POST,
                        "/api/contatti-disponibilita/{contattoId}/risposta").conRisorsa("contattoId", uuid()),
                comando(RICHIESTE, "RICHIESTA_ASSEGNAZIONE", "Assegnazione dell'erogatore", POST,
                        "/api/contatti-disponibilita/{id}/assegnazione").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_PROPOSTA", "Proposta di appuntamento", POST,
                        "/api/richieste/{id}/proposte").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_ASSENSO_PROPOSTA", "Assenso alla proposta di appuntamento", POST,
                        "/api/richieste/{id}/proposte/{numero}/assenso").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_CONFERMA", "Conferma dell'accordo", POST,
                        "/api/richieste/{id}/conferma").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_RIFIUTO", "Rifiuto di una richiesta", POST,
                        "/api/richieste/{id}/rifiuta").conRisorsa(RISORSA, uuid()),
                comando(RICHIESTE, "RICHIESTA_ANNULLAMENTO", "Annullamento di una richiesta", POST,
                        "/api/richieste/{id}/annullamento").conRisorsa(RISORSA, uuid()),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_PRIVACY", "Modifica dell'oscuramento dei dati", PUT,
                        "/api/richieste/privacy"));
    }
}
