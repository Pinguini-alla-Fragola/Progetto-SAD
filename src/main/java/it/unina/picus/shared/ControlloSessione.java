package it.unina.picus.shared;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpSession;

/**
 * Filtro che chiude le sessioni non più valide. Il modulo Utenze lo implementa; {@link SecurityConfig}
 * lo inserisce nella catena di Spring Security subito dopo il caricamento della sessione, quindi
 * prima di CSRF e dei permessi di ruolo: una sessione revocata riceve lo stesso esito qualunque
 * area o metodo la prima richiesta usi. Non importa nulla dai moduli applicativi.
 */
public interface ControlloSessione extends Filter {

    /**
     * Dice, con i soli dati in memoria, se la sessione ha superato l'inattività o la durata massima, oppure è già
     * invalidata: la sua prossima richiesta la chiuderà. Serve a chi tiene aperta una sessione senza farle richieste,
     * come il flusso degli aggiornamenti; non legge il database e non cambia la sessione.
     *
     * @param sessione sessione da controllare
     * @return vero se la sessione non è più utilizzabile
     */
    boolean scaduta(HttpSession sessione);
}
