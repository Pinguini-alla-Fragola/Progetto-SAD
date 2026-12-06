package it.unina.picus.shared;

import static it.unina.picus.shared.GruppoOperazioni.ACCESSI;
import static it.unina.picus.shared.OperazioneTracciata.comando;

import java.util.List;

import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

/** Accesso e uscita, gestiti da {@link SecurityConfig} con il modulo e con le API JSON. */
@Component
class OperazioniTracciateAccesso implements OperazioniTracciate {

    private static final String ACCESSO = "ACCESSO";
    private static final String ETICHETTA_ACCESSO = "Accesso";
    private static final String USCITA = "USCITA";
    private static final String ETICHETTA_USCITA = "Uscita";

    @Override
    public List<OperazioneTracciata> operazioni() {
        return List.of(
                comando(ACCESSI, ACCESSO, ETICHETTA_ACCESSO, HttpMethod.POST, "/login").accesso(),
                comando(ACCESSI, ACCESSO, ETICHETTA_ACCESSO, HttpMethod.POST, "/api/auth/login").accesso(),
                comando(ACCESSI, USCITA, ETICHETTA_USCITA, HttpMethod.POST, "/logout"),
                comando(ACCESSI, USCITA, ETICHETTA_USCITA, HttpMethod.POST, "/api/auth/logout"));
    }
}
