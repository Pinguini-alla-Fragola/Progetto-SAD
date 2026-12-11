package it.unina.picus.shared.operazioni;

import static it.unina.picus.shared.operazioni.GruppoOperazioni.ACCESSI;
import static it.unina.picus.shared.operazioni.OperazioneTracciata.comando;

import java.util.List;

import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

/**
 * Accesso e uscita, gestiti da {@code SecurityConfig} con il modulo e con le API JSON, e accesso con passkey, che apre
 * la sessione come il login con password.
 */
@Component
class OperazioniTracciateAccesso implements OperazioniTracciate {

    private static final String ACCESSO = "ACCESSO";
    private static final String ETICHETTA_ACCESSO = "Accesso";
    private static final String ACCESSO_PASSKEY = "ACCESSO_PASSKEY";
    private static final String ETICHETTA_ACCESSO_PASSKEY = "Accesso con passkey";
    private static final String USCITA = "USCITA";
    private static final String ETICHETTA_USCITA = "Uscita";

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(ACCESSI, ACCESSO, ETICHETTA_ACCESSO, HttpMethod.POST, "/login").accesso(),
                comando(ACCESSI, ACCESSO, ETICHETTA_ACCESSO, HttpMethod.POST, "/api/auth/login").accesso(),
                comando(ACCESSI, ACCESSO_PASSKEY, ETICHETTA_ACCESSO_PASSKEY, HttpMethod.POST,
                        "/api/auth/passkey/accesso").accesso(),
                comando(ACCESSI, USCITA, ETICHETTA_USCITA, HttpMethod.POST, "/logout"),
                comando(ACCESSI, USCITA, ETICHETTA_USCITA, HttpMethod.POST, "/api/auth/logout"));
    }
}
