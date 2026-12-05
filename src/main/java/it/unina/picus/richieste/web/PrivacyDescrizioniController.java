package it.unina.picus.richieste.web;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.interno.applicazione.ServizioPrivacyDescrizioni;
import it.unina.picus.richieste.interno.applicazione.ServizioPrivacyDescrizioni.StatoPrivacy;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Privacy delle descrizioni delle richieste (#257): il Banco legge e cambia l'impostazione dell'oscuramento, la OPT
 * chiede prima di compilare il modulo se può scrivere una descrizione.
 */
@RestController
@RequestMapping(value = "/api/richieste", produces = MediaType.APPLICATION_JSON_VALUE)
class PrivacyDescrizioniController {
    private final ServizioPrivacyDescrizioni privacy;

    PrivacyDescrizioniController(ServizioPrivacyDescrizioni privacy) {
        this.privacy = privacy;
    }

    @GetMapping("/privacy")
    PrivacyJson leggi(IdentitaAutenticata attore) {
        return PrivacyJson.da(privacy.leggi(attore));
    }

    @PutMapping(value = "/privacy", consumes = MediaType.APPLICATION_JSON_VALUE)
    PrivacyJson aggiorna(@RequestBody ModificaPrivacyJson corpo, IdentitaAutenticata attore) {
        if (corpo.oscuramentoAttivo() == null) {
            throw new DatiRichiestaNonValidiException(Map.of("oscuramentoAttivo", ModificaPrivacyJson.BOOLEANO));
        }
        if (corpo.versioneRecord() == null || corpo.versioneRecord() < 0) {
            throw new DatiRichiestaNonValidiException(Map.of("versioneRecord", ModificaPrivacyJson.REVISIONE));
        }
        privacy.aggiorna(attore, corpo.oscuramentoAttivo(), corpo.versioneRecord());
        return PrivacyJson.da(privacy.leggi(attore));
    }

    @GetMapping("/modulo")
    ModuloJson modulo(IdentitaAutenticata attore) {
        return new ModuloJson(privacy.descrizioneCompilabile(attore));
    }

    /**
     * Modifica dell'impostazione. La revisione è un intero: un numero con decimali o un testo danno 400.
     *
     * @param oscuramentoAttivo {@code true} per sostituire i dati personali delle descrizioni nuove
     * @param versioneRecord revisione letta, che il Banco modifica
     */
    @JsonRigoroso(campo = "privacy", messaggio = "Usa solo i campi oscuramentoAttivo e versioneRecord.")
    record ModificaPrivacyJson(@FormatoJson(ModificaPrivacyJson.BOOLEANO) Boolean oscuramentoAttivo,
            @FormatoJson(ModificaPrivacyJson.REVISIONE) Long versioneRecord) {

        static final String BOOLEANO = "Indica se l'oscuramento è attivo.";
        static final String REVISIONE = "Indica la revisione letta, come intero non negativo.";
    }

    /**
     * Impostazione per il Banco.
     *
     * @param oscuramentoAttivo {@code true} se i dati personali delle descrizioni nuove sono sostituiti da segnaposto
     * @param servizioDisponibile {@code true} se il servizio di oscuramento risponde adesso
     * @param versioneRecord revisione da indicare per modificare l'impostazione
     * @param aggiornataIl istante dell'ultima modifica, {@code null} se vale quella iniziale
     */
    record PrivacyJson(boolean oscuramentoAttivo, boolean servizioDisponibile, long versioneRecord,
            Instant aggiornataIl) {

        static PrivacyJson da(StatoPrivacy stato) {
            var impostazioni = stato.impostazioni();
            return new PrivacyJson(impostazioni.oscuramentoAttivo(), stato.servizioDisponibile(),
                    impostazioni.versioneRecord(), impostazioni.aggiornataIl());
        }
    }

    /**
     * Stato del modulo di invio per la OPT.
     *
     * @param descrizioneCompilabile {@code false} se l'oscuramento è attivo e il servizio non è disponibile: il campo
     *                               resta chiuso e la richiesta si invia senza descrizione
     */
    record ModuloJson(boolean descrizioneCompilabile) {
    }
}
