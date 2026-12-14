package it.unina.picus.richieste.interno.dominio;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.RichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;


/**
 * Regole di accesso alle richieste (#28), usate da tutti i servizi del modulo.
 *
 * <p>Il contratto stabilisce che ogni operazione riceve l'identità verificata dal server e
 * controlla il ruolo e il legame dell'attore con la pratica. Queste regole decidono con l'identità
 * della sessione e con i soggetti letti dai dati salvati, mai con parametri del client.
 * Quando l'accesso non è consentito lanciano {@link SecurityException}, come dichiarato nel
 * contratto. Il livello web la traduce in {@code 403} senza restituire dati.
 *
 * <p>Ciò che non è espressamente consentito è negato. Un'identità incompleta non ha mai accesso.
 * Finché l'erogatore non è assegnato, la relazione «erogatore» non concede nulla a nessuno: il
 * Banco e la OPT titolare mantengono il proprio accesso.
 *
 * <p>Per i comandi sulla pratica ({@link AzioneRichiesta}) l'unica regola è
 * {@link #consente(AzioneRichiesta, IdentitaAutenticata, Soggetti)}: i servizi non ne tengono
 * copie. Se il comando è ammesso dallo stato lo decide invece {@link StatoPratica#azioniAmmesse()}.
 */
public final class RegoleAccessoRichiesta {

    /**
     * Soggetti legati a una richiesta. Vanno letti dai dati salvati, mai dai parametri del client.
     *
     * @param titolareId account della OPT che ha inviato la richiesta
     * @param erogatoreId account dell'erogatore assegnato, {@code null} prima dell'assegnazione
     */
    public record Soggetti(UUID titolareId, UUID erogatoreId) {
        /** Una richiesta ha sempre un titolare. */
        public Soggetti {
            Objects.requireNonNull(titolareId, "titolareId");
        }
    }

    /** Attore e soggetti della richiesta su cui si decide. */
    private record Contesto(IdentitaAutenticata attore, Soggetti soggetti) {
    }

    // -- regole come dati
    // Ruoli ammessi dalle operazioni che dipendono solo dal ruolo di chi le intende eseguire.
    private static final Set<RuoloUtente> SOLO_BANCO = Set.of(RuoloUtente.BANCO);
    private static final Set<RuoloUtente> SOLO_OPT = Set.of(RuoloUtente.OPT);
    private static final Set<RuoloUtente> EROGATORI = Set.of(RuoloUtente.OPT, RuoloUtente.OPERATORE);

    // Relazioni con la richiesta: una per riga della tabella della #28.
    // sono tre domande sull'attore che possono essere riusate in tutto il codice
    // la E iniziale sta per "è": "è il Banco?", "è il titolare?", "è l'erogatore assegnato?"
    // serve per la quinta Acceptance criteria
    private static final Predicate<Contesto> E_BANCO =
            c -> c.attore().ruolo() == RuoloUtente.BANCO;

    // due condizioni in and perché l'accesso ai dati per una richiesta deve essere consentito unicamente
    // all'account che ha come ruolo OPT ma che è anche il titolare della richiesta
    // Serve per soddisfare il primo Acceptance criteria.
    private static final Predicate<Contesto> E_TITOLARE =
            c -> c.attore().ruolo() == RuoloUtente.OPT
                    && c.attore().accountId().equals(c.soggetti().titolareId());

    // equals sull'attore: se l'erogatore non c'è ancora (null) il risultato è false, mai true.
    private static final Predicate<Contesto> E_EROGATORE_ASSEGNATO =
            c -> EROGATORI.contains(c.attore().ruolo())
                    && c.attore().accountId().equals(c.soggetti().erogatoreId());

    // Politiche: chi può fare cosa. Oggi coincidono, ma nascono da requisiti diversi e restano
    // separate, così cambiarne una non modifica l'altra.
    private static final Predicate<Contesto> PUO_CONSULTARE =
            E_BANCO.or(E_TITOLARE).or(E_EROGATORE_ASSEGNATO);

    private static final Predicate<Contesto> PUO_ANNULLARE =
            E_BANCO.or(E_TITOLARE).or(E_EROGATORE_ASSEGNATO);

    private static final Predicate<Contesto> VEDE_DATI_DEL_TITOLARE =
            E_BANCO.or(E_TITOLARE);

    /** Ruoli che possono partecipare a uno scambio di proposte: il Banco e chi può essere assegnato. */
    private static final Set<RuoloUtente> TRATTATIVA = Set.of(RuoloUtente.BANCO, RuoloUtente.OPT,
            RuoloUtente.OPERATORE);
    private static final String TRATTATIVA_RISERVATA = "Proposte riservate al Banco e all'erogatore assegnato";

    /**
     * Regola di un comando: i ruoli si controllano prima di leggere la pratica, così un ruolo
     * estraneo riceve {@code 403} e non {@code 404} o {@code 409}; la relazione si controlla sui
     * soggetti salvati.
     */
    private record Politica(Set<RuoloUtente> ruoli, Predicate<Contesto> relazione, String messaggio) {
    }

