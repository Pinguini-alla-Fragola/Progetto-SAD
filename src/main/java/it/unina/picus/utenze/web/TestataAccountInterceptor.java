package it.unina.picus.utenze.web;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount;
import it.unina.picus.utenze.web.ContenutoAiuto.VoceAiuto;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Aggiunge a ogni pagina HTML di un account autenticato i dati del menu dell'account, compreso il tema: la pagina
 * arriva già con i colori scelti, senza mostrare prima quelli predefiniti. Vale per le pagine di tutti i moduli e non
 * per le API, i redirect e i frammenti, che non hanno testata.
 */
@Configuration
class TestataAccountInterceptor implements WebMvcConfigurer, HandlerInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(TestataAccountInterceptor.class);

    /** Nome del modello letto dal frammento {@code fragments/azioni-testata :: azioni}. */
    static final String ATTRIBUTO = "testataAccount";

    /** Vista degli errori ({@code templates/error.html}), che prende il tema dell'account quando può leggerlo. */
    private static final String PAGINA_ERRORE = "error";

    private final PreferenzeAccount preferenze;
    private final List<VoceAiuto> aiuto;
    private final boolean informativeDisponibili;

    TestataAccountInterceptor(PreferenzeAccount preferenze, InformativeAiuto informative) {
        this.preferenze = preferenze;
        this.informativeDisponibili = informative.disponibili();
        this.aiuto = ContenutoAiuto.voci(informativeDisponibili);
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
        vista.addObject("informativeDisponibili", informativeDisponibili);
        if (!PAGINA_ERRORE.equals(vista.getViewName())) {
            aggiungiTestata(richiesta, vista);
            return;
        }
        try {
            aggiungiTestata(richiesta, vista);
        } catch (RuntimeException errore) {
            // La pagina di errore non deve fallire a sua volta: senza preferenze resta con i colori predefiniti.
            LOG.debug("Pagina di errore senza la testata dell'account", errore);
        }
    }

    private void aggiungiTestata(HttpServletRequest richiesta, ModelAndView vista) {
        accountVerificato(richiesta).flatMap(identita -> preferenze.intestazione(identita.accountId()))
                .ifPresent(intestazione -> vista.addObject(ATTRIBUTO, TestataAccount.di(intestazione, aiuto)));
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
