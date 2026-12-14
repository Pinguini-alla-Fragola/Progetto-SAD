package it.unina.picus.comunicazioni.web;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.applicazione.ConsultazioneComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.LetturaComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.RisorsaComunicazioniNonTrovataException;
import it.unina.picus.comunicazioni.interno.applicazione.ServizioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.FormatoTesto;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.InfoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.TestoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.TipoAllegato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.shared.OraDiRoma;

/**
 * Pagina di una comunicazione, per il Banco che l'ha inviata e per chi l'ha ricevuta. Il permesso è quello del caso
 * d'uso di consultazione: chi non è il Banco né un destinatario riceve il diniego, senza sapere se la comunicazione
 * esiste. Testo e allegati arrivano già nella pagina, il testo come HTML sicuro ({@link TestoComunicazione});
 * conferme di lettura, destinatari e avvisi email li legge lo script. A chi l'ha ricevuta la pagina dice anche come si
 * conferma la lettura, scelto dal Banco: con il pulsante o all'apertura, che lo script chiede da solo. Una lettura già
 * confermata dice come è stata confermata.
 */
@Controller
class PaginaComunicazioneController {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", Locale.ITALIAN)
            .withZone(OraDiRoma.FUSO);
    private static final DateTimeFormatter DATA_ESTESA = DateTimeFormatter
            .ofPattern("d MMMM uuuu, HH:mm", Locale.ITALIAN).withZone(OraDiRoma.FUSO);
    private static final Map<TipoDestinatari, String> PLATEE = Map.of(
            TipoDestinatari.TUTTE_LE_OPT, "Tutte le OPT", TipoDestinatari.GRUPPO_OPT, "Gruppo di OPT",
            TipoDestinatari.TUTTI_GLI_OPERATORI, "Tutti gli operatori",
            TipoDestinatari.GRUPPO_OPERATORI, "Gruppo di operatori",
            TipoDestinatari.GRUPPO_OPT_E_OPERATORI, "OPT e operatori");
    private static final long KB = 1024;
    private static final long MB = KB * KB;

    /**
     * Allegato come lo mostra la pagina.
     *
     * @param id identificativo, per lo scaricamento
     * @param nome nome del file
     * @param dimensione dimensione leggibile, per esempio {@code 240 KB}
     * @param tipo sigla del tipo di file, per esempio {@code PDF}
     * @param immagine {@code true} per PNG e JPEG, che chi l'ha ricevuta vede in anteprima
     */
    record AllegatoPagina(UUID id, String nome, String dimensione, String tipo, boolean immagine) {}

    private final ConsultazioneComunicazioni consultazione;
    private final ServizioImpostazioneLettura lettura;
    private final LetturaComunicazioni aperture;

    PaginaComunicazioneController(ConsultazioneComunicazioni consultazione, ServizioImpostazioneLettura lettura,
            LetturaComunicazioni aperture) {
        this.consultazione = consultazione;
        this.lettura = lettura;
        this.aperture = aperture;
    }

    /**
     * Pagina della comunicazione aperta dal pulsante dell'email: conta l'apertura, la prima volta e solo per
     * l'account destinatario, poi torna all'indirizzo senza il codice, che così non resta nella cronologia.
     */
    @GetMapping(value = "/comunicazioni/{comunicazioneId}", params = PostaAvvisi.PARAMETRO_LINK)
    String dallEmail(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId,
            @RequestParam(PostaAvvisi.PARAMETRO_LINK) String codice) {
        aperture.apertaDallEmail(attore, comunicazioneId, codice);
        return "redirect:/comunicazioni/" + comunicazioneId;
    }

