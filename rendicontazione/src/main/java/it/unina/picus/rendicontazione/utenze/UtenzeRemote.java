package it.unina.picus.rendicontazione.utenze;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

import it.unina.picus.rendicontazione.dominio.Anagrafica;
import it.unina.picus.rendicontazione.dominio.AnagraficheOperatori;
import it.unina.picus.rendicontazione.dominio.OperatoriAttivi;
import it.unina.picus.rendicontazione.dominio.UtenzeNonDisponibiliException;
import it.unina.picus.rendicontazione.utenze.ClientUtenze.AnagraficaJson;

/**
 * Letture sincrone da Utenze: l'anagrafica dell'operatore all'apertura del modulo e all'invio, gli operatori attivi
 * per la completezza. Un errore di rete, un timeout o una risposta di errore diventano
 * {@link UtenzeNonDisponibiliException} dopo un solo nuovo tentativo, a meno che il circuito sia già aperto.
 */
@Component
class UtenzeRemote implements AnagraficheOperatori, OperatoriAttivi {

    private final ClientUtenze client;
    private final CircuitBreaker circuito;

    UtenzeRemote(ClientUtenze client, CircuitBreaker circuitoUtenze) {
        this.client = client;
        this.circuito = circuitoUtenze;
    }

    @Override
    @Retryable(includes = UtenzeNonDisponibiliException.class, excludes = CircuitoUtenzeApertoException.class,
            maxRetries = 1, delay = 0, jitter = 200)
    public Optional<Anagrafica> anagrafica(UUID operatoreId) {
        return protetta(() -> {
            try {
                AnagraficaJson letta = client.anagrafica(operatoreId);
                return Optional.of(new Anagrafica(letta.nome(), letta.cognome(), letta.codiceFiscale()));
            } catch (HttpClientErrorException.NotFound ex) {
                return Optional.empty();
            }
        });
    }

    @Override
    @Retryable(includes = UtenzeNonDisponibiliException.class, excludes = CircuitoUtenzeApertoException.class,
            maxRetries = 1, delay = 0, jitter = 200)
    public Set<UUID> confermati() {
        return protetta(() -> new HashSet<>(client.attivi("OPERATORE").ids()));
    }

    private <T> T protetta(Supplier<T> chiamata) {
        try {
            return circuito.executeSupplier(chiamata);
        } catch (CallNotPermittedException ex) {
            throw new CircuitoUtenzeApertoException(ex);
        } catch (RestClientException ex) {
            throw new UtenzeNonDisponibiliException("Utenze non ha risposto: " + ex.getClass().getSimpleName(), ex);
        }
    }
}
