package it.unina.picus.comunicazioni.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.interno.applicazione.LetturaComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.LetturaComunicazioni.Lettura;
import it.unina.picus.comunicazioni.interno.applicazione.LetturaComunicazioni.RichiestaLettura;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoLettura.RigaLettura;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Lettura delle comunicazioni per il riquadro della Panoramica del Banco: conferme di lettura e aperture dal pulsante
 * delle email, comunicazione per comunicazione, con ricerca, filtri e ordine su tutto lo storico.
 */
@RestController
class LetturaComunicazioniController {

    static final String PERCORSO = "/api/comunicazioni/riepilogo-lettura";

    private final LetturaComunicazioni lettura;

    LetturaComunicazioniController(LetturaComunicazioni lettura) {
        this.lettura = lettura;
    }

    @GetMapping(value = PERCORSO, produces = MediaType.APPLICATION_JSON_VALUE)
    LetturaJson leggi(IdentitaAutenticata attore, @RequestParam(required = false) String testo,
            @RequestParam(required = false) String mese, @RequestParam(required = false) String destinatari,
            @RequestParam(required = false) String genere, @RequestParam(required = false) String ordine,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        return LetturaJson.da(lettura.leggi(attore,
                new RichiestaLettura(testo, mese, destinatari, genere, ordine, pagina, dimensione)));
    }

    /**
     * Una pagina della lettura.
     *
     * @param elementi comunicazioni della pagina
     * @param pagina numero della pagina, da zero
     * @param dimensione righe per pagina
     * @param totale comunicazioni che rispettano ricerca e filtri
     * @param perGenere comunicazioni e promemoria che rispettano gli altri filtri, per i numeri del filtro per tipo
     * @param mesi mesi con almeno una comunicazione, per esempio {@code 2026-12}, dal più recente
     */
    record LetturaJson(List<RigaJson> elementi, int pagina, int dimensione, long totale, PerGenereJson perGenere,
            List<String> mesi) {

        static LetturaJson da(Lettura lettura) {
            var righe = lettura.righe();
            return new LetturaJson(righe.elementi().stream().map(RigaJson::da).toList(), righe.pagina(),
                    righe.dimensione(), righe.totale(),
                    new PerGenereJson(lettura.perGenere().comunicazioni(), lettura.perGenere().promemoria()),
                    lettura.mesi().stream().map(Object::toString).toList());
        }
    }

    /**
     * Una comunicazione con i suoi totali.
     *
     * @param id comunicazione
     * @param titolo oggetto, se indicato
     * @param genere {@code COMUNICAZIONE} o {@code PROMEMORIA}
     * @param inviataIl istante dell'invio
     * @param destinatariTipo tipo di destinatari
     * @param destinatari account destinatari
     * @param confermate destinatari che hanno confermato la lettura
     * @param emailConsegnate avvisi email accettati dal server di posta
     * @param emailAperte destinatari che l'hanno aperta dal pulsante dell'email, una volta ciascuno
     */
    record RigaJson(UUID id, String titolo, String genere, Instant inviataIl, String destinatariTipo, int destinatari,
            int confermate, int emailConsegnate, int emailAperte) {

        static RigaJson da(RigaLettura riga) {
            return new RigaJson(riga.id(), riga.titolo(), riga.genere().name(), riga.inviataIl(),
                    riga.destinatari().name(), riga.persone(), riga.confermate(), riga.emailConsegnate(),
                    riga.emailAperte());
        }
    }

    /**
     * Comunicazioni per genere.
     *
     * @param comunicazioni comunicazioni
     * @param promemoria promemoria
     */
    record PerGenereJson(long comunicazioni, long promemoria) {}
}
