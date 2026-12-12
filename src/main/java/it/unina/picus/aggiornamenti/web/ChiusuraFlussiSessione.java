package it.unina.picus.aggiornamenti.web;

import org.springframework.stereotype.Component;

import it.unina.picus.aggiornamenti.interno.applicazione.RegistroConnessioni;

import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;

/** Alla fine di una sessione (uscita, scadenza, chiusura dopo una revoca) chiude i suoi flussi. */
@Component
class ChiusuraFlussiSessione implements HttpSessionListener {

    private final RegistroConnessioni registro;

    ChiusuraFlussiSessione(RegistroConnessioni registro) {
        this.registro = registro;
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent evento) {
        registro.chiudiSessione(evento.getSession().getId());
    }
}
