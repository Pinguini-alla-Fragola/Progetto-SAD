package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.NotificaDaInviare.Dettagli;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Avviso mostrato dal sistema del telefono per una notifica. Titoli e pagine sono quelli della campanella
 * ({@code centro-notifiche.js}).
 *
 * <p>L'avviso passa dai server di Firebase, quindi il testo porta solo dettagli che non riguardano persone e che
 * nessuno scrive a mano: misura della pratica, con l'etichetta fissa di {@link EtichetteMisure}, comune (dal catalogo
 * ISTAT), data e ora dell'appuntamento, numero di allegati della comunicazione, trimestre delle schede. La prima riga
 * è quella che il telefono mostra con l'avviso chiuso. Nomi, recapiti, descrizioni, motivi e i testi che il Banco può
 * scrivere, come un nome di misura cambiato e l'oggetto della comunicazione, restano in PICUS, dietro l'accesso. Un
 * avviso senza dettagli ha il testo generico.</p>
 *
 * @param notificaId notifica, che il telefono usa per non mostrare due volte lo stesso avviso
 * @param titolo tipo della notifica, come lo legge chi la riceve
 * @param testo dettagli della notifica, una o due righe
 * @param indirizzo percorso della pagina da aprire, sempre relativo a PICUS
 * @param avvenutaIl istante dell'evento, che il telefono mostra come ora dell'avviso
 * @param scadenza istante dopo il quale l'avviso non va più mostrato: Firebase non lo consegna oltre
 */
