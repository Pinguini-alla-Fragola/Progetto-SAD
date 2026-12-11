package it.unina.picus.shared;

import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.authentication.logout.LogoutHandler;

import jakarta.servlet.Filter;

/**
 * «Resta connesso su questo dispositivo» (#532). Il modulo Utenze lo implementa; {@link SecurityConfig} lo collega
 * senza conoscerne i dettagli:
 * <ul>
 *   <li>come filtro, subito dopo il caricamento della sessione e prima del {@link ControlloSessione} e di CSRF: senza
 *       una sessione valida ripristina l'accesso dal cookie del dispositivo e apre una sessione ordinaria;</li>
 *   <li>come {@link RememberMeServices} dei login con password (modulo e JSON): dopo un accesso riuscito registra il
 *       dispositivo, solo se l'utente lo ha chiesto ({@value #PARAMETRO} nel modulo, {@link #RICHIESTO} per il JSON);
 *       {@code autoLogin} non serve, perché il ripristino lo fa il filtro;</li>
 *   <li>come {@link LogoutHandler}: l'uscita dimentica il dispositivo.</li>
 * </ul>
 * Non importa nulla dai moduli applicativi.
 */
public interface RestaConnesso extends Filter, RememberMeServices, LogoutHandler {

    /** Parametro del modulo di accesso che chiede di restare connessi. */
    String PARAMETRO = "resta-connesso";

    /** Attributo della richiesta con cui il login JSON dice che l'utente ha chiesto di restare connesso. */
    String RICHIESTO = RestaConnesso.class.getName() + ".richiesto";
}
