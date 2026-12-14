package it.unina.picus.agenti.web;

import static it.unina.picus.shared.operazioni.GruppoOperazioni.ASSISTENTI;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.IMPOSTAZIONI;
import static it.unina.picus.shared.operazioni.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.StrumentiAssistenti;
import it.unina.picus.shared.operazioni.FormaRisorsa;
import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.shared.operazioni.OperazioniTracciate;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Operazioni degli assistenti AI nel registro. Il collegamento e gli strumenti non passano dal filtro del registro
 * (hanno catene di sicurezza proprie e gli strumenti arrivano tutti su {@code POST /mcp}): si annotano direttamente e
 * qui si dichiarano solo per dare loro un nome. Scollegamento, conferma e annullamento delle azioni e impostazioni del
 * Banco passano invece dal filtro.
 */
@Component
class OperazioniTracciateAgenti implements OperazioniTracciate {

    /** Un assistente riceve i primi token dopo il consenso. */
    static final String COLLEGATO = "ASSISTENTE_COLLEGATO";

    private static final String ID = "id";
    private static final String RUOLO = "ruolo";
    private static final String IMPOSTAZIONI_ASSISTENTI = ImpostazioniAssistentiController.PERCORSO;

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(ASSISTENTI, COLLEGATO, "Collegamento di un assistente AI", POST, "/oauth2/token"),
                comando(ASSISTENTI, StrumentiAssistenti.OPERAZIONE, "Uso di uno strumento da un assistente AI", POST,
                        IndirizziAssistenti.PERCORSO_MCP),
                comando(ASSISTENTI, "ASSISTENTE_SCOLLEGATO", "Scollegamento di un assistente AI", DELETE,
                        "/api/assistenti/collegamenti/{id}").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(ASSISTENTI, StrumentiAssistenti.CONFERMATA,
                        "Conferma di un'azione preparata da un assistente AI", POST,
                        PagineAzioniController.PAGINA + "/{id}/conferma").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(ASSISTENTI, StrumentiAssistenti.ANNULLATA,
                        "Annullamento di un'azione preparata da un assistente AI", POST,
                        PagineAzioniController.PAGINA + "/{id}/annullamento").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(ASSISTENTI, StrumentiAssistenti.CONFERMATA,
                        "Conferma di un'azione preparata da un assistente AI", POST,
                        AccountAssistentiController.AZIONI + "/{id}/conferma").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(ASSISTENTI, StrumentiAssistenti.ANNULLATA,
                        "Annullamento di un'azione preparata da un assistente AI", POST,
                        AccountAssistentiController.AZIONI + "/{id}/annullamento").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(ASSISTENTI, "ASSISTENTE_SCOLLEGATO_DAL_BANCO",
                        "Assistente AI di un account scollegato dal Banco", DELETE,
                        IMPOSTAZIONI_ASSISTENTI + "/collegamenti/{id}").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_ASSISTENTI_AMMESSO", "Assistente AI ammesso acceso o spento", PUT,
                        IMPOSTAZIONI_ASSISTENTI + "/ammessi/{host}"),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_ASSISTENTI_TENTATIVO_AMMESSO",
                        "Assistente AI ammesso da un tentativo di collegamento", POST,
                        IMPOSTAZIONI_ASSISTENTI + "/tentativi/{id}/ammissione").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_ASSISTENTI_TENTATIVO_IGNORATO",
                        "Tentativo di collegamento di un assistente AI ignorato", POST,
                        IMPOSTAZIONI_ASSISTENTI + "/tentativi/{id}/rifiuto").conRisorsa(ID, FormaRisorsa.uuid()),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_ASSISTENTI_CONFERMA",
                        "Dove si confermano le azioni degli assistenti AI", PUT, IMPOSTAZIONI_ASSISTENTI + "/conferma"),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_ASSISTENTI_RUOLO", "Assistenti AI accesi o spenti per un ruolo",
                        PUT, "/api/assistenti/impostazioni/ruoli/{ruolo}")
                        .conRisorsa(RUOLO, FormaRisorsa.codice(Arrays.stream(RuoloUtente.values())
                                .map(RuoloUtente::name).toList())),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_ASSISTENTI_DOMINIO", "Dominio ammesso per gli assistenti AI",
                        POST, "/api/assistenti/impostazioni/domini"),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_ASSISTENTI_DOMINIO_RIMOSSO",
                        "Dominio tolto dagli assistenti AI", DELETE, "/api/assistenti/impostazioni/domini/{host}"));
    }
}
