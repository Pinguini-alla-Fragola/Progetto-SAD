package it.unina.picus.monitoraggio.web;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.monitoraggio.api.ConteggiOptApi;
import it.unina.picus.monitoraggio.api.ConteggiOptApi.CategoriaVoce;
import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt.ConteggioEsatto;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt.RiepilogoEsatto;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt.TotaleEsatto;
import it.unina.picus.monitoraggio.interno.applicazione.RettificheConteggiOptService;
import it.unina.picus.monitoraggio.interno.applicazione.RettificheConteggiOptService.DisponibilitaConteggi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Endpoint backend per registrazione e consultazione dei conteggi trimestrali delle OPT. */
@RestController
@RequestMapping(value = "/api/monitoraggio", produces = MediaType.APPLICATION_JSON_VALUE)
class ConteggiOptController {

    private static final BigInteger MASSIMO_INTERO_SICURO_JS =
            BigInteger.valueOf(LettoreConteggio.MASSIMO_INTERO_SICURO_JS);

    private final ConteggiOptApi monitoraggio;
    private final ConsultazioneConteggiOpt consultazione;
    private final RettificheConteggiOptService rettifiche;

    ConteggiOptController(ConteggiOptApi monitoraggio, ConsultazioneConteggiOpt consultazione,
            RettificheConteggiOptService rettifiche) {
        this.monitoraggio = monitoraggio;
        this.consultazione = consultazione;
        this.rettifiche = rettifiche;
    }

    /**
     * Con anno e trimestre restituisce le categorie ammesse in quel trimestre. Senza periodo restituisce le voci della
     * versione provvisoria {@code v0.1}, anche dopo che il Banco ha pubblicato altre versioni.
     */
    @GetMapping("/categorie")
    List<CategoriaVoce> categorieAttive(
            @RequestParam(required = false) Integer anno,
            @RequestParam(required = false) Integer trimestre) {
        if ((anno == null) != (trimestre == null)) {
            throw new DatiConteggiNonValidiException("Indica sia l'anno sia il trimestre.",
                    anno == null ? Map.of("anno", "Indica l'anno.") : Map.of("trimestre", "Indica il trimestre."));
        }
        return anno == null
                ? monitoraggio.elencoCategorieAttive()
                : monitoraggio.elencoCategoriePerTrimestre(PeriodoRendicontazione.leggi(anno, trimestre));
    }

