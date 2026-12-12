package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Instant;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.FinestreRettifica;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Regole con cui il Banco apre e chiude le rettifiche, una finestra per le schede degli operatori e una per quelle
 * delle OPT. Chiudere una finestra non tocca le schede già rettificate.
 */
@Service
public class RegoleRettificheService {

    /** Messaggio per una revisione negativa, anche quando il campo non è un numero. */
    public static final String REVISIONE_NON_NEGATIVA = "Indica una revisione non negativa.";

    private final FinestreRettifica finestre;
    private final SegnaliMonitoraggio segnali;

    RegoleRettificheService(FinestreRettifica finestre, SegnaliMonitoraggio segnali) {
        this.finestre = finestre;
        this.segnali = segnali;
    }

    /**
     * @param attore identità verificata del Banco
     * @param tipo schede a cui valgono le regole
     * @return regole in vigore con la loro revisione
     * @throws SecurityException se l'attore non è il Banco
     */
    @Transactional(readOnly = true)
    public StatoRegoleRettifica leggi(IdentitaAutenticata attore, TipoScheda tipo) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        return StatoRegoleRettifica.di(finestre.regole(tipo));
    }

    /**
     * Salva le regole soltanto se la revisione attesa è quella registrata.
     *
     * @param attore identità verificata del Banco
     * @param tipo schede a cui valgono le regole
     * @param abilitate rettifiche ammesse
     * @param scadenza ultimo istante ammesso; {@code null} se non c'è
     * @param versioneAttesa revisione letta dal client
     * @return regole salvate con la nuova revisione
     * @throws SecurityException se l'attore non è il Banco
     * @throws it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException se la revisione manca o le
     *         regole sono cambiate dopo la lettura
     */
    @Transactional
    public StatoRegoleRettifica aggiorna(IdentitaAutenticata attore, TipoScheda tipo, boolean abilitate,
            Instant scadenza, Long versioneAttesa) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        long attesa = revisioneAttesa(versioneAttesa);
        StatoRegoleRettifica stato =
                StatoRegoleRettifica.di(finestre.aggiorna(tipo, attesa, new FinestraCorrezioni(abilitate, scadenza)));
        segnali.regole(tipo);
        return stato;
    }

    /**
     * Una richiesta senza revisione viene da una pagina aperta prima che la revisione diventasse obbligatoria: non è
     * un dato da correggere ma una vista da ricaricare, quindi la risposta è un conflitto. Così chi ha letto valori
     * nel frattempo cambiati da un altro utente non li sovrascrive in silenzio.
     */
    private static long revisioneAttesa(Long attesa) {
        if (attesa == null) {
            throw new ConflittoMonitoraggioException(
                    "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.");
        }
        if (attesa < 0) {
            throw new DatiSchedaNonValidiException("Revisione delle regole non valida.",
                    Map.of("versioneRecord", REVISIONE_NON_NEGATIVA));
        }
        return attesa;
    }
}
