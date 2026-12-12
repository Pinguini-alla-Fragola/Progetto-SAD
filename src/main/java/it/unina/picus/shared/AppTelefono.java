package it.unina.picus.shared;

import java.util.regex.Pattern;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Dice alle pagine HTML se le ha chieste l'app per iPhone o Android, che aggiunge il proprio segno allo user agent
 * (app/mobile/capacitor.config.js). Solo nell'app le sezioni dell'area di lavoro stanno nella barra in basso del
 * telefono ({@code fragments/layout :: barraSchede}); nel browser del telefono resta il menu laterale con il suo
 * pulsante, come sul computer.
 */
@Configuration
class AppTelefono implements WebMvcConfigurer, HandlerInterceptor {

    /** Nome del modello letto dai frammenti: vero nelle pagine aperte dall'app per telefono. */
    static final String ATTRIBUTO = "appTelefono";

    /** Segno dell'app nello user agent, lo stesso cercato da gesto-menu.js. */
    private static final Pattern SEGNO = Pattern.compile("PICUS-App/\\S+ \\((?:iOS|Android)\\)");

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        registro.addInterceptor(this);
    }

    @Override
    public void postHandle(HttpServletRequest richiesta, HttpServletResponse risposta, Object gestore,
            ModelAndView vista) {
        if (vista != null && paginaIntera(vista.getViewName())) {
            vista.addObject(ATTRIBUTO, daApp(richiesta.getHeader(HttpHeaders.USER_AGENT)));
        }
    }

    /** {@return se lo user agent è quello dell'app per iPhone o Android} */
    static boolean daApp(String agente) {
        return agente != null && SEGNO.matcher(agente).find();
    }

    /** I frammenti ({@code vista :: frammento}) e i redirect non hanno una testata. */
    private static boolean paginaIntera(String nomeVista) {
        return nomeVista != null && !nomeVista.startsWith("redirect:") && !nomeVista.contains("::");
    }
}
