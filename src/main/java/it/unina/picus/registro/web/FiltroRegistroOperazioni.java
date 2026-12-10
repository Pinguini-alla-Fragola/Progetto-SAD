package it.unina.picus.registro.web;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.registro.interno.applicazione.RegistroOperazioni;
import it.unina.picus.registro.web.PercorsiTracciati.ComandoRiconosciuto;
import it.unina.picus.shared.operazioni.RegistrazioneOperazioni;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Annota nel registro i comandi tracciati, anche quelli respinti o finiti con un errore. Sta nella catena di Spring
 * Security subito dopo il caricamento della sessione ({@code SecurityConfig}): legge l'autenticazione prima e dopo il
 * resto della catena, così conosce chi ha chiesto l'operazione e se un accesso è riuscito.
 *
 * <p>L'indirizzo è quello del client visto da Tomcat: dietro il proxy fidato quello indicato dal proxy, senza proxy
 * fidato quello della connessione ({@code PICUS_FORWARD_HEADERS}, come per i limiti per IP). La voce non contiene
 * corpi delle richieste, parametri, token né email digitate. Un errore nella scrittura non cambia la risposta: resta
 * nel log del server.</p>
 */
@Component
class FiltroRegistroOperazioni extends OncePerRequestFilter implements RegistrazioneOperazioni {

    private static final Logger LOG = LoggerFactory.getLogger(FiltroRegistroOperazioni.class);

    private final PercorsiTracciati percorsi;
    private final RegistroOperazioni registro;
    private final Clock clock;

    FiltroRegistroOperazioni(PercorsiTracciati percorsi, RegistroOperazioni registro, Clock clock) {
        this.percorsi = percorsi;
        this.registro = registro;
        this.clock = clock;
    }

    /** Le letture non sono mai tracciate: per loro il filtro non confronta nemmeno il percorso. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !percorsi.usa(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<ComandoRiconosciuto> comando = percorsi.riconosci(request);
        if (comando.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        Instant istante = clock.instant();
        Authentication prima = autenticazione();
        int stato = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        try {
            chain.doFilter(request, response);
            stato = response.getStatus();
        } finally {
            annota(comando.get(), prima, autenticazione(), stato, request.getRemoteAddr(), istante);
        }
    }

    private void annota(ComandoRiconosciuto comando, Authentication prima, Authentication dopo, int stato,
            String indirizzoIp, Instant istante) {
        try {
            AnnotazioneComando.voce(comando, prima, dopo, stato, indirizzoIp, istante).ifPresent(registro::registra);
        } catch (RuntimeException e) {
            LOG.error("Voce del registro delle operazioni non scritta per {}", comando.operazione().codice(), e);
        }
    }

    private static Authentication autenticazione() {
        return SecurityContextHolder.getContext().getAuthentication();
    }
}
