package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchede;
import it.unina.picus.monitoraggio.interno.dominio.FinestreRettifica;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.RisorsaMonitoraggioNonTrovataException;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Lettura delle schede inviate: il Banco le legge tutte, operatori e OPT soltanto le proprie. */
@Service
public class ConsultazioneSchede {

    private final ArchivioSchede archivio;
    private final FinestreRettifica finestre;
    private final Clock orologio;

    ConsultazioneSchede(ArchivioSchede archivio, FinestreRettifica finestre, Clock orologio) {
        this.archivio = archivio;
        this.finestre = finestre;
        this.orologio = orologio;
    }

    /**
     * @param attore identità verificata
     * @param schedaId scheda da leggere
     * @return la scheda in vigore
     * @throws SecurityException se l'attore non è il Banco né chi ha inviato la scheda; anche se la scheda non
     *         esiste, per non rivelarlo a chi non è il Banco
     * @throws RisorsaMonitoraggioNonTrovataException se il Banco cerca una scheda che non esiste
     */
    @Transactional(readOnly = true)
    public Scheda scheda(IdentitaAutenticata attore, UUID schedaId) {
        Optional<Scheda> trovata = archivio.cerca(schedaId);
        RegoleAccessoMonitoraggio.verificaConsultazione(attore,
                trovata.map(scheda -> scheda.sintesi().autoreId()).orElse(null));
        return trovata.orElseThrow(() -> new RisorsaMonitoraggioNonTrovataException("La scheda non esiste."));
    }

    /**
     * @param attore identità verificata di un operatore o di un'OPT
     * @param anno anno delle schede; {@code null} per tutti
     * @param pagina pagina richiesta
     * @return schede inviate dall'attore, dalla più recente
     * @throws SecurityException se l'attore non è un operatore o un'OPT
     */
    @Transactional(readOnly = true)
    public StoricoSchede mie(IdentitaAutenticata attore, Integer anno, Paginazione pagina) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        UUID autore = attore.accountId();
        return new StoricoSchede(
                Pagina.letta(archivio.perAutore(autore, anno, pagina), pagina, () -> archivio.contaPerAutore(autore, anno)),
                archivio.anniPerAutore(autore),
                DisponibilitaRettifica.di(finestre.regole(tipo).finestra(), orologio.instant()));
    }
}
