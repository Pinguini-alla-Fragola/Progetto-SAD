package it.unina.picus.utenze.web;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

import org.springframework.web.util.WebUtils;

import it.unina.picus.utenze.interno.applicazione.AvvisiSedeOpt;
import jakarta.servlet.http.HttpSession;

/**
 * Conserva solo l'ultimo controllo della sessione. L'identificativo distingue anche due schede
 * che hanno selezionato lo stesso file. I client senza intestazione usano il controllo senza id.
 * La lettura e il consumo sono atomici, senza trattenere il mutex durante l'importazione.
 */
record AvvisiSedeInSessione(UUID controllo, AvvisiSedeOpt avvisi) implements Serializable {

    private static final long serialVersionUID = 1L;
    static final String INTESTAZIONE = "X-Picus-Controllo-CSV";
    private static final String ATTRIBUTO = AvvisiSedeInSessione.class.getName();

    /** Invalida la verifica precedente anche se il file sostitutivo risulta illeggibile. */
    static AvvisiSedeInSessione inizia(HttpSession sessione, UUID controllo) {
        var avvio = new AvvisiSedeInSessione(controllo, null);
        synchronized (WebUtils.getSessionMutex(sessione)) {
            sessione.setAttribute(ATTRIBUTO, avvio);
        }
        return avvio;
    }

    /** Una risposta tardiva non può sostituire gli avvisi del file selezionato dopo. */
    void completa(HttpSession sessione, AvvisiSedeOpt verificati) {
        synchronized (WebUtils.getSessionMutex(sessione)) {
            if (sessione.getAttribute(ATTRIBUTO) == this) {
                sessione.setAttribute(ATTRIBUTO, new AvvisiSedeInSessione(controllo, verificati));
            }
        }
    }

    /** Una conferma di un'altra scheda non consuma l'avviso corrente. */
    static AvvisiSedeOpt preleva(HttpSession sessione, UUID controllo) {
        synchronized (WebUtils.getSessionMutex(sessione)) {
            if (sessione.getAttribute(ATTRIBUTO) instanceof AvvisiSedeInSessione corrente
                    && Objects.equals(controllo, corrente.controllo())) {
                sessione.removeAttribute(ATTRIBUTO);
                return corrente.avvisi();
            }
            return null;
        }
    }
}
