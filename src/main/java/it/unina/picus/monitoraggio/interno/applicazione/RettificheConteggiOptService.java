package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoConteggi;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Disponibilità della rettifica dei conteggi per la OPT titolare (#418, #419). Legge le stesse regole che il
 * salvataggio dei conteggi applica al momento dell'invio, senza esporre le impostazioni del Banco: la UI la usa per
 * proporre la correzione, il controllo vero resta nel salvataggio.
 */
@Service
public class RettificheConteggiOptService {

    /**
     * Rettifica dei propri conteggi in un trimestre.
     *
     * @param trimestre trimestre consultato
     * @param finestra stato della finestra di rettifica dei conteggi
     * @param conInvii se la OPT ha già dichiarato conteggi nel trimestre
     */
    public record DisponibilitaConteggi(Trimestre trimestre, DisponibilitaRettifica finestra, boolean conInvii) {

        /** {@return se la OPT può correggere ora i conteggi del trimestre} */
        public boolean ammessa() {
            return conInvii && finestra.aperta();
        }
    }

    private final ConfigurazioneMonitoraggioRepository configurazione;
    private final ConteggioOptRepository conteggi;
    private final Clock orologio;

    /**
     * @param configurazione regole delle rettifiche dei conteggi
     * @param conteggi conteggi registrati
     * @param orologio orologio dell'applicazione
     */
    public RettificheConteggiOptService(ConfigurazioneMonitoraggioRepository configurazione,
            ConteggioOptRepository conteggi, Clock orologio) {
        this.configurazione = configurazione;
        this.conteggi = conteggi;
        this.orologio = Objects.requireNonNull(orologio, "orologio");
    }

    /**
     * @param attore identità verificata della OPT
     * @param trimestre trimestre consultato, già validato
     * @return finestra di rettifica e presenza di conteggi propri nel trimestre
     * @throws SecurityException se l'attore non è una OPT
     */
    @Transactional(readOnly = true)
    public DisponibilitaConteggi disponibilita(IdentitaAutenticata attore, Trimestre trimestre) {
        RegoleAccessoConteggi.verificaRegistrazione(attore);
        Objects.requireNonNull(trimestre, "trimestre");
        boolean conInvii = conteggi.existsByOptIdAndAnnoAndTrimestre(attore.accountId(), trimestre.anno(),
                trimestre.numero());
        return new DisponibilitaConteggi(trimestre,
                DisponibilitaRettifica.di(configurazione.unica().finestra(), orologio.instant()), conInvii);
    }
}
