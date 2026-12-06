package it.unina.picus.utenze.web;

import java.util.Optional;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Aggiunge a ogni pagina HTML di un account autenticato i dati del menu dell'account, compreso il tema: la pagina
 * arriva già con i colori scelti, senza mostrare prima quelli predefiniti. Vale per le pagine di tutti i moduli e non
 * per le API, i redirect e i frammenti, che non hanno testata.
 */
@Configuration
class TestataAccountInterceptor implements WebMvcConfigurer, HandlerInterceptor {

    /** Nome del modello letto dal frammento {@code fragments/azioni-testata :: azioni}. */
    static final String ATTRIBUTO = "testataAccount";

    private final PreferenzeAccount preferenze;

    TestataAccountInterceptor(PreferenzeAccount preferenze) {
        this.preferenze = preferenze;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        registro.addInterceptor(this);
    }

    @Override
    public void postHandle(HttpServletRequest richiesta, HttpServletResponse risposta, Object gestore,
            ModelAndView vista) {
        if (vista == null || !paginaIntera(vista.getViewName())) {
            return;
        }
        accountVerificato(richiesta).flatMap(identita -> preferenze.intestazione(identita.accountId()))
                .ifPresent(intestazione -> vista.addObject(ATTRIBUTO, TestataAccount.di(intestazione)));
    }

    /** I frammenti ({@code vista :: frammento}) e i redirect non hanno una testata da riempire. */
    private static boolean paginaIntera(String nomeVista) {
        return nomeVista != null && !nomeVista.startsWith("redirect:") && !nomeVista.contains("::");
    }

    /** Account che il controllo della sessione ha appena verificato per questa richiesta. */
    private static Optional<IdentitaAutenticata> accountVerificato(HttpServletRequest richiesta) {
        return richiesta.getAttribute(IdentitaResolver.ATTRIBUTO_IDENTITA) instanceof IdentitaAutenticata identita
                ? Optional.of(identita)
                : Optional.empty();
    }
}
