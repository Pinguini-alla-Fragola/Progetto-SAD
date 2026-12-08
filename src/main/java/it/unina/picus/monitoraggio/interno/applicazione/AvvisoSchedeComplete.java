package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchede;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;

/** Avvisa il Banco quando tutti gli operatori attivi hanno inviato la scheda di un trimestre. */
@Component
class AvvisoSchedeComplete {

    private final ArchivioSchede archivio;
    private final UtenzeApi utenze;
    private final NotificheMonitoraggioApi notifiche;

    AvvisoSchedeComplete(ArchivioSchede archivio, UtenzeApi utenze, NotificheMonitoraggioApi notifiche) {
        this.archivio = archivio;
        this.utenze = utenze;
        this.notifiche = notifiche;
    }

    /**
     * Va chiamato nella transazione che registra la scheda di un operatore. Il blocco sul trimestre fa vedere a ogni
     * invio le schede degli invii concorrenti già confermati, così l'ultimo dei due vede il trimestre completo.
     *
     * @param trimestre trimestre della scheda appena registrata
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void seCompleto(Trimestre trimestre) {
        archivio.bloccaTrimestre(trimestre);
        Set<UUID> autori = archivio.autoriDelTrimestre(trimestre, TipoScheda.OPERATORE);
        boolean completo = utenze.elencoAccountAttivi(RuoloUtente.OPERATORE).stream()
                .map(AccountSintetico::id)
                .allMatch(autori::contains);
        if (completo) {
            notifiche.notificaSchedeComplete(trimestre.anno(), trimestre.numero());
        }
    }
}
