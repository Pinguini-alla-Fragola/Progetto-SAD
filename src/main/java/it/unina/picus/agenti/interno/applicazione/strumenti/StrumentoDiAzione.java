package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.AzioneImmediata;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.ConfermaInChat;
import it.unina.picus.agenti.interno.applicazione.EsecutoreAzione;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Base degli strumenti che preparano un'azione: controllano subito che l'azione sia possibile e la salvano in attesa.
 * Poi, secondo il tipo, il client e la scelta del Banco, l'azione parte subito, si conferma nella chat o si conferma in
 * PICUS: in quel caso lo strumento restituisce il link della pagina e la persona riceve la notifica «Da confermare».
 * Lo stesso componente descrive l'azione nella pagina e la esegue dopo la conferma, con l'identità della persona.
 */
abstract class StrumentoDiAzione implements StrumentoAssistente, EsecutoreAzione {

    /** Percorso della pagina di conferma, seguito dall'identificativo. */
    static final String PAGINA_CONFERMA = "/assistenti/azioni/";
    /** Data e ora nella pagina di conferma, a Roma. */
    static final DateTimeFormatter DATA_ORA = DateTimeFormatter.ofPattern("EEEE d MMMM uuuu, 'ore' HH:mm",
            Locale.ITALIAN).withZone(OraDiRoma.FUSO);

    private static final String ISTRUZIONI = "L'azione non è ancora partita: l'utente ha ricevuto una notifica in "
            + "PICUS, «Da confermare». Parte solo se la conferma entro dieci minuti, dalla notifica o dal link; poi "
            + "esito_azione dice com'è andata.";

    private final TipoAzione tipo;
    private final String titolo;
    private final String descrizione;
    private final Map<String, Object> schema;
    private final Set<RuoloUtente> ruoli;
    private final PreparazioneAzioni preparazione;
    private final Riferimenti riferimenti;

    StrumentoDiAzione(TipoAzione tipo, String titolo, String descrizione, SchemaArgomenti schema,
            Set<RuoloUtente> ruoli, PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        this.tipo = tipo;
        this.titolo = titolo;
        this.descrizione = descrizione + (tipo.immediata() ? ""
                : " Non esegue nulla finché l'utente non conferma, entro dieci minuti: PICUS gli chiede conferma "
                        + "nella chat, se il client lo permette, altrimenti in PICUS con una notifica e un link.");
        this.schema = schema.mappa();
        this.ruoli = Set.copyOf(ruoli);
        this.preparazione = preparazione;
        this.riferimenti = riferimenti;
    }

    @Override
    public final String nome() {
        return tipo.strumento();
    }

    @Override
    public final String titolo() {
        return titolo;
    }

    @Override
    public final String descrizione() {
        return descrizione;
    }

    @Override
    public final Map<String, Object> schemaArgomenti() {
        return schema;
    }

    @Override
    public final Ambito ambito() {
        return Ambito.AZIONI;
    }

    @Override
    public final Set<RuoloUtente> ruoli() {
        return ruoli;
    }

    @Override
    public final TipoAzione tipo() {
        return tipo;
    }

    @Override
    public final Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        Preparazione pronta = prepara(chiamata, argomenti);
        PreparazioneAzioni.Preparata preparata = preparazione.prepara(chiamata, tipo, pronta.parametri(),
                pronta.riepilogo());
        AzionePreparata azione = preparata.azione();
        switch (preparata.modo()) {
            case SUBITO -> {
                return new AzioneImmediata(azione.id(), nome(), pronta.riepilogo());
            }
            case CHAT -> {
                return new ConfermaInChat(azione.id(), nome(), tipo.etichetta(), pronta.riepilogo(),
                        azione.scadeIl());
            }
            case PICUS -> {
                // Prosegue sotto: link e notifica.
            }
        }
        return new AzioneDaConfermare(azione.id(), nome(), pronta.riepilogo(),
                riferimenti.pagina(PAGINA_CONFERMA + azione.id()), Riferimenti.roma(azione.scadeIl()),
                azione.stato().name(), ISTRUZIONI);
    }

    /**
     * Controlla che l'azione sia possibile ora, con le letture dell'account, e ne raccoglie i parametri.
     *
     * @param chiamata chi chiama
     * @param argomenti argomenti della chiamata
     * @return parametri da salvare e riepilogo per l'assistente
     * @throws it.unina.picus.agenti.interno.applicazione.StrumentoNonEseguibileException se l'azione non è possibile
     */
    abstract Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti);

    /** @return l'istante attuale, con l'orologio delle scadenze */
    final Instant adesso() {
        return preparazione.adesso();
    }

    /** @return la pagina di PICUS, con l'indirizzo completo */
    final String pagina(String percorso) {
        return riferimenti.pagina(percorso);
    }

    static String dataOra(Instant istante) {
        return istante == null ? "—" : DATA_ORA.format(istante);
    }

    static UUID id(AzionePreparata azione, String nome) {
        return azione.identificativo(nome);
    }

    /**
     * Esito della preparazione.
     *
     * @param parametri identificativi, codici e istanti da salvare con l'azione
     * @param riepilogo cosa farà l'azione, per l'assistente, senza dati personali
     */
    record Preparazione(Map<String, String> parametri, String riepilogo) {
    }

    /**
     * Risposta dello strumento: l'azione preparata e il link per confermarla.
     *
     * @param azione identificativo, da passare a esito_azione
     * @param strumento strumento che l'ha preparata
     * @param riepilogo cosa farà l'azione
     * @param conferma pagina di PICUS dove l'utente la conferma
     * @param scadeIl ora oltre la quale non si conferma più, a Roma
     * @param stato {@code IN_ATTESA}
     * @param istruzioni cosa fare ora
     */
    record AzioneDaConfermare(UUID azione, String strumento, String riepilogo, String conferma,
            OffsetDateTime scadeIl, String stato, String istruzioni) {
    }

    /** Etichetta condivisa da proposta e assenso. */
    static String modalita(Modalita modalita) {
        return modalita == Modalita.A_DISTANZA ? "a distanza" : "in presenza";
    }
}