    @GetMapping("/comunicazioni/{comunicazioneId}")
    String pagina(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId, Model modello) {
        ComunicazioneSalvata comunicazione = consultazione.consulta(attore, comunicazioneId);
        boolean banco = attore.ruolo() == RuoloUtente.BANCO;
        boolean promemoria = comunicazione.genere() == GenereComunicazione.PROMEMORIA;
        String area = attore.ruolo().name().toLowerCase(Locale.ROOT);
        modello.addAttribute("area", area);
        modello.addAttribute("banco", banco);
        modello.addAttribute("comunicazione", comunicazione);
        modello.addAttribute("dataInvio", DATA.format(comunicazione.inviataIl()));
        modello.addAttribute("testo", TestoComunicazione.html(comunicazione.contenuto(), comunicazione.formato()));
        modello.addAttribute("formattato", comunicazione.formato() == FormatoTesto.MARKDOWN);
        modello.addAttribute("allegati",
                comunicazione.allegati().stream().map(PaginaComunicazioneController::allegato).toList());
        if (banco) {
            // Il ritorno riapre la scheda dell'elenco da cui il Banco è arrivato.
            modello.addAttribute("ritorno",
                    "/banco/dashboard?vista=" + (promemoria ? "promemoria-inviati" : "inviate") + "#comunicazioni");
            modello.addAttribute("etichettaRitorno", promemoria ? "Promemoria inviati" : "Comunicazioni inviate");
            modello.addAttribute("sezione", promemoria ? "Promemoria inviato" : "Comunicazione inviata");
            modello.addAttribute("platea", platea(comunicazione));
        } else {
            modello.addAttribute("ritorno", "/" + area + "/dashboard#comunicazioni");
            modello.addAttribute("etichettaRitorno", "Comunicazioni");
            modello.addAttribute("sezione", promemoria ? "Promemoria dal Banco" : "Comunicazione dal Banco");
            modello.addAttribute("promemoria", promemoria);
            modello.addAttribute("perTe", perTe(comunicazione.tipo(), comunicazione.destinatari()));
            Instant confermataIl = comunicazione.confermataIl();
            // Da confermare vale la scelta del Banco di adesso; una conferma già data dice come è arrivata, anche se
            // nel frattempo il Banco ha cambiato scelta.
            boolean allApertura = confermataIl == null ? lettura.confermaAllApertura()
                    : comunicazione.confermataAllApertura();
            modello.addAttribute("confermaAllApertura", allApertura);
            if (confermataIl != null) {
                modello.addAttribute("confermataIl", DATA.format(confermataIl));
                // All'apertura la frase dice la data per intero: «Lettura confermata il 12 luglio 2026, 07:00».
                modello.addAttribute("confermataNellaFrase", (allApertura ? DATA_ESTESA : DATA).format(confermataIl));
            }
        }
        return "comunicazioni/dettaglio";
    }

    /** Le pagine mostrano un errore HTML; le API delle comunicazioni conservano il proprio contratto JSON. */
    @ExceptionHandler(RisorsaComunicazioniNonTrovataException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String nonTrovata() {
        return "error/404";
    }

    /** {@return a chi è andata e quanti l'hanno ricevuta, per esempio «Gruppo di operatori · 20 persone»} */
    static String platea(ComunicazioneSalvata comunicazione) {
        return PLATEE.get(comunicazione.tipo()) + " · " + quanti(comunicazione.tipo(), comunicazione.destinatari());
    }

    /** {@return a chi è andata, detto a chi l'ha ricevuta: «A tutte le OPT», «Solo a te», «A te e ad altri 4»} */
    static String perTe(TipoDestinatari tipo, int numero) {
        return switch (tipo) {
            case TUTTE_LE_OPT -> "A tutte le OPT";
            case TUTTI_GLI_OPERATORI -> "A tutti gli operatori";
            case GRUPPO_OPT, GRUPPO_OPERATORI, GRUPPO_OPT_E_OPERATORI -> switch (numero) {
                case 0, 1 -> "Solo a te";
                case 2 -> "A te e a un altro destinatario";
                default -> "A te e ad altri " + (numero - 1) + " destinatari";
            };
        };
    }

    private static String quanti(TipoDestinatari tipo, int numero) {
        return switch (tipo) {
            case TUTTI_GLI_OPERATORI, GRUPPO_OPERATORI -> numero == 1 ? "1 persona" : numero + " persone";
            case TUTTE_LE_OPT, GRUPPO_OPT -> numero == 1 ? "1 organizzazione" : numero + " organizzazioni";
            case GRUPPO_OPT_E_OPERATORI -> numero == 1 ? "1 destinatario" : numero + " destinatari";
        };
    }

    private static AllegatoPagina allegato(InfoAllegato allegato) {
        TipoAllegato tipo = allegato.tipo();
        return new AllegatoPagina(allegato.id(), allegato.nomeFile(), dimensione(allegato.dimensioneByte()),
                sigla(tipo), tipo == TipoAllegato.PNG || tipo == TipoAllegato.JPEG);
    }

    /** {@return sigla del tipo di file mostrata accanto al nome: PDF, PNG, JPEG o TXT} */
    static String sigla(TipoAllegato tipo) {
        return tipo == TipoAllegato.TESTO ? "TXT" : tipo.name();
    }

    /** Stessa forma dei pesi mostrati negli elenchi: byte, KB o MB con al più un decimale. */
    static String dimensione(long byteFile) {
        if (byteFile < KB) {
            return byteFile + " B";
        }
        NumberFormat formato = NumberFormat.getNumberInstance(Locale.ITALIAN);
        formato.setMaximumFractionDigits(1);
        return byteFile < MB ? formato.format((double) byteFile / KB) + " KB"
                : formato.format((double) byteFile / MB) + " MB";
    }
}
