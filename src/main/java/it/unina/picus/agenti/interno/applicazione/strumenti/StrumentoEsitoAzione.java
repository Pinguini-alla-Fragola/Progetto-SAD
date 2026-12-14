package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.utenze.api.RuoloUtente;

/** Com'è andata un'azione preparata dallo stesso assistente: ancora da confermare, eseguita, annullata o scaduta. */
@Component
class StrumentoEsitoAzione implements StrumentoAssistente {

    private static final String AZIONE = "azione";

    private final Map<String, Object> schema = SchemaArgomenti.oggetto()
            .identificativo(AZIONE, "Identificativo restituito dallo strumento che ha preparato l'azione.", true)
            .mappa();
    private final PreparazioneAzioni preparazione;
    private final Riferimenti riferimenti;

    StrumentoEsitoAzione(PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        this.preparazione = preparazione;
        this.riferimenti = riferimenti;
    }

    @Override
    public String nome() {
        return "esito_azione";
    }

    @Override
    public String titolo() {
        return "Esito di un'azione";
    }

    @Override
    public String descrizione() {
        return "Dice com'è andata un'azione che hai preparato: DA_CONFERMARE (con il link di conferma), IN_CORSO, "
                + "ESEGUITA, NON_RIUSCITA, ANNULLATA dall'utente o SCADUTA senza conferma. Vale solo per le azioni "
                + "preparate in questo collegamento.";
    }

    @Override
    public Map<String, Object> schemaArgomenti() {
        return schema;
    }

    @Override
    public Ambito ambito() {
        return Ambito.AZIONI;
    }

    @Override
    public Set<RuoloUtente> ruoli() {
        return EnumSet.allOf(RuoloUtente.class);
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        AzionePreparata azione = preparazione.propria(chiamata, argomenti.identificativo(AZIONE));
        StatoAzione stato = azione.statoIl(preparazione.adesso());
        boolean daConfermare = stato == StatoAzione.IN_ATTESA;
        return new EsitoAzione(azione.id(), azione.tipo().strumento(), daConfermare ? "DA_CONFERMARE" : stato.name(),
                stato.etichetta(), azione.esito(), Riferimenti.roma(azione.creataIl()),
                Riferimenti.roma(azione.scadeIl()), Riferimenti.roma(azione.esitoIl()),
                daConfermare ? riferimenti.pagina(StrumentoDiAzione.PAGINA_CONFERMA + azione.id()) : null);
    }

    /**
     * @param azione identificativo
     * @param strumento strumento che l'ha preparata
     * @param stato {@code DA_CONFERMARE}, {@code IN_CORSO}, {@code ESEGUITA}, {@code NON_RIUSCITA},
     *              {@code ANNULLATA} o {@code SCADUTA}
     * @param etichetta stato in parole, come lo vede l'utente
     * @param esito frase dell'esito, se c'è
     * @param preparataIl quando è stata preparata, a Roma
     * @param scadeIl entro quando si conferma, a Roma
     * @param esitoIl quando è stata eseguita, annullata o respinta, a Roma
     * @param conferma pagina di conferma, solo finché è da confermare
     */
    record EsitoAzione(UUID azione, String strumento, String stato, String etichetta, String esito,
            OffsetDateTime preparataIl, OffsetDateTime scadeIl, OffsetDateTime esitoIl, String conferma) {
    }
}
