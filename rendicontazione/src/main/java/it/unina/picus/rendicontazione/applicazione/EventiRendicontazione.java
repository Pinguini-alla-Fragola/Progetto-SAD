package it.unina.picus.rendicontazione.applicazione;

import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.rendicontazione.dominio.Completezza;
import it.unina.picus.rendicontazione.dominio.Completezza.Passaggio;
import it.unina.picus.rendicontazione.dominio.SchedaSintesi;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.infrastruttura.Outbox;

/**
 * Eventi che il servizio pubblica per PICUS, scritti nell'outbox nella stessa transazione del comando: se il comando
 * non si conferma, l'evento non parte. PICUS li usa per i segnali delle pagine aperte e per gli avvisi del Banco.
 */
@Component
public class EventiRendicontazione {

    /** Tipo dell'evento di primo invio di una scheda. */
    public static final String SCHEDA_INVIATA = "SchedaInviata";
    /** Tipo dell'evento di rettifica di una scheda. */
    public static final String SCHEDA_RETTIFICATA = "SchedaRettificata";
    /** Tipo dell'evento di cambio delle regole delle rettifiche. */
    public static final String REGOLE_RETTIFICA_CAMBIATE = "RegoleRettificaCambiate";
    /** Tipo dell'evento di cambio dell'elenco delle figure professionali. */
    public static final String FIGURE_PROFESSIONALI_CAMBIATE = "FigureProfessionaliCambiate";
    /** Tipo dell'evento di trimestre completo. */
    public static final String TRIMESTRE_COMPLETATO = "TrimestreCompletato";
    /** Tipo dell'evento di trimestre completo che torna ad avere schede da ricevere. */
    public static final String TRIMESTRE_RIAPERTO = "TrimestreRiaperto";

    private final Outbox outbox;

    EventiRendicontazione(Outbox outbox) {
        this.outbox = outbox;
    }

    /** Primo invio di una scheda: il Banco e l'autore rileggono le pagine aperte. */
    @Transactional(propagation = Propagation.MANDATORY)
    void schedaInviata(SchedaSintesi scheda) {
        outbox.scrivi(SCHEDA_INVIATA, scheda.id().toString(), new SchedaInviata(scheda.id(), scheda.autoreId(),
                scheda.tipo(), scheda.trimestre().anno(), scheda.trimestre().numero()));
    }

    /** Rettifica accettata di una scheda, con la versione ora in vigore. */
    @Transactional(propagation = Propagation.MANDATORY)
    void schedaRettificata(SchedaSintesi scheda) {
        outbox.scrivi(SCHEDA_RETTIFICATA, scheda.id().toString(), new SchedaRettificata(scheda.id(),
                scheda.autoreId(), scheda.tipo(), scheda.trimestre().anno(), scheda.trimestre().numero(),
                scheda.versione().numero()));
    }

    /** Regole delle rettifiche cambiate per un tipo di scheda. */
    @Transactional(propagation = Propagation.MANDATORY)
    void regoleCambiate(TipoScheda tipo) {
        outbox.scrivi(REGOLE_RETTIFICA_CAMBIATE, tipo.name(), new RegoleRettificaCambiate(tipo));
    }

    /** Elenco delle figure professionali salvato dal Banco, con la nuova revisione. */
    @Transactional(propagation = Propagation.MANDATORY)
    void figureCambiate(long revisione) {
        outbox.scrivi(FIGURE_PROFESSIONALI_CAMBIATE, "figure-professionali",
                new FigureProfessionaliCambiate(revisione));
    }

    /** Passaggio confermato di un trimestre fra completo e incompleto. */
    @Transactional(propagation = Propagation.MANDATORY)
    void trimestre(Passaggio passaggio, Completezza completezza) {
        var dati = new PassaggioTrimestre(completezza.trimestre().anno(), completezza.trimestre().numero(),
                completezza.attesi(), completezza.ricevuti(), completezza.progressivo());
        String chiave = completezza.trimestre().anno() + "-T" + completezza.trimestre().numero();
        outbox.scrivi(passaggio == Passaggio.COMPLETATO ? TRIMESTRE_COMPLETATO : TRIMESTRE_RIAPERTO, chiave, dati);
    }

    /**
     * Dati di {@value #SCHEDA_INVIATA}.
     *
     * @param schedaId scheda inviata
     * @param autoreId account che l'ha inviata
     * @param tipo scheda di un operatore o di una OPT
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre
     */
    public record SchedaInviata(UUID schedaId, UUID autoreId, TipoScheda tipo, int anno, int trimestre) {}

    /**
     * Dati di {@value #SCHEDA_RETTIFICATA}.
     *
     * @param schedaId scheda rettificata
     * @param autoreId titolare della scheda
     * @param tipo scheda di un operatore o di una OPT
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre
     * @param versione versione in vigore dopo la rettifica
     */
    public record SchedaRettificata(UUID schedaId, UUID autoreId, TipoScheda tipo, int anno, int trimestre,
            int versione) {}

    /**
     * Dati di {@value #REGOLE_RETTIFICA_CAMBIATE}.
     *
     * @param tipo schede a cui valgono le regole cambiate
     */
    public record RegoleRettificaCambiate(TipoScheda tipo) {}

    /**
     * Dati di {@value #FIGURE_PROFESSIONALI_CAMBIATE}.
     *
     * @param revisione revisione dell'elenco dopo il salvataggio
     */
    public record FigureProfessionaliCambiate(long revisione) {}

    /**
     * Dati di {@value #TRIMESTRE_COMPLETATO} e {@value #TRIMESTRE_RIAPERTO}.
     *
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre
     * @param attesi schede attese
     * @param ricevuti schede ricevute
     * @param progressivo passaggi confermati del trimestre: chi riceve scarta un valore già superato
     */
    public record PassaggioTrimestre(int anno, int trimestre, int attesi, int ricevuti, int progressivo) {}
}
