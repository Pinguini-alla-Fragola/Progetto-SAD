package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Avviso mostrato dal sistema del telefono per una notifica. Passa dai server di Firebase, quindi porta solo il tipo
 * della notifica, un testo fisso e la pagina di PICUS da aprire: misura, comune, assistiti e testi delle comunicazioni
 * restano in PICUS, dietro l'accesso.
 * Titoli e pagine sono quelli della campanella ({@code centro-notifiche.js}).
 *
 * @param notificaId notifica, che il telefono usa per non mostrare due volte lo stesso avviso
 * @param titolo tipo della notifica, come lo legge chi la riceve
 * @param testo invito ad aprire PICUS
 * @param indirizzo percorso della pagina da aprire, sempre relativo a PICUS
 * @param scadenza istante dopo il quale l'avviso non va più mostrato: Firebase non lo consegna oltre
 */
public record AvvisoDispositivo(UUID notificaId, String titolo, String testo, String indirizzo, Instant scadenza) {

    /** Testo uguale per tutti: il dettaglio si legge in PICUS. */
    public static final String TESTO_GENERICO = "Tocca per aprire PICUS.";

    private static final Map<TipoAvviso, String> TITOLI = new EnumMap<>(Map.ofEntries(
            Map.entry(TipoAvviso.RICHIESTA_DISPONIBILITA, "Nuova richiesta di disponibilità"),
            Map.entry(TipoAvviso.CONTATTO_RITIRATO, "Richiesta di disponibilità ritirata"),
            Map.entry(TipoAvviso.RISPOSTA_DISPONIBILE, "Erogatore disponibile"),
            Map.entry(TipoAvviso.RISPOSTA_NON_DISPONIBILE, "Erogatore non disponibile"),
            Map.entry(TipoAvviso.RICHIESTA_ANNULLATA, "Richiesta annullata"),
            Map.entry(TipoAvviso.RICHIESTA_RIFIUTATA, "Richiesta rifiutata"),
            Map.entry(TipoAvviso.PROPOSTA_APPUNTAMENTO, "Nuova proposta di appuntamento"),
            Map.entry(TipoAvviso.PROPOSTA_ACCETTATA, "Proposta di appuntamento accettata"),
            Map.entry(TipoAvviso.ACCORDO_CONFERMATO, "Accordo confermato"),
            Map.entry(TipoAvviso.COMUNICAZIONE_RICEVUTA, "Nuova comunicazione del Banco"),
            Map.entry(TipoAvviso.PROMEMORIA_RICEVUTO, "Nuovo promemoria del Banco"),
            Map.entry(TipoAvviso.SCHEDE_TRIMESTRE_COMPLETE, "Schede del trimestre complete"),
            Map.entry(TipoAvviso.SCHEDE_TRIMESTRE_RIAPERTO, "Nuove schede operatore da ricevere")));

    /** Testi propri di alcuni tipi, approvati dal committente; gli altri usano {@link #TESTO_GENERICO}. */
    private static final Map<TipoAvviso, String> TESTI = new EnumMap<>(Map.of(
            TipoAvviso.SCHEDE_TRIMESTRE_RIAPERTO,
            "Per il trimestre indicato risultano nuove schede da ricevere. Consulta il riepilogo aggiornato."));

    /** Vista della dashboard a cui riporta la pratica aperta da una notifica; il Banco torna sempre alla coda. */
    private static final Map<TipoAvviso, String> RITORNI = new EnumMap<>(Map.of(
            TipoAvviso.RICHIESTA_RIFIUTATA, "mie", TipoAvviso.RICHIESTA_ANNULLATA, "avvisi",
            TipoAvviso.PROPOSTA_APPUNTAMENTO, "assegnazioni", TipoAvviso.PROPOSTA_ACCETTATA, "assegnazioni"));

    public AvvisoDispositivo {
        Objects.requireNonNull(notificaId, "notificaId");
        Objects.requireNonNull(titolo, "titolo");
        Objects.requireNonNull(testo, "testo");
        Objects.requireNonNull(indirizzo, "indirizzo");
        Objects.requireNonNull(scadenza, "scadenza");
    }

    /**
     * Avviso di una notifica per un account del ruolo indicato.
     *
     * @param notifica notifica presa dalla coda, di un tipo notificabile
     * @param ruolo ruolo del destinatario
     * @param validita per quanto tempo, dalla registrazione della notifica, l'avviso ha ancora senso
     * @return avviso da mostrare
     * @throws IllegalArgumentException se il tipo non è una notifica del centro notifiche
     */
    public static AvvisoDispositivo di(NotificaDaInviare notifica, RuoloUtente ruolo, Duration validita) {
        String titolo = TITOLI.get(notifica.tipo());
        if (titolo == null) {
            throw new IllegalArgumentException("Il tipo " + notifica.tipo() + " non è una notifica");
        }
        return new AvvisoDispositivo(notifica.id(), titolo, TESTI.getOrDefault(notifica.tipo(), TESTO_GENERICO),
                indirizzo(notifica, area(ruolo)),
                notifica.registrataIl().plus(validita));
    }

    /**
     * Pagina che la notifica apre: il contatto per l'erogatore interpellato, altrimenti la pratica, la pagina della
     * comunicazione o del promemoria, o il monitoraggio della dashboard sul trimestre della notifica.
     */
    static String indirizzo(NotificaDaInviare notifica, String area) {
        if (notifica.contattoId() != null) {
            return "/richieste/contatti/" + notifica.contattoId();
        }
        if (notifica.richiestaId() != null) {
            String ritorno = "banco".equals(area) ? "coda" : RITORNI.get(notifica.tipo());
            return "/richieste/" + notifica.richiestaId() + (ritorno == null ? "" : "?da=" + ritorno);
        }
        if (notifica.comunicazioneId() != null) {
            return "/comunicazioni/" + notifica.comunicazioneId();
        }
        String periodo = notifica.anno() != null && notifica.trimestre() != null
                ? "?anno=" + notifica.anno() + "&trimestre=" + notifica.trimestre() : "";
        return "/" + area + "/dashboard" + periodo + "#rendicontazione";
    }

    private static String area(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "banco";
            case OPT -> "opt";
            case OPERATORE -> "operatore";
        };
    }
}
