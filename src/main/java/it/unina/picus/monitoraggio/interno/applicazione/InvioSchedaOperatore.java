package it.unina.picus.monitoraggio.interno.applicazione;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaSintesi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeOperatore;
import it.unina.picus.monitoraggio.interno.dominio.CategorieSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Invio della scheda personale: controlla periodo e categorie, registra la scheda e, quando con essa tutti gli
 * operatori attivi hanno inviato la scheda del trimestre, avvisa il Banco una volta sola.
 */
@Component
class InvioSchedaOperatore {

    private static final ZoneId FUSO_RENDICONTAZIONE = ZoneId.of("Europe/Rome");

    private final ArchivioSchedeOperatore archivio;
    private final CategorieSchedeRendicontabili categorie;
    private final UtenzeApi utenze;
    private final NotificheMonitoraggioApi notifiche;
    private final Clock orologio;

    InvioSchedaOperatore(ArchivioSchedeOperatore archivio, CategorieSchedeRendicontabili categorie, UtenzeApi utenze,
            NotificheMonitoraggioApi notifiche, Clock orologio) {
        this.archivio = archivio;
        this.categorie = categorie;
        this.utenze = utenze;
        this.notifiche = notifiche;
        this.orologio = orologio;
    }

    /**
     * Registra la scheda dell'operatore per un trimestre concluso.
     *
     * @param attore identità verificata dell'operatore
     * @param trimestre periodo rendicontato
     * @param dati conteggi dichiarati
     * @return identificativo della scheda registrata
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID invia(IdentitaAutenticata attore, Trimestre trimestre, DatiSchedaOperatore dati) {
        RegoleAccessoScheda.verificaOperatore(attore);
        TracciatoSchedaOperatore.valida(trimestre, dati);
        var istanteInvio = orologio.instant();
        var dataInvio = LocalDate.ofInstant(istanteInvio, FUSO_RENDICONTAZIONE);
        int annoCorrente = dataInvio.getYear();
        int trimestreCorrente = dataInvio.get(IsoFields.QUARTER_OF_YEAR);
        if (trimestre.anno() > annoCorrente
                || (trimestre.anno() == annoCorrente && trimestre.numero() >= trimestreCorrente)) {
            throw new DatiSchedaNonValidiException(Map.of("trimestre", "Scegli un trimestre concluso"));
        }

        // Il blocco in lettura fa attendere una pubblicazione concorrente fino al commit dell'invio.
        ConfigurazioneTrimestre conf = categorie.configurazionePerInvio(trimestre);
        conf.richiediInvii(ServizioSchedeOperatore.CONFIGURAZIONE_NON_PUBBLICATA);
        conf.versionePubblicata().ifPresent(pubblicata -> {
            Set<String> ammesse = pubblicata.codiciAmmessi();
            if (!dati.conteggi().keySet().stream().allMatch(ammesse::contains)) {
                throw new DatiSchedaNonValidiException(Map.of("conteggi",
                        "Contiene categorie non previste dalla configurazione pubblicata per il trimestre"));
            }
        });
        UUID versioneCategorieId = conf.versioneAssegnata().map(VersioneCategorie::id).orElse(null);

        var sintesi = new SchedaSintesi(UUID.randomUUID(), attore.accountId(), trimestre, istanteInvio);
        archivio.registra(new SchedaOperatore(sintesi, dati), versioneCategorieId);
        avvisaSeCompleto(trimestre);
        return sintesi.id();
    }

    /** Il blocco sul periodo fa vedere a ogni invio le schede degli invii concorrenti già confermati. */
    private void avvisaSeCompleto(Trimestre trimestre) {
        archivio.bloccaTrimestre(trimestre);
        Set<UUID> inviate = archivio.operatoriConScheda(trimestre);
        boolean completo = utenze.elencoAccountAttivi(RuoloUtente.OPERATORE).stream()
                .map(AccountSintetico::id)
                .allMatch(inviate::contains);
        if (completo) {
            notifiche.notificaSchedeComplete(trimestre.anno(), trimestre.numero());
        }
    }
}
