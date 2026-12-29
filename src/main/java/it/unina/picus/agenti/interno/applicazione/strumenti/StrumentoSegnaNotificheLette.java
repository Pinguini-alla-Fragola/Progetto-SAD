package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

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
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * L'account segna come lette le notifiche arrivate fino alla preparazione: quelle arrivate dopo, che l'assistente non
 * ha potuto riassumere, restano da leggere.
 */
@Component
class StrumentoSegnaNotificheLette extends StrumentoDiAzione {

    private static final String FINO = "fino";

    private final LettureComunicazioniApi letture;
    private final AzioniComunicazioniApi azioni;

    StrumentoSegnaNotificheLette(LettureComunicazioniApi letture, AzioniComunicazioniApi azioni,
            PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        super(TipoAzione.SEGNA_NOTIFICHE_LETTE, "Segnare le notifiche come lette",
                "Segna subito come lette tutte le notifiche non lette arrivate fino a ora, per esempio dopo averle "
                        + "riassunte all'utente con notifiche. Quelle che arrivano dopo restano da leggere.",
                SchemaArgomenti.oggetto(), EnumSet.allOf(RuoloUtente.class), preparazione, riferimenti);
        this.letture = letture;
        this.azioni = azioni;
    }

    @Override
    Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        long nonLette = letture.notificheNonLette(chiamata.identita());
        if (nonLette == 0) {
            throw new StrumentoNonEseguibileException("Non ci sono notifiche da leggere.", 409);
        }
        return new Preparazione(Map.of(FINO, adesso().toString()), nonLette == 1
                ? "Segnare come letta l'unica notifica non letta."
                : "Segnare come lette le " + nonLette + " notifiche non lette arrivate fino a ora.");
    }

    @Override
    public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
        return new DescrizioneAzione("Segnare le notifiche come lette?", List.of(
                new Dato("Notifiche arrivate fino a", dataOra(Instant.parse(azione.parametro(FINO)))),
                new Dato("Non lette adesso", String.valueOf(letture.notificheNonLette(attore)))),
                null, null, List.of(), "Le notifiche arrivate dopo la preparazione restano da leggere.");
    }

    @Override
    public Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        int segnate = azioni.segnaNotificheLette(attore, Instant.parse(azione.parametro(FINO)));
        if (segnate == 0) {
            return Esito.eseguita("Nessuna notifica da segnare: erano già lette.");
        }
        return Esito.eseguita(segnate == 1 ? "1 notifica segnata come letta." : segnate + " notifiche segnate come lette.");
    }
}
