package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.List;
import java.util.Map;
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
import it.unina.picus.comunicazioni.api.AzioniComunicazioniApi;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi.SintesiComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Una OPT o un operatore confermano la lettura di una comunicazione del Banco, come con «Confermo la lettura». */
@Component
class StrumentoConfermaLettura extends StrumentoDiAzione {

    private static final String COMUNICAZIONE = "comunicazione";

    private final LettureComunicazioniApi letture;
    private final AzioniComunicazioniApi azioni;

    StrumentoConfermaLettura(LettureComunicazioniApi letture, AzioniComunicazioniApi azioni,
            PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        super(TipoAzione.CONFERMA_LETTURA, "Confermare la lettura di una comunicazione",
                "Prepara la conferma di lettura di una comunicazione ricevuta dal Banco, come il pulsante «Confermo "
                        + "la lettura». Va proposta solo se l'utente dice di averla letta: il Banco vede la conferma.",
                SchemaArgomenti.oggetto().identificativo(COMUNICAZIONE, "Identificativo della comunicazione ricevuta.",
                        true),
                Set.of(RuoloUtente.OPT, RuoloUtente.OPERATORE), preparazione, riferimenti);
        this.letture = letture;
        this.azioni = azioni;
    }

    @Override
    Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo(COMUNICAZIONE);
        SintesiComunicazione comunicazione = letture.consulta(chiamata.identita(), id);
        if (comunicazione.confermataIl() != null) {
            throw new StrumentoNonEseguibileException("La lettura di questa comunicazione è già confermata.", 409);
        }
        return new Preparazione(Map.of(COMUNICAZIONE, id.toString()),
                "Conferma di lettura della comunicazione inviata il " + dataOra(comunicazione.inviataIl()) + ".");
    }

    @Override
    public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
        UUID id = id(azione, COMUNICAZIONE);
        SintesiComunicazione comunicazione = letture.consulta(attore, id);
        return new DescrizioneAzione("Confermare la lettura?", List.of(
                new Dato("Comunicazione", comunicazione.titolo()),
                new Dato("Inviata il", dataOra(comunicazione.inviataIl())),
                new Dato("Allegati", comunicazione.allegati() == 0 ? "Nessuno"
                        : String.valueOf(comunicazione.allegati()))),
                "/comunicazioni/" + id, "Leggi la comunicazione", List.of(),
                "Conferma solo se l'hai letta: il Banco vede la conferma.");
    }

    @Override
    public Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        azioni.confermaLettura(attore, id(azione, COMUNICAZIONE));
        return Esito.eseguita("Lettura confermata.");
    }
}
