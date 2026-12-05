package it.unina.picus.stato.registro;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configurazione {@code stato}: i componenti monitorati e quanto a lungo un dato pubblicato resta valido.
 *
 * @param componenti elenco dei servizi, nell'ordine in cui compaiono nella pagina
 * @param validita   oltre questo tempo dall'ultima rilevazione la pagina considera i dati scaduti
 */
@ConfigurationProperties("stato")
public record ProprietaStato(List<ComponenteMonitorato> componenti, Duration validita) {

    public ProprietaStato {
        if (componenti == null || componenti.isEmpty()) {
            throw new IllegalArgumentException("Serve almeno un componente in stato.componenti");
        }
        Set<String> visti = new HashSet<>();
        for (ComponenteMonitorato componente : componenti) {
            if (!visti.add(componente.id())) {
                throw new IllegalArgumentException("Componente duplicato in stato.componenti: " + componente.id());
            }
        }
        if (validita == null || validita.isNegative() || validita.isZero()) {
            throw new IllegalArgumentException("stato.validita deve essere una durata positiva");
        }
        componenti = List.copyOf(componenti);
    }
}
