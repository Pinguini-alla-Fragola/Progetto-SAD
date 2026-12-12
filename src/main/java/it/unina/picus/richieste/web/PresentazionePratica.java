package it.unina.picus.richieste.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.validation.BindingResult;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.dominio.AutoreAnnullamento;
import it.unina.picus.shared.OraDiRoma;

/**
 * Testi, date e impronta della pagina di una richiesta: la formattazione che le viste condividono, senza regole di
 * stato, che restano alla pratica.
 */
final class PresentazionePratica {
    /** «5 nov 2026, 18:20». */
    static final DateTimeFormatter DATA = formato("d MMM uuuu, HH:mm");
    /** «5 nov 2026 alle 18:20» e le parti del tagliando dell'appuntamento: «giovedì», «17», «dicembre 2026», «10:30». */
    static final DateTimeFormatter DATA_DISCORSIVA = formato("d MMM uuuu 'alle' HH:mm");
    static final DateTimeFormatter GIORNO = formato("d");
    static final DateTimeFormatter MESE_ANNO = formato("MMMM uuuu");
    static final DateTimeFormatter GIORNO_SETTIMANA = formato("EEEE");
    static final DateTimeFormatter ORA = formato("HH:mm");
    /** Attributi del modello che cambiano con l'ora della lettura e non con i dati: restano fuori dall'impronta. */
    private static final Set<String> FUORI_IMPRONTA = Set.of("attesaInCoda");

    private PresentazionePratica() {}

    /** {@return icona della fascia del prossimo passo: la richiesta, la ricerca, il calendario, la spunta o la croce} */
    static String segnoPasso(StatoRichiesta stato) {
        return switch (stato) {
            case CREATA -> "requests";
            case PRESA_IN_CARICO -> "people";
            case IN_PROGRAMMAZIONE -> "calendar";
            case CONFERMATA -> "check";
            case RIFIUTATA, ANNULLATA -> "close";
        };
    }

    /**
     * {@return «In presenza» o «A distanza»: dall'accordo se c'è, altrimenti dalla trattativa; {@code null} se la
     * pagina non lo sa}
     */
    static String modalitaIncontro(DettagliAccordo accordo, Modalita trattativa) {
        return switch (accordo) {
            case AccordoInPresenza _ -> "In presenza";
            case AccordoADistanza _ -> "A distanza";
            case null -> switch (trattativa) {
                case IN_PRESENZA -> "In presenza";
                case A_DISTANZA -> "A distanza";
                case null -> null;
            };
        };
    }

    /**
     * Titolo dell'esito per la OPT titolare, secondo chi ha annullato la richiesta.
     *
     * @param autore autore letto dallo storico; {@code null} se l'annullamento precede lo storico
     * @return «Hai annullato la richiesta», «Il Banco ha annullato la richiesta» e così via; senza autore resta neutro
     */
    static String titoloAnnullata(AutoreAnnullamento autore) {
        return switch (autore) {
            case OPT_RICHIEDENTE -> "Hai annullato la richiesta";
            case BANCO -> "Il Banco ha annullato la richiesta";
            case EROGATORE -> "L’erogatore ha annullato la richiesta";
            case AUTOMATICO -> "Richiesta annullata automaticamente";
            case null -> "Richiesta annullata";
        };
    }

    /** {@return «il » davanti al giorno, «l’» davanti all'8 e all'11: «il 5 nov», «l’8 nov»} */
    static String articolo(Instant istante) {
        int giorno = istante.atZone(OraDiRoma.FUSO).getDayOfMonth();
        return giorno == 8 || giorno == 11 ? "l’" : "il ";
    }

    /** {@return «Persona», «Nucleo familiare» o «Nucleo familiare · N persone», come nella testata} */
    static String destinatario(TipoDestinatario tipo, Integer persone) {
        if (tipo != TipoDestinatario.NUCLEO) {
            return "Persona";
        }
        if (persone == null) {
            return "Nucleo familiare";
        }
        return "Nucleo familiare · " + persone + (persone == 1 ? " persona" : " persone");
    }

    /** {@return «Napoli (NA)», oppure il solo nome se la provincia manca} */
    static String comuneConProvincia(Comune comune) {
        return comune.siglaProvincia() == null || comune.siglaProvincia().isBlank() ? comune.nome()
                : comune.nome() + " (" + comune.siglaProvincia() + ")";
    }

    /**
     * Impronta dei dati che la pagina mostra, scritta in {@code data-impronta} (#441). Riassume gli attributi del
     * modello, tranne quelli che cambiano con l'ora della lettura come «In coda da 3 giorni»: due letture degli stessi
     * dati danno la stessa impronta, senza token, orari della lettura o altri valori di una sola risposta. Il browser
     * la confronta con quella di una rilettura in background per riallinearsi senza ricaricare una pagina che non è
     * cambiata. Un attributo che dipende dall'ora va aggiunto a {@link #FUORI_IMPRONTA}.
     *
     * @param attributi attributi del modello della pagina
     * @return impronta esadecimale
     */
    static String impronta(Map<String, ?> attributi) {
        MessageDigest sintesi;
        try {
            sintesi = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException assente) {
            throw new IllegalStateException("SHA-256 non disponibile", assente);
        }
        new TreeMap<>(attributi).forEach((nome, valore) -> {
            if (!FUORI_IMPRONTA.contains(nome) && !nome.startsWith(BindingResult.MODEL_KEY_PREFIX)) {
                sintesi.update((nome + '=' + valore + '\n').getBytes(StandardCharsets.UTF_8));
            }
        });
        return HexFormat.of().formatHex(sintesi.digest());
    }

    private static DateTimeFormatter formato(String schema) {
        return DateTimeFormatter.ofPattern(schema, Locale.ITALIAN).withZone(OraDiRoma.FUSO);
    }
}
