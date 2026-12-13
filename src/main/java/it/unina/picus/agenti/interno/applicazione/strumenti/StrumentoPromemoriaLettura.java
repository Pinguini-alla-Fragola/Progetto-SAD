package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.AzioneRespintaException;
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

/** Il Banco ricorda una comunicazione a chi non ne ha ancora confermato la lettura. */
@Component
class StrumentoPromemoriaLettura extends StrumentoDiAzione {

    private static final String COMUNICAZIONE = "comunicazione";

    private final LettureComunicazioniApi letture;
    private final AzioniComunicazioniApi azioni;

    StrumentoPromemoriaLettura(LettureComunicazioniApi letture, AzioniComunicazioniApi azioni,
            PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        super(TipoAzione.PROMEMORIA_LETTURA, "Promemoria di lettura",
                "Prepara il promemoria di una comunicazione inviata dal Banco a tutti i destinatari che non ne hanno "
                        + "ancora confermato la lettura, come «Promemoria a chi non ha letto». Chi ha già ricevuto un "
                        + "promemoria della stessa comunicazione nelle ultime 24 ore non ne riceve un altro.",
                SchemaArgomenti.oggetto().identificativo(COMUNICAZIONE, "Identificativo della comunicazione inviata.",
                        true),
                Set.of(RuoloUtente.BANCO), preparazione, riferimenti);
        this.letture = letture;
        this.azioni = azioni;
    }

    @Override
    Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo(COMUNICAZIONE);
        SintesiComunicazione comunicazione = letture.consulta(chiamata.identita(), id);
        int confermate = comunicazione.confermate() == null ? 0 : comunicazione.confermate();
        int mancanti = comunicazione.destinatari() - confermate;
        if (mancanti <= 0) {
            throw new StrumentoNonEseguibileException(
                    "Tutti i destinatari hanno già confermato la lettura: il promemoria non serve.", 409);
        }
        return new Preparazione(Map.of(COMUNICAZIONE, id.toString()), "Promemoria della comunicazione inviata il "
                + dataOra(comunicazione.inviataIl()) + " per chi deve ancora confermare la lettura. " + mancanti + " su "
                + comunicazione.destinatari() + " destinatari.");
    }

    @Override
    public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
        UUID id = id(azione, COMUNICAZIONE);
        SintesiComunicazione comunicazione = letture.consulta(attore, id);
        int confermate = comunicazione.confermate() == null ? 0 : comunicazione.confermate();
        return new DescrizioneAzione("Mandare il promemoria di lettura?", List.of(
                new Dato("Comunicazione", comunicazione.titolo()),
                new Dato("Inviata il", dataOra(comunicazione.inviataIl())),
                new Dato("Hanno confermato la lettura", confermate + " su " + comunicazione.destinatari())),
                "/comunicazioni/" + id, "Apri la comunicazione", List.of(),
                "Chi non ha confermato ritrova la comunicazione da leggere. Chi ha già ricevuto un promemoria nelle "
                        + "ultime 24 ore non ne riceve un altro.");
    }

    @Override
    public Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        UUID comunicazione = id(azione, COMUNICAZIONE);
        int ricordati;
        try {
            ricordati = azioni.ricordaLettura(attore, comunicazione);
        } catch (NoSuchElementException e) {
            throw new AzioneRespintaException(404, "Promemoria non inviato. La comunicazione non esiste più.");
        } catch (IllegalStateException e) {
            throw new AzioneRespintaException(409, "Nessun promemoria inviato: chi non ha confermato ne ha già "
                    + "ricevuto uno nelle ultime 24 ore.");
        }
        if (ricordati == 0) {
            return Esito.eseguita("Nessun promemoria inviato: tutti avevano già confermato la lettura.");
        }
        return Esito.eseguita(ricordati == 1 ? "Promemoria inviato a 1 destinatario." : "Promemoria inviato a " + ricordati
                + " destinatari.");
    }
}
