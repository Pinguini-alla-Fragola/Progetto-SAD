package it.unina.picus.utenze.web;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

import it.unina.picus.shared.ControlloSessione;
import it.unina.picus.shared.RestaConnesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.AccessiPersistenti;
import it.unina.picus.utenze.interno.applicazione.AccessiPersistenti.Ripristino;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Accesso persistente sul dispositivo (#532) nel web: cookie del dispositivo, ripristino dell'accesso, emissione
 * dopo ogni login riuscito, con password o con passkey, revoca all'uscita. Non c'è un'opzione da scegliere: il
 * dispositivo resta connesso finché l'utente non esce.
 *
 * <p>Il cookie {@value #COOKIE} è dedicato, {@code HttpOnly}, {@code SameSite=Lax}, {@code Secure} come quello della
 * sessione ({@code PICUS_COOKIE_SECURE}) e scade dopo la durata concordata dall'ultimo utilizzo. Contiene solo
 * l'identificativo del dispositivo e un segreto casuale.</p>
 *
 * <p>Il ripristino avviene quando la richiesta non ha una sessione autenticata valida: nessuna sessione, sessione
 * anonima, oppure sessione oltre l'inattività o la durata massima. Apre una sessione ordinaria, con nuovo
 * identificativo e nuovo token CSRF, che ha gli stessi limiti di quella del login: per le operazioni sensibili
 * restano i controlli di sempre (password delle impostazioni del Banco o passkey, password per gestire le passkey).
 * Il flusso degli aggiornamenti e le riletture automatiche non ripristinano l'accesso: una pagina lasciata aperta non
 * tiene connesso il dispositivo (ADR-011); lo fa la prossima richiesta dell'utente.</p>
 *
 * <p>Ogni sessione aperta con il dispositivo, dal ripristino o dall'accesso, resta legata a lui: quando
 * il dispositivo viene dimenticato (uscita, revoca, segreto rubato) si chiudono anche le altre sue sessioni, per
 * esempio quelle aperte da due schede riaperte insieme.</p>
 */
@Component
class RestaConnessoFilter extends OncePerRequestFilter implements RestaConnesso {

    /** Nome del cookie del dispositivo. */
    static final String COOKIE = "PICUS_RESTA_CONNESSO";

    /** Attributo di sessione con l'identificativo del dispositivo da cui la sessione è stata aperta. */
    static final String DISPOSITIVO = RestaConnessoFilter.class.getName() + ".dispositivo";

    /** Gli accessi decidono da soli del dispositivo: ripristinarlo prima sarebbe inutile. */
    private static final RequestMatcher PAGINE_DI_ACCESSO = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/login"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/login"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/passkey/**"));

    private final AccessiPersistenti accessi;
    private final AutenticazioneUtenze utenze;
    private final ControlloSessione controlloSessione;
    private final SessioniPicus sessioni;
    private final boolean cookieSicuro;
    private final WebAuthenticationDetailsSource dettagli = new WebAuthenticationDetailsSource();

    RestaConnessoFilter(AccessiPersistenti accessi, AutenticazioneUtenze utenze, ControlloSessione controlloSessione,
            SessioniPicus sessioni, @Value("${server.servlet.session.cookie.secure:true}") boolean cookieSicuro) {
        this.accessi = accessi;
        this.utenze = utenze;
        this.controlloSessione = controlloSessione;
        this.sessioni = sessioni;
        this.cookieSicuro = cookieSicuro;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return VerificaSessioneFilter.assetStatico(request) || PAGINE_DI_ACCESSO.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chiudiSeDispositivoDimenticato(request);
        String valore = valoreCookie(request);
        if (valore != null && VerificaSessioneFilter.attivitaDellUtente(request) && !sessioneValida(request)) {
            ripristina(valore, request, response);
        }
        chain.doFilter(request, response);
    }

    private void ripristina(String valore, HttpServletRequest request, HttpServletResponse response) {
        Optional<Ripristino> ripristino = accessi.ripristina(valore);
        if (ripristino.isEmpty()) {
            cancellaCookie(request, response);
            return;
        }
        AccessoVerificato accesso = ripristino.get().accesso();
        sessioni.apri(PrincipalePicus.autenticazione(accesso.identita(), accesso.versioneCredenziali(),
                dettagli.buildDetails(request)), request, response);
        legaAlDispositivo(request, valore);
        ripristino.get().nuovoValore().ifPresent(nuovo -> scriviCookie(request, response, nuovo));
    }

    /**
     * Una sessione legata a un dispositivo che non è più connesso si chiude: il resto della catena la tratta come una
     * richiesta senza accesso (OWASP Session Management, uscita). Se a dimenticare il dispositivo è stata la revoca
     * dell'account o un cambio delle credenziali, la sessione la chiude {@link VerificaSessioneFilter}, che lo segnala
     * come ha sempre fatto.
     */
    private void chiudiSeDispositivoDimenticato(HttpServletRequest request) {
        HttpSession sessione = request.getSession(false);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (sessione == null || auth == null || !(auth.getPrincipal() instanceof PrincipalePicus principale)) {
            return;
        }
        try {
            if (sessione.getAttribute(DISPOSITIVO) instanceof UUID dispositivo
                    && !accessi.connesso(dispositivo, principale.accountId())
                    && utenze.verificaAccountSessione(principale.accountId(), principale.versioneCredenziali())
                            .isPresent()) {
                sessione.invalidate();
                SecurityContextHolder.clearContext();
            }
        } catch (IllegalStateException giaInvalidata) {
            SecurityContextHolder.clearContext();
        }
    }

    private void legaAlDispositivo(HttpServletRequest request, String valore) {
        HttpSession sessione = request.getSession(false);
        if (sessione != null) {
            accessi.dispositivo(valore).ifPresent(dispositivo -> sessione.setAttribute(DISPOSITIVO, dispositivo));
        }
    }

    /** Una sessione autenticata da PICUS e non ancora oltre i suoi limiti: il dispositivo non serve. */
    private boolean sessioneValida(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof PrincipalePicus)) {
            return false;
        }
        HttpSession sessione = request.getSession(false);
        return sessione == null || !controlloSessione.scaduta(sessione);
    }

    /**
     * Dopo un accesso riuscito: registra il dispositivo con un nuovo segreto e dimentica quello eventualmente già
     * presentato, che poteva essere di un altro account.
     *
     * @param request richiesta dell'accesso
     * @param response risposta dell'accesso
     * @param accesso accesso appena verificato
     */
    void dopoAccesso(HttpServletRequest request, HttpServletResponse response, AccessoVerificato accesso) {
        // Il login con password cambia solo l'identificativo della sessione e ne conserva gli attributi: il legame
        // con il dispositivo di prima va tolto qui, o la nuova sessione si chiuderebbe con lui. Lo stesso vale per la
        // durata: senza ripartire, la nuova sessione avrebbe solo il tempo rimasto a quella di prima.
        VerificaSessioneFilter.ricomincia(request);
        dopoAccesso(request, response, accesso, staccaDalDispositivo(request));
    }

    /**
     * Come {@link #dopoAccesso(HttpServletRequest, HttpServletResponse, AccessoVerificato)}, per gli accessi
     * che sostituiscono la sessione (passkey): il legame con il dispositivo di prima va letto con
     * {@link #staccaDalDispositivo} dopo la verifica e prima di chiudere la vecchia sessione.
     *
     * @param legatoPrima dispositivo a cui era legata la sessione sostituita, da dimenticare
     */
    void dopoAccesso(HttpServletRequest request, HttpServletResponse response, AccessoVerificato accesso,
            Optional<UUID> legatoPrima) {
        legatoPrima.ifPresent(accessi::dimentica);
        String precedente = valoreCookie(request);
        if (precedente != null) {
            accessi.revoca(precedente);
        }
        String valore = accessi.emetti(accesso);
        legaAlDispositivo(request, valore);
        scriviCookie(request, response, valore);
    }

    /**
     * Dopo un cambio delle credenziali fatto da questa sessione (rimozione di una passkey): il dispositivo resta
     * connesso con la nuova versione, gli altri no.
     */
    void riallinea(HttpServletRequest request, PrincipalePicus principale, long nuovaVersione) {
        String valore = valoreCookie(request);
        if (valore != null) {
            accessi.riallinea(valore, principale.accountId(), principale.versioneCredenziali(), nuovaVersione);
        }
    }

    /** Il ripristino lo fa il filtro, prima del controllo della sessione e di CSRF. */
    @Override
    public Authentication autoLogin(HttpServletRequest request, HttpServletResponse response) {
        return null;
    }

    /** Un tentativo sbagliato non tocca il dispositivo: potrebbe farlo chiunque conosca l'email. */
    @Override
    public void loginFail(HttpServletRequest request, HttpServletResponse response) {
        // nulla da fare
    }

    @Override
    public void loginSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication successfulAuthentication) {
        if (successfulAuthentication.getPrincipal() instanceof PrincipalePicus principale) {
            var accesso = new AccessoVerificato(new IdentitaAutenticata(principale.accountId(), principale.ruolo()),
                    principale.versioneCredenziali());
            dopoAccesso(request, response, accesso);
        }
    }

    /**
     * All'uscita il dispositivo non resta connesso: quello del cookie e quello a cui è legata la sessione, anche se il
     * browser non presenta più il cookie. Le altre sessioni dello stesso dispositivo si chiudono alla loro prossima
     * richiesta.
     */
    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        staccaDalDispositivo(request).ifPresent(accessi::dimentica);
        String valore = valoreCookie(request);
        if (valore != null) {
            accessi.revoca(valore);
            cancellaCookie(request, response);
        }
    }

    /** Toglie dalla sessione il legame con il dispositivo e lo restituisce. */
    static Optional<UUID> staccaDalDispositivo(HttpServletRequest request) {
        HttpSession sessione = request.getSession(false);
        if (sessione == null) {
            return Optional.empty();
        }
        try {
            Object legato = sessione.getAttribute(DISPOSITIVO);
            sessione.removeAttribute(DISPOSITIVO);
            return legato instanceof UUID dispositivo ? Optional.of(dispositivo) : Optional.empty();
        } catch (IllegalStateException giaInvalidata) {
            return Optional.empty();
        }
    }

    private static String valoreCookie(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, COOKIE);
        return cookie == null || cookie.getValue().isEmpty() ? null : cookie.getValue();
    }

    private void scriviCookie(HttpServletRequest request, HttpServletResponse response, String valore) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(request, valore).maxAge(accessi.durata()).build().toString());
    }

    private void cancellaCookie(HttpServletRequest request, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(request, "").maxAge(0).build().toString());
    }

    private ResponseCookie.ResponseCookieBuilder cookie(HttpServletRequest request, String valore) {
        String percorso = request.getContextPath().isEmpty() ? "/" : request.getContextPath();
        return ResponseCookie.from(COOKIE, valore).path(percorso).httpOnly(true).secure(cookieSicuro).sameSite("Lax");
    }
}