    // I comandi di coordinamento dipendono solo dal ruolo: per il Banco la relazione è sempre vera.
    private static final Politica COORDINAMENTO =
            new Politica(SOLO_BANCO, E_BANCO, "Operazione riservata al Banco");

    private static final Politica ANNULLAMENTO = new Politica(
            Set.of(RuoloUtente.BANCO, RuoloUtente.OPT, RuoloUtente.OPERATORE), PUO_ANNULLARE,
            "Annullamento non consentito");

    private RegoleAccessoRichiesta() {
    }

    /**
     * Letture riservate al Banco di coordinamento: coda, ricerca degli erogatori e storico dei
     * contatti. I comandi del Banco passano da {@link #richiediRuolo(AzioneRichiesta, IdentitaAutenticata)}.
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o l'attore non è il Banco
     * @see ConsultazioneRichiesteApi#codaBanco
     * @see CoordinamentoRichiesteApi#cercaErogatoriOrdinati
     */
    public static void verificaBanco(IdentitaAutenticata attore) {
        richiediRuolo(attore, SOLO_BANCO, "Operazione riservata al Banco");
    }

    /**
     * Operazioni della OPT richiedente: invio ed elenco delle proprie richieste.
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o l'attore non è una OPT
     * @see InvioRichiesteApi#invia
     * @see ConsultazioneRichiesteApi#elencoRichiesteOpt
     */
    public static void verificaOpt(IdentitaAutenticata attore) {
        richiediRuolo(attore, SOLO_OPT, "Operazione riservata alle OPT");
    }

    /**
     * Contatti di disponibilità, riservati a chi può erogare: OPT e operatori. Il destinatario
     * del singolo contatto si verifica poi con {@link #verificaDestinatarioContatto}.
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o l'attore non ha un ruolo da erogatore
     */
    public static void verificaErogatore(IdentitaAutenticata attore) {
        richiediRuolo(attore, EROGATORI, "Operazione riservata agli erogatori");
    }

    /**
     * Consultazione del dettaglio: il Banco, la OPT titolare o l'erogatore assegnato.
     *
     * @param attore identità verificata della sessione
     * @param soggetti titolare ed erogatore letti dalla richiesta salvata
     * @throws SecurityException se l'identità è incompleta o l'attore non ha relazione con la richiesta
     * @throws NullPointerException se i soggetti mancano per un attore con identità completa
     * @see ConsultazioneRichiesteApi#consultaRichiesta
     */
    public static void verificaConsultazione(IdentitaAutenticata attore, Soggetti soggetti) {
        ControlloAccesso.richiedi(puoConsultare(attore, soggetti), "Accesso negato alla richiesta");
    }

    /**
     * Versione booleana di {@link #verificaConsultazione}, per omettere le pratiche non consultabili
     * dalle letture in blocco.
     *
     * @param attore identità verificata della sessione
     * @param soggetti titolare ed erogatore letti dalla richiesta salvata
     * @return {@code true} per il Banco, la OPT titolare o l'erogatore assegnato
     * @throws NullPointerException se i soggetti mancano per un attore con identità completa
     */
    public static boolean puoConsultare(IdentitaAutenticata attore, Soggetti soggetti) {
        return consente(PUO_CONSULTARE, attore, soggetti);
    }

    /**
     * Unica regola dei comandi sulla pratica. Per l'annullamento bastano il Banco, la OPT titolare o
     * l'erogatore assegnato: il solo contatto come candidato non basta, perché l'erogatore viene
     * registrato solo con l'assegnazione. Gli altri comandi sono del solo Banco.
     *
     * @param azione comando da eseguire
     * @param attore identità verificata della sessione
     * @param soggetti titolare ed erogatore letti dalla richiesta salvata
     * @return {@code true} se l'attore può eseguire il comando su questa pratica
     * @throws NullPointerException se i soggetti mancano per un attore con identità completa
     */
    public static boolean consente(AzioneRichiesta azione, IdentitaAutenticata attore, Soggetti soggetti) {
        var politica = politica(azione);
        return identitaCompleta(attore) && politica.ruoli().contains(attore.ruolo())
                && consente(politica.relazione(), attore, soggetti);
    }

    /**
     * Impone {@link #consente(AzioneRichiesta, IdentitaAutenticata, Soggetti)} sulla pratica letta.
     *
     * @param azione comando da eseguire
     * @param attore identità verificata della sessione
     * @param soggetti titolare ed erogatore letti dalla richiesta salvata
     * @throws SecurityException se l'attore non può eseguire il comando su questa pratica
     */
    public static void richiedi(AzioneRichiesta azione, IdentitaAutenticata attore, Soggetti soggetti) {
        ControlloAccesso.richiedi(consente(azione, attore, soggetti), politica(azione).messaggio());
    }

