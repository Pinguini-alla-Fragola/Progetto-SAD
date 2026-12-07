package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VersioneScheda;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeOperatore;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeOperatore.SchedaBloccata;
import it.unina.picus.monitoraggio.interno.dominio.CategorieSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore;
import it.unina.picus.monitoraggio.interno.persistenza.RegoleRettificaSchedeJpa;
import it.unina.picus.monitoraggio.interno.persistenza.RegoleRettificaSchedeRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Rettifiche delle schede inviate (#414, #415): il Banco apre e chiude la finestra, l'operatore titolare corregge la
 * propria scheda finché la finestra lo ammette. La rettifica sostituisce i dati della scheda, quindi il riepilogo del
 * Banco conta una sola volta i valori in vigore.
 */
@Service
public class RettificheSchedeService {

    private final RegoleRettificaSchedeRepository regole;
    private final ArchivioSchedeOperatore archivio;
    private final CategorieSchedeRendicontabili categorie;
    private final Clock orologio;

    /**
     * @param regole regole della finestra di rettifica
     * @param archivio schede inviate
     * @param categorie configurazioni per trimestre di TM-OP-01
     * @param orologio orologio dell'applicazione
     */
    public RettificheSchedeService(RegoleRettificaSchedeRepository regole, ArchivioSchedeOperatore archivio,
            CategorieSchedeRendicontabili categorie, Clock orologio) {
        this.regole = regole;
        this.archivio = archivio;
        this.categorie = categorie;
        this.orologio = Objects.requireNonNull(orologio, "orologio");
    }

    /**
     * @param attore identità verificata del Banco
     * @return regole in vigore con la loro revisione
     * @throws SecurityException se l'attore non è il Banco
     */
    @Transactional(readOnly = true)
    public StatoRegoleRettifica leggiRegole(IdentitaAutenticata attore) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        return StatoRegoleRettifica.di(regole.unica());
    }

    /**
     * Aggiorna le regole soltanto se la revisione attesa è quella salvata. Chiudere la finestra non tocca le schede
     * già rettificate.
     *
     * @param attore identità verificata del Banco
     * @param abilitate rettifiche ammesse
     * @param scadenza ultimo istante ammesso; {@code null} se non c'è
     * @param versioneAttesa revisione letta dal client
     * @return regole salvate con la nuova revisione
     * @throws SecurityException se l'attore non è il Banco
     * @throws ConflittoMonitoraggioException se la revisione manca o le regole sono cambiate dopo la lettura
     */
    @Transactional
    public StatoRegoleRettifica aggiornaRegole(IdentitaAutenticata attore, boolean abilitate, Instant scadenza,
            Long versioneAttesa) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        long attesa = RevisioneRegole.attesa(versioneAttesa, "Revisione delle regole non valida.");
        RegoleRettificaSchedeJpa salvate = regole.bloccaInScrittura()
                .orElseThrow(RegoleRettificaSchedeRepository::assente);
        RevisioneRegole.richiediInvariata(salvate.getVersioneRecord(), attesa);
        salvate.aggiornaCorrezioni(abilitate, scadenza);
        regole.flush();
        return StatoRegoleRettifica.di(salvate);
    }

    /**
     * @param attore identità verificata dell'operatore
     * @return se le schede si possono rettificare ora e fino a quando
     * @throws SecurityException se l'attore non è un operatore
     */
    @Transactional(readOnly = true)
    public DisponibilitaRettifica disponibilita(IdentitaAutenticata attore) {
        RegoleAccessoScheda.verificaOperatore(attore);
        return DisponibilitaRettifica.di(regole.unica().finestra(), orologio.instant());
    }

    /**
     * Sostituisce i dati della scheda con quelli rettificati. Scheda e regole restano bloccate fino al commit: due
     * rettifiche della stessa scheda si susseguono e un cambio di regole concorrente vale per la rettifica che arriva
     * dopo. Un rifiuto lascia la scheda come era.
     *
     * @param attore identità verificata dell'operatore titolare
     * @param schedaId scheda da rettificare
     * @param versioneAttesa versione della scheda da cui parte la rettifica
     * @param dati dati rettificati, con le stesse regole del primo invio per il trimestre della scheda
     * @return la nuova versione in vigore
     * @throws SecurityException se l'attore non è il titolare o la scheda non esiste
     * @throws ConflittoMonitoraggioException se la finestra è chiusa o scaduta, oppure se la scheda è stata
     *         rettificata dopo la lettura del client
     * @throws DatiSchedaNonValidiException se la versione manca o i dati non rispettano il tracciato del trimestre
     */
    @Transactional
    public VersioneScheda rettifica(IdentitaAutenticata attore, UUID schedaId, Integer versioneAttesa,
            DatiSchedaOperatore dati) {
        RegoleAccessoScheda.verificaOperatore(attore);
        if (versioneAttesa == null) {
            throw new DatiSchedaNonValidiException(Map.of("versione",
                    "Indica la versione della scheda che stai rettificando"));
        }
        SchedaBloccata scheda = archivio.bloccaPerRettifica(schedaId).orElseThrow(() -> {
            RegoleAccessoScheda.verificaRettifica(attore, null);
            return new NoSuchElementException("Scheda non trovata");
        });
        RegoleAccessoScheda.verificaRettifica(attore, scheda.sintesi().operatoreId());
        Instant adesso = orologio.instant();
        regole.bloccaPerRettifica().orElseThrow(RegoleRettificaSchedeRepository::assente)
                .finestra().verifica(adesso, FinestraCorrezioni.SCHEDE);
        if (scheda.versione().numero() != versioneAttesa) {
            throw new ConflittoMonitoraggioException(
                    "La scheda è stata rettificata dopo che l'hai aperta: riaprila per vedere i dati in vigore.");
        }
        Trimestre trimestre = scheda.sintesi().trimestre();
        TracciatoSchedaOperatore.valida(trimestre, dati);
        UUID versioneCategorieId = ControlloCategorieScheda.verifica(categorie, trimestre, dati);
        return archivio.rettifica(schedaId, dati, versioneCategorieId, adesso);
    }
}