    @PostMapping(value = "/conteggi-opt", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> registraConteggi(@RequestBody RegistrazioneConteggiJson corpo, IdentitaAutenticata attore) {
        var richiesta = corpo.richiesta();
        monitoraggio.registraConteggiOpt(attore, richiesta.trimestre(), richiesta.voci());
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    /** Consulta il trimestre iniziale o l'intervallo inclusivo quando sono indicati entrambi i campi finali. */
    @GetMapping("/conteggi-opt")
    List<ConteggioJson> consultaConteggi(
            @RequestParam(required = false) UUID optId,
            @RequestParam int anno,
            @RequestParam int trimestre,
            @RequestParam(required = false) Integer annoFine,
            @RequestParam(required = false) Integer trimestreFine,
            IdentitaAutenticata attore) {
        Intervallo periodo = Intervallo.leggi(anno, trimestre, annoFine, trimestreFine);
        return consultazione.consultaConteggiEsatti(attore, optId, periodo.da(), periodo.a()).stream()
                .map(ConteggioJson::da)
                .toList();
    }

    /**
     * Vista del Banco: conteggi di tutte le OPT e totali per misura e voce, ricavati dalla stessa lettura così
     * dettaglio e totali non divergono. Le righe hanno il formato di {@code GET /conteggi-opt}; il browser mostra i
     * totali senza ricalcolarli.
     */
    @GetMapping("/conteggi-opt/riepilogo")
    RiepilogoJson riepilogoConteggi(
            @RequestParam int anno,
            @RequestParam int trimestre,
            @RequestParam(required = false) Integer annoFine,
            @RequestParam(required = false) Integer trimestreFine,
            IdentitaAutenticata attore) {
        Intervallo periodo = Intervallo.leggi(anno, trimestre, annoFine, trimestreFine);
        return RiepilogoJson.da(consultazione.consultaRiepilogoEsatto(attore, periodo.da(), periodo.a()));
    }

    /**
     * Dice alla OPT se può correggere ora i conteggi già inviati per il trimestre e fino a quando. La correzione vera
     * passa da {@code POST /conteggi-opt}, che applica le stesse regole al momento del salvataggio.
     */
    @GetMapping("/conteggi-opt/rettifica")
    DisponibilitaConteggiJson disponibilitaRettifica(
            @RequestParam(required = false) Integer anno,
            @RequestParam(required = false) Integer trimestre,
            IdentitaAutenticata attore) {
        return DisponibilitaConteggiJson.da(
                rettifiche.disponibilita(attore, PeriodoRendicontazione.leggi(anno, trimestre)));
    }

    /**
     * Correzione dei conteggi di un trimestre.
     *
     * @param trimestre trimestre consultato
     * @param finestra finestra di rettifica dei conteggi
     * @param conInvii se la OPT ha già inviato conteggi per il trimestre
     * @param ammessa se la OPT può correggerli ora
     */
    record DisponibilitaConteggiJson(Trimestre trimestre, DisponibilitaRettificaJson finestra, boolean conInvii,
            boolean ammessa) {

        static DisponibilitaConteggiJson da(DisponibilitaConteggi disponibilita) {
            return new DisponibilitaConteggiJson(disponibilita.trimestre(),
                    DisponibilitaRettificaJson.da(disponibilita.finestra()), disponibilita.conInvii(),
                    disponibilita.ammessa());
        }
    }

    /** Trimestre iniziale e finale inclusi; senza i campi finali l'intervallo è il solo trimestre iniziale. */
    private record Intervallo(Trimestre da, Trimestre a) {

        static Intervallo leggi(int anno, int trimestre, Integer annoFine, Integer trimestreFine) {
            if ((annoFine == null) != (trimestreFine == null)) {
                throw new DatiConteggiNonValidiException("Indica sia l'anno sia il trimestre finale.",
                        annoFine == null ? Map.of("annoFine", "Indica l'anno finale.")
                                : Map.of("trimestreFine", "Indica il trimestre finale."));
            }
            Trimestre da = PeriodoRendicontazione.leggi(anno, trimestre);
            Trimestre a = annoFine == null ? da
                    : PeriodoRendicontazione.leggi(annoFine, trimestreFine, "annoFine", "trimestreFine");
            return new Intervallo(da, a);
        }
    }

    record ConteggioJson(UUID optId, VoceJson conteggio) {
        private static ConteggioJson da(ConteggioEsatto risultato) {
            return new ConteggioJson(risultato.optId(),
                    new VoceJson(risultato.misuraId(), risultato.voce(), valoreJson(risultato.valore())));
        }
    }

    record VoceJson(long misuraId, String voce, Object valore) {
        private static VoceJson da(TotaleEsatto totale) {
            return new VoceJson(totale.misuraId(), totale.voce(), valoreJson(totale.valore()));
        }
    }

    record RiepilogoJson(List<ConteggioJson> righe, List<VoceJson> totali) {
        private static RiepilogoJson da(RiepilogoEsatto riepilogo) {
            return new RiepilogoJson(riepilogo.righe().stream().map(ConteggioJson::da).toList(),
                    riepilogo.totali().stream().map(VoceJson::da).toList());
        }
    }

    /** Mantiene i numeri JSON esatti in JavaScript e trasmette i totali più grandi come testo decimale. */
    private static Object valoreJson(BigInteger valore) {
        return valore.compareTo(MASSIMO_INTERO_SICURO_JS) > 0 ? valore.toString() : valore.longValueExact();
    }
}
