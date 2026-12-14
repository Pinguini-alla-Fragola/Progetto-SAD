package it.unina.picus.utenze.web;

import static it.unina.picus.shared.operazioni.FormaRisorsa.uuid;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.ACCESSI;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.IMPOSTAZIONI;
import static it.unina.picus.shared.operazioni.GruppoOperazioni.UTENZE;
import static it.unina.picus.shared.operazioni.OperazioneTracciata.comando;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.shared.operazioni.OperazioniTracciate;

/**
 * Comandi di Utenze annotati nel registro delle operazioni: recupero della password e attivazione senza sessione,
 * registrazione, nome e rimozione delle passkey dell'account, gestione degli account del Banco, profili di OPT e
 * operatori e sblocco delle impostazioni. La verifica di un link o di un file CSV e l'avvio della registrazione di
 * una passkey non cambiano nulla e non si annotano; il token dei link sta nel corpo, mai nel percorso.
 */
@Component
class OperazioniTracciateUtenze implements OperazioniTracciate {

    private static final String RISORSA = "id";
    private static final String FOTO = "/api/opt/profilo/foto";
    private static final String MODIFICA_FOTO = "OPT_FOTO";
    private static final String ETICHETTA_FOTO = "Modifica della foto dell'OPT";

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(ACCESSI, "RECUPERO_PASSWORD_RICHIESTA", "Richiesta di recupero della password", POST,
                        "/api/auth/recupera").ancheSenzaSessione(),
                comando(ACCESSI, "RECUPERO_PASSWORD_COMPLETAMENTO", "Nuova password dal recupero", POST,
                        "/api/auth/recupera/conferma").ancheSenzaSessione(),
                comando(ACCESSI, "ATTIVAZIONE", "Attivazione dell'account", POST, "/api/auth/attiva/conferma")
                        .ancheSenzaSessione(),
                comando(ACCESSI, "ATTIVAZIONE_NUOVO_LINK", "Richiesta di un nuovo link di attivazione", POST,
                        "/api/auth/attiva/reinvio").ancheSenzaSessione(),
                comando(ACCESSI, "PASSKEY_REGISTRAZIONE", "Registrazione di una passkey", POST,
                        "/api/utenze/passkey/registrazione/conferma"),
                comando(ACCESSI, "PASSKEY_RIMOZIONE", "Rimozione di una passkey", POST,
                        "/api/utenze/passkey/{id}/rimozione").conRisorsa(RISORSA, uuid()),
                comando(ACCESSI, "PASSKEY_RINOMINA", "Nuovo nome di una passkey", PUT,
                        "/api/utenze/passkey/{id}/etichetta").conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPT_CREAZIONE", "Creazione di un'OPT", POST, "/api/opt"),
                comando(UTENZE, "OPT_IMPORTAZIONE", "Importazione delle OPT da CSV", POST, "/api/opt/importazioni"),
                comando(UTENZE, "OPT_REINVIO_INVITO", "Nuovo invito a un'OPT", POST, "/api/opt/{id}/reinvia-invito")
                        .conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPT_REVOCA", "Revoca di un'OPT", POST, "/api/opt/{id}/revoca")
                        .conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPT_RIATTIVAZIONE", "Riattivazione di un'OPT", POST, "/api/opt/{id}/riattiva")
                        .conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPT_EMAIL", "Modifica dell'email di accesso di un'OPT", PUT, "/api/opt/{id}/email")
                        .conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPT_ANAGRAFICA", "Modifica di denominazione e comune di un'OPT", PUT,
                        "/api/opt/{id}/anagrafica").conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPERATORE_CREAZIONE", "Creazione di un operatore", POST, "/api/utenze/operatori"),
                comando(UTENZE, "OPERATORE_REINVIO_INVITO", "Nuovo invito a un operatore", POST,
                        "/api/operatori/{id}/reinvia-invito").conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPERATORE_REVOCA", "Revoca di un operatore", POST, "/api/operatori/{id}/revoca")
                        .conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPERATORE_RIATTIVAZIONE", "Riattivazione di un operatore", POST,
                        "/api/operatori/{id}/riattiva").conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPERATORE_EMAIL", "Modifica dell'email di accesso di un operatore", PUT,
                        "/api/operatori/{id}/email").conRisorsa(RISORSA, uuid()),
                comando(UTENZE, "OPT_PROFILO", "Modifica del profilo dell'OPT", PUT, "/api/opt/profilo"),
                comando(UTENZE, "OPERATORE_PROFILO", "Modifica del profilo dell'operatore", PUT,
                        "/api/operatore/profilo"),
                comando(UTENZE, MODIFICA_FOTO, ETICHETTA_FOTO, PUT, FOTO),
                comando(UTENZE, MODIFICA_FOTO, ETICHETTA_FOTO, DELETE, FOTO),
                comando(UTENZE, "CONSENSO_MISURAZIONE", "Scelta sulla misurazione delle aperture delle email", PUT,
                        "/api/account/consensi/misurazione"),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_SBLOCCO", "Sblocco delle impostazioni", POST,
                        "/api/impostazioni/sblocco/password"),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_SBLOCCO_PASSKEY", "Sblocco delle impostazioni con passkey", POST,
                        "/api/impostazioni/sblocco/passkey"),
                comando(IMPOSTAZIONI, "IMPOSTAZIONI_BLOCCO", "Blocco delle impostazioni", DELETE,
                        "/api/impostazioni/sblocco"));
    }
}
