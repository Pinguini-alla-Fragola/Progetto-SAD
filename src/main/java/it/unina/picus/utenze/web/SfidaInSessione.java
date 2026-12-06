package it.unina.picus.utenze.web;

import org.springframework.web.util.WebUtils;

import it.unina.picus.utenze.interno.applicazione.SfidaPasskey;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Conserva e preleva la sfida WebAuthn nella sessione HTTP. Il prelievo (lettura e rimozione) avviene sotto il
 * mutex della sessione: due richieste concorrenti della stessa sessione non possono ottenere entrambe la stessa
 * sfida, che vale una volta sola anche se la verifica fallisce. Vale per un'istanza sola dell'applicazione, come
 * la sessione HTTP in memoria.
 */
final class SfidaInSessione {

    private SfidaInSessione() {
    }

    static void conserva(HttpServletRequest richiesta, String attributo, SfidaPasskey sfida) {
        HttpSession sessione = richiesta.getSession();
        synchronized (WebUtils.getSessionMutex(sessione)) {
            sessione.setAttribute(attributo, sfida);
        }
    }

    /**
     * Preleva la sfida e la toglie dalla sessione.
     *
     * @return la sfida, oppure {@code null} se manca, è già stata usata o non è del tipo atteso
     */
    static SfidaPasskey preleva(HttpServletRequest richiesta, String attributo) {
        HttpSession sessione = richiesta.getSession(false);
        if (sessione == null) {
            return null;
        }
        Object sfida;
        synchronized (WebUtils.getSessionMutex(sessione)) {
            sfida = sessione.getAttribute(attributo);
            sessione.removeAttribute(attributo);
        }
        return sfida instanceof SfidaPasskey valida ? valida : null;
    }
}
