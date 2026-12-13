package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoNonEseguibileException;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.richieste.api.ConsultazioneContattiApi;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.richieste.api.RispostaContattiApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Una OPT o un operatore rispondono a una richiesta di disponibilità del Banco. */
@Component
class StrumentoRispondiDisponibilita extends StrumentoDiAzione {

    private static final String CONTATTO = "contatto";
    private static final String RISPOSTA = "risposta";
    private static final String DISPONIBILE = "DISPONIBILE";
    private static final String NON_DISPONIBILE = "NON_DISPONIBILE";

    private final ConsultazioneContattiApi contatti;
    private final RispostaContattiApi risposte;
    private final Riferimenti riferimenti;

    StrumentoRispondiDisponibilita(ConsultazioneContattiApi contatti, RispostaContattiApi risposte,
            PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        super(TipoAzione.RISPONDI_DISPONIBILITA, "Rispondere a una richiesta di disponibilità",
                "Prepara la risposta a una richiesta di disponibilità ricevuta dal Banco (vedi "
                        + "richieste_disponibilita): DISPONIBILE se l'account può occuparsi della misura, "
                        + "NON_DISPONIBILE se non può.",
                SchemaArgomenti.oggetto()
                        .identificativo(CONTATTO, "Identificativo della richiesta di disponibilità (contatto).", true)
                        .scelta(RISPOSTA, "Risposta da dare.", List.of(DISPONIBILE, NON_DISPONIBILE), true),
                Set.of(RuoloUtente.OPT, RuoloUtente.OPERATORE), preparazione, riferimenti);
        this.contatti = contatti;
        this.risposte = risposte;
        this.riferimenti = riferimenti;
    }

    @Override
    Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo(CONTATTO);
        String risposta = argomenti.scelta(RISPOSTA, Set.of(DISPONIBILE, NON_DISPONIBILE)).orElseThrow(
                () -> new StrumentoNonEseguibileException("Manca l'argomento " + RISPOSTA + "."));
        DettaglioContatto contatto = contatto(chiamata.identita(), id);
        if (!contatto.rispondibile()) {
            throw new StrumentoNonEseguibileException("Questa richiesta di disponibilità non aspetta più una "
                    + "risposta: l'esito è " + contatto.contatto().esito().name() + ".", 409);
        }
        String detta = DISPONIBILE.equals(risposta) ? "disponibile" : "non disponibile";
        return new Preparazione(Map.of(CONTATTO, id.toString(), RISPOSTA, risposta), "Risposta «" + detta
                + "» alla richiesta di disponibilità per «" + contatto.nomeMisura() + "» a "
                + riferimenti.comune(contatto.comuneCodice()) + ".");
    }

    @Override
    public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
        UUID id = id(azione, CONTATTO);
        boolean disponibile = DISPONIBILE.equals(azione.parametro(RISPOSTA));
        DettaglioContatto contatto = contatto(attore, id);
        return new DescrizioneAzione(disponibile ? "Dare la tua disponibilità?" : "Rispondere che non sei disponibile?",
                List.of(new Dato("Misura", contatto.nomeMisura()),
                        new Dato("Comune", riferimenti.comune(contatto.comuneCodice())),
                        new Dato("Ricevuta il", dataOra(contatto.contatto().inviatoIl())),
                        new Dato("Risposta", disponibile ? "Disponibile" : "Non disponibile")),
                "/richieste/contatti/" + id, "Apri la richiesta di disponibilità", List.of(),
                disponibile ? "Il Banco vede la tua disponibilità e può assegnarti la richiesta."
                        : "Il Banco vede che non sei disponibile e cerca un altro erogatore.");
    }

    @Override
    public Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        boolean disponibile = DISPONIBILE.equals(azione.parametro(RISPOSTA));
        if (risposte.rispondiSeNonRitirato(attore, id(azione, CONTATTO), disponibile).isEmpty()) {
            return new Esito(409, "Il Banco ha già ritirato il contatto. La risposta non è stata registrata.");
        }
        return Esito.eseguita(disponibile ? "Risposta registrata: disponibile." : "Risposta registrata: non disponibile.");
    }

    private DettaglioContatto contatto(IdentitaAutenticata attore, UUID id) {
        return contatti.consultaContatti(attore, List.of(id)).stream().findFirst()
                .orElseThrow(NoSuchElementException::new);
    }
}