    /**
     * Controlla il ruolo prima di leggere la pratica. Per i comandi del Banco è il controllo
     * completo, perché la loro regola non dipende dai soggetti.
     *
     * @param azione comando da eseguire
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o il ruolo non può eseguire il comando
     * @see CoordinamentoRichiesteApi#prendiInCarico
     * @see CoordinamentoRichiesteApi#confermaAccordo
     * @see CoordinamentoRichiesteApi#rifiutaRichiesta
     */
    public static void richiediRuolo(AzioneRichiesta azione, IdentitaAutenticata attore) {
        var politica = politica(azione);
        richiediRuolo(attore, politica.ruoli(), politica.messaggio());
    }

    /**
     * Risposta e consultazione di un contatto: solo l'account a cui il contatto è indirizzato.
     * Va usato dopo {@link #verificaErogatore}.
     *
     * @param attore identità verificata della sessione
     * @param destinatarioId account a cui è indirizzato il contatto salvato
     * @throws SecurityException se il contatto è indirizzato a un altro account
     */
    public static void verificaDestinatarioContatto(IdentitaAutenticata attore, UUID destinatarioId) {
        ControlloAccesso.richiedi(identitaCompleta(attore) && attore.accountId().equals(destinatarioId),
                "Contatto indirizzato a un altro account");
    }

    /**
     * Le operazioni che non dipendono dal ruolo richiedono comunque un'identità completa.
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se mancano account o ruolo
     */
    public static void verificaIdentita(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(identitaCompleta(attore), "Identità verificata obbligatoria");
    }

    /**
     * Dice se l'attore può vedere titolare e descrizione nel {@link RichiesteApi.RichiestaDettaglio}.
     * Li vedono solo il Banco e la OPT titolare: all'erogatore assegnato quei campi arrivano
     * {@code null}. Va usato dopo {@link #verificaConsultazione}.
     *
     * @param attore identità verificata della sessione
     * @param soggetti titolare ed erogatore letti dalla richiesta salvata
     * @return {@code true} per il Banco e per la OPT titolare
     * @throws NullPointerException se i soggetti mancano per un attore con identità completa
     */
    public static boolean vedeDatiDelTitolare(IdentitaAutenticata attore, Soggetti soggetti) {
        return consente(VEDE_DATI_DEL_TITOLARE, attore, soggetti);
    }

    /**
     * Controlla il ruolo prima di leggere la pratica per le proposte di appuntamento (#398).
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o il ruolo non può partecipare allo scambio
     */
    public static void verificaRuoloTrattativa(IdentitaAutenticata attore) {
        richiediRuolo(attore, TRATTATIVA, TRATTATIVA_RISERVATA);
    }

    /**
     * Parte dell'attore nello scambio di proposte: il Banco oppure l'erogatore assegnato. La OPT titolare non vi
     * partecipa (#38) e non vede le proposte.
     *
     * @param attore identità verificata della sessione
     * @param soggetti titolare ed erogatore letti dalla richiesta salvata
     * @return parte dell'attore
     * @throws SecurityException se l'attore non è il Banco né l'erogatore assegnato
     */
    public static Parte parteNellaTrattativa(IdentitaAutenticata attore, Soggetti soggetti) {
        if (consente(E_BANCO, attore, soggetti)) {
            return Parte.BANCO;
        }
        ControlloAccesso.richiedi(consente(E_EROGATORE_ASSEGNATO, attore, soggetti), TRATTATIVA_RISERVATA);
        return Parte.EROGATORE;
    }

    /** Lo {@code switch} è esaustivo: un nuovo comando senza regola non compila. */
    private static Politica politica(AzioneRichiesta azione) {
        return switch (Objects.requireNonNull(azione, "azione")) {
            case PRENDI_IN_CARICO, INTERPELLA, RITIRA_CONTATTO, ASSEGNA, CONFERMA, RIFIUTA -> COORDINAMENTO;
            case ANNULLA -> ANNULLAMENTO;
        };
    }

    // richiediRuolo esiste per scrivere una sola volta il controllo "il ruolo è tra quelli ammessi?"
    private static void richiediRuolo(IdentitaAutenticata attore, Set<RuoloUtente> ammessi, String messaggio) {
        ControlloAccesso.richiedi(identitaCompleta(attore) && ammessi.contains(attore.ruolo()), messaggio);
    }

    /** Un'identità incompleta, senza account o senza ruolo, non ha mai accesso. */
    private static boolean identitaCompleta(IdentitaAutenticata attore) {
        return attore != null && attore.accountId() != null && attore.ruolo() != null;
    }

    /**
     * Valuta una politica solo su un'identità completa: un attore incompleto non ha mai accesso.
     * I soggetti sono una precondizione per un attore completo.
     */
    private static boolean consente(Predicate<Contesto> politica, IdentitaAutenticata attore, Soggetti soggetti) {
        if (!identitaCompleta(attore)) {
            return false;
        }
        Objects.requireNonNull(soggetti, "soggetti");
        return politica.test(new Contesto(attore, soggetti));
    }
}