public record AvvisoDispositivo(UUID notificaId, String titolo, String testo, String indirizzo, Instant avvenutaIl,
        Instant scadenza) {

    /** Testo di una notifica senza dettagli, per esempio registrata prima che l'avviso li mostrasse. */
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
            Map.entry(TipoAvviso.SCHEDE_TRIMESTRE_RIAPERTO, "Nuove schede operatore da ricevere"),
            Map.entry(TipoAvviso.AZIONE_ASSISTENTE, "Azione da confermare")));

    /** Un'azione da confermare scade dopo dieci minuti: l'avviso sul telefono non dura di più. */
    private static final Duration VALIDITA_AZIONE = Duration.ofMinutes(10);

    /** Vista della dashboard a cui riporta la pratica aperta da una notifica; il Banco torna sempre alla coda. */
    private static final Map<TipoAvviso, String> RITORNI = new EnumMap<>(Map.of(
            TipoAvviso.RICHIESTA_RIFIUTATA, "mie", TipoAvviso.RICHIESTA_ANNULLATA, "avvisi",
            TipoAvviso.PROPOSTA_APPUNTAMENTO, "assegnazioni", TipoAvviso.PROPOSTA_ACCETTATA, "assegnazioni"));

    private static final Locale ITALIANO = Locale.ITALIAN;
    private static final DateTimeFormatter GIORNO = DateTimeFormatter.ofPattern("EEEE d MMMM", ITALIANO);
    private static final DateTimeFormatter GIORNO_E_ANNO = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", ITALIANO);
    private static final DateTimeFormatter ORA = DateTimeFormatter.ofPattern("HH:mm", ITALIANO);

    /**
     * Controlla i campi obbligatori.
     *
     * @throws NullPointerException se manca un campo
     */
    public AvvisoDispositivo {
        Objects.requireNonNull(notificaId, "notificaId");
        Objects.requireNonNull(titolo, "titolo");
        Objects.requireNonNull(testo, "testo");
        Objects.requireNonNull(indirizzo, "indirizzo");
        Objects.requireNonNull(avvenutaIl, "avvenutaIl");
        Objects.requireNonNull(scadenza, "scadenza");
    }

    /**
     * Avviso di una notifica per un account del ruolo indicato.
     *
     * @param notifica notifica presa dalla coda, di un tipo notificabile
     * @param ruolo ruolo del destinatario
     * @param validita per quanto tempo, dalla registrazione della notifica, l'avviso ha ancora senso
     * @param comune nome del comune della pratica, o {@code null} se non c'è o non è più nel catalogo
     * @return avviso da mostrare
     * @throws IllegalArgumentException se il tipo non è una notifica del centro notifiche
     */
    public static AvvisoDispositivo di(NotificaDaInviare notifica, RuoloUtente ruolo, Duration validita,
            String comune) {
        String titolo = TITOLI.get(notifica.tipo());
        if (titolo == null) {
            throw new IllegalArgumentException("Il tipo " + notifica.tipo() + " non è una notifica");
        }
        String testo = testo(notifica, ruolo, comune);
        Duration durata = notifica.tipo() == TipoAvviso.AZIONE_ASSISTENTE && validita.compareTo(VALIDITA_AZIONE) > 0
                ? VALIDITA_AZIONE : validita;
        return new AvvisoDispositivo(notifica.id(), titolo, testo == null ? TESTO_GENERICO : testo,
                indirizzo(notifica, area(ruolo)), notifica.registrataIl(), notifica.registrataIl().plus(durata));
    }

    /**
     * Righe dell'avviso: prima il dettaglio da sapere subito (la pratica o la data), poi cosa fare. Le righe senza dati
     * restano fuori; senza nessun dettaglio il testo è {@code null}, anche quando il tipo ha un'azione da suggerire.
     */
    static String testo(NotificaDaInviare notifica, RuoloUtente ruolo, String comune) {
        Dettagli dettagli = notifica.dettagli();
        String pratica = pratica(dettagli.nomeMisura(), comune);
        String quando = dettagli.appuntamentoIl() == null ? null
                : quando(dettagli.appuntamentoIl(), notifica.registrataIl());
        return switch (notifica.tipo()) {
            case RICHIESTA_DISPONIBILITA -> conDettaglio(pratica, "Il Banco ti chiede se puoi occupartene.");
            case CONTATTO_RITIRATO -> conDettaglio(pratica, "Il Banco non aspetta più la tua risposta.");
            case RISPOSTA_DISPONIBILE -> conDettaglio(pratica, "Puoi assegnargli la richiesta.");
            case RISPOSTA_NON_DISPONIBILE -> conDettaglio(pratica, "Interpella un altro erogatore.");
            case RICHIESTA_ANNULLATA -> righe(pratica,
                    quando == null ? null : "Appuntamento annullato: " + quando + ".");
            case RICHIESTA_RIFIUTATA -> conDettaglio(pratica, "Il Banco non ha trovato una soluzione praticabile.");
            case PROPOSTA_APPUNTAMENTO -> appuntamento(quando, pratica, "Accettala o proponi un’altra data.");
            case PROPOSTA_ACCETTATA -> appuntamento(quando, pratica, ruolo == RuoloUtente.BANCO
                    ? "Ora puoi confermare l’appuntamento." : "Il Banco confermerà l’appuntamento.");
            case ACCORDO_CONFERMATO -> righe(quando == null ? null : "Appuntamento " + quando, frase(pratica, null));
            case COMUNICAZIONE_RICEVUTA -> conDettaglio(allegati(dettagli.allegati()),
                    "Tocca per leggerla in PICUS.");
            case PROMEMORIA_RICEVUTO -> conDettaglio(allegati(dettagli.allegati()), "Tocca per leggerlo in PICUS.");
            case SCHEDE_TRIMESTRE_COMPLETE -> notifica.anno() == null || notifica.trimestre() == null ? null
                    : "Tutti gli operatori hanno inviato la scheda del " + notifica.trimestre() + "° trimestre "
                            + notifica.anno() + ".";
            case SCHEDE_TRIMESTRE_RIAPERTO ->
                    "Per il trimestre indicato risultano nuove schede da ricevere. Consulta il riepilogo aggiornato.";
            case AZIONE_ASSISTENTE -> "Il tuo assistente ha preparato un’azione: controllala e confermala in PICUS.";
            case RISPOSTA_TARDIVA -> null;
        };
    }

    /**
     * Data e ora di Roma, per esempio {@code giovedì 17 dicembre alle 10:30}; l'anno solo se è diverso da quello
     * della notifica.
     */
    static String quando(Instant appuntamento, Instant riferimento) {
        ZonedDateTime aRoma = appuntamento.atZone(OraDiRoma.FUSO);
        boolean stessoAnno = aRoma.getYear() == riferimento.atZone(OraDiRoma.FUSO).getYear();
        return (stessoAnno ? GIORNO : GIORNO_E_ANNO).format(aRoma) + " alle " + ORA.format(aRoma);
    }

    private static String allegati(int numero) {
        if (numero == 0) {
            return null;
        }
        return numero == 1 ? "Con 1 allegato." : "Con " + numero + " allegati.";
    }

    /** {@return il dettaglio e, nella riga dopo, l'azione che ne segue; null senza dettaglio} */
    private static String conDettaglio(String dettaglio, String azione) {
        return dettaglio == null ? null : righe(dettaglio, azione);
    }

    /** {@return la data in prima riga, poi la pratica con l'azione; null senza data e senza pratica} */
    private static String appuntamento(String quando, String pratica, String azione) {
        if (quando == null && pratica == null) {
            return null;
        }
        return righe(maiuscola(quando), frase(pratica, azione));
    }

    /** {@return etichetta della misura e comune, ciascuno se c'è; senza etichetta, «Richiesta da» e il comune} */
    private static String pratica(String misura, String comune) {
        String etichetta = EtichetteMisure.di(misura);
        if (etichetta == null) {
            return comune == null ? null : "Richiesta da " + comune;
        }
        return unisci(" · ", etichetta, comune);
    }

    /** Una frase: la pratica, poi l'azione, ciascuna se c'è. */
    private static String frase(String pratica, String azione) {
        if (pratica == null) {
            return azione;
        }
        return azione == null ? pratica + "." : pratica + ". " + azione;
    }

    private static String righe(String... righe) {
        return unisci("\n", righe);
    }

    /** {@return le parti con dati, unite dal separatore, o null se nessuna ne ha} */
    private static String unisci(String separatore, String... parti) {
        String unite = Stream.of(parti).map(AvvisoDispositivo::pulito).filter(Objects::nonNull)
                .collect(Collectors.joining(separatore));
        return unite.isEmpty() ? null : unite;
    }

    /** {@return il testo su una riga sola e senza spazi in più, o null se è vuoto} */
    private static String pulito(String testo) {
        if (testo == null || testo.isBlank()) {
            return null;
        }
        return testo.strip().replaceAll("\\s+", " ");
    }

    private static String maiuscola(String testo) {
        return testo == null ? null : testo.substring(0, 1).toUpperCase(ITALIANO) + testo.substring(1);
    }

    /**
     * Pagina che la notifica apre: il contatto per l'erogatore interpellato, altrimenti la pratica, la pagina della
     * comunicazione o del promemoria, o il monitoraggio della dashboard sul trimestre della notifica.
     */
    static String indirizzo(NotificaDaInviare notifica, String area) {
        if (notifica.tipo() == TipoAvviso.AZIONE_ASSISTENTE) {
            return "/assistenti";
        }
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
