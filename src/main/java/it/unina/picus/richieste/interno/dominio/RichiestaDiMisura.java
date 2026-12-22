package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.PraticaCambiataException;

import java.time.Instant;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * Rappresenta lo stato persistito della pratica. Una lettura non esegue transizioni.
 *
 * <p>È il contesto del pattern <em>State</em>: ogni comando è delegato allo stato concreto
 * ({@link StatoPratica}) che decide se la transizione è ammessa e quale pratica ne risulta.
 *
 * <p>Il numero di persone del nucleo ({@code personeNucleo}) è un dato dell'invio: nessuna transizione lo
 * cambia.</p>
 *
 * <p>{@code esitoIl} è l'istante in cui la pratica letta è entrata nell'esito attuale (Confermata, Rifiutata o
 * Annullata), salvato sulla stessa riga dello stato: nullo per gli altri stati, per gli esiti precedenti allo storico
 * delle transizioni e per le pratiche appena calcolate da un comando, finché non vengono salvate.</p>
 */
public record RichiestaDiMisura(
        UUID id, UUID titolareId, long misuraId, TipoDestinatario tipoDestinatario,
        String comuneCodice, String description, Instant inviataIl, StatoRichiesta stato,
        UUID erogatoreId, DettagliAccordo accordo, UUID riferimentoInvio, AmbitoContatto erogatoreAmbito,
        String motivoAnnullamento, StatoRichiesta statoPrimaAnnullamento, Integer personeNucleo, Instant esitoIl) {

    /**
     * Rappresenta una pratica priva di motivo di annullamento registrato e di numero di persone del nucleo.
     *
     * @param id identificativo della pratica
     * @param titolareId account della OPT richiedente
     * @param misuraId misura richiesta
     * @param tipoDestinatario persona o nucleo a cui è destinata la misura
     * @param comuneCodice comune della richiesta
     * @param description descrizione facoltativa del bisogno
     * @param inviataIl istante dell'invio
     * @param stato stato della pratica
     * @param erogatoreId eventuale assegnatario
     * @param accordo eventuali dettagli concordati
     * @param riferimentoInvio eventuale riferimento idempotente dell'invio
     * @param erogatoreAmbito ambito dell'eventuale assegnazione
     */
    public RichiestaDiMisura(UUID id, UUID titolareId, long misuraId, TipoDestinatario tipoDestinatario,
            String comuneCodice, String description, Instant inviataIl, StatoRichiesta stato,
            UUID erogatoreId, DettagliAccordo accordo, UUID riferimentoInvio, AmbitoContatto erogatoreAmbito) {
        this(id, titolareId, misuraId, tipoDestinatario, comuneCodice, description, inviataIl, stato,
                erogatoreId, accordo, riferimentoInvio, erogatoreAmbito, null, null, null, null);
    }

    /** Crea la pratica nel solo stato ammesso all'invio. */
    public static RichiestaDiMisura inviata(UUID titolareId, DatiInvio dati, Instant istante, UUID riferimento) {
        return new RichiestaDiMisura(UUID.randomUUID(), titolareId, dati.misuraId(), dati.tipoDestinatario(),
                dati.comuneCodice(), dati.description(), istante, StatoRichiesta.CREATA, null, null, riferimento, null,
                null, null, dati.personeNucleo(), null);
    }

    /** {@return stato concreto che decide le transizioni ammesse dalla pratica} */
    public StatoPratica statoPratica() {
        return StatiPratica.di(stato);
    }

    /** {@return titolare ed erogatore assegnato, su cui {@link RegoleAccessoRichiesta} decide} */
    public RegoleAccessoRichiesta.Soggetti soggetti() {
        return new RegoleAccessoRichiesta.Soggetti(titolareId, erogatoreId);
    }

    /**
     * Esegue la presa in carico esplicita del Banco.
     *
     * @return pratica Presa in carico
     * @throws ConflittoRichiestaException se la pratica non è Creata
     */
    public RichiestaDiMisura prendiInCarico() {
        return statoPratica().prendiInCarico(this);
    }

    /**
     * Impone lo stato previsto per contatto e assegnazione.
     *
     * @throws ConflittoRichiestaException se la pratica non è Presa in carico
     */
    public void verificaPresaInCarico() {
        statoPratica().verificaRicercaAperta(this);
    }

    /**
     * Impone lo stato in cui l'erogatore interpellato può rispondere al contatto.
     *
     * @throws ConflittoRichiestaException se la pratica non è Presa in carico
     */
    public void verificaRispostaContatto() {
        statoPratica().verificaRispostaContatto();
    }

    /**
     * Verifica che gli erogatori compatibili si possano consultare: da Creata in sola lettura, da Presa in carico.
     *
     * @throws it.unina.picus.richieste.api.ConflittoRichiestaException se lo stato non li mostra
     */
    public void verificaCandidatiConsultabili() {
        statoPratica().verificaCandidatiConsultabili(this);
    }

    /**
     * Verifica che l'erogatore si possa interpellare per l'opzione indicata.
     *
     * @param erogatoreId erogatore da interpellare
     * @param ambito opzione per cui lo si interpella
     * @param ricerca contatti e opzioni compatibili della pratica
     * @throws ConflittoRichiestaException se lo stato o la ricerca non consentono l'interpello
     * @throws DatiRichiestaNonValidiException se l'opzione non è compatibile con la pratica
     */
    public void verificaInterpello(UUID erogatoreId, AmbitoContatto ambito, RicercaPratica ricerca) {
        statoPratica().verificaInterpello(this, erogatoreId, ambito, ricerca);
    }

    /**
     * Registra insieme assegnatario, ambito e passaggio In programmazione, verso l'erogatore che ha dato disponibilità.
     *
     * @param contatto contatto con cui l'erogatore ha dato disponibilità
     * @param ricerca contatti e opzioni compatibili della pratica
     * @return pratica In programmazione
     * @throws ConflittoRichiestaException se lo stato o la ricerca non consentono l'assegnazione
     */
    public RichiestaDiMisura assegna(ContattoDisponibilita contatto, RicercaPratica ricerca) {
        return statoPratica().assegna(this, contatto, ricerca);
    }

    /**
     * Conferma la pratica in programmazione e vi associa l'accordo validato.
     *
     * @param dettagli accordo proposto per l’erogatore assegnato
     * @param ora istante della conferma: l'appuntamento non può precederlo
     * @return pratica Confermata con i dettagli definitivi
     * @throws ConflittoRichiestaException se la pratica non è in programmazione o manca l’erogatore
     * @throws DatiRichiestaNonValidiException se i dati sono incompleti o incompatibili
     */
    public RichiestaDiMisura conferma(DettagliAccordo dettagli, Instant ora) {
        return statoPratica().conferma(this, dettagli, ora);
    }

    /**
     * Chiude la pratica con un rifiuto definitivo deciso dal Banco.
     *
     * @param ricerca contatti e opzioni compatibili della pratica
     * @return pratica Rifiutata con la storia dell’assegnazione conservata
     * @throws ConflittoRichiestaException se la pratica non è in ricerca o in programmazione, oppure se durante la
     *         ricerca un contatto è in attesa o restano opzioni compatibili da valutare
     */
    public RichiestaDiMisura rifiuta(RicercaPratica ricerca) {
        return statoPratica().rifiuta(this, ricerca);
    }

    /**
     * Applica un annullamento autorizzato conservando l'assegnazione, i dettagli dell'accordo e lo stato da cui
     * si è annullato, così la pratica chiusa mostra fin dove era arrivata.
     *
     * @param motivo testo indicato da chi annulla, facoltativo da Creata
     * @return pratica Annullata; la stessa pratica, con il motivo originale, in caso di ripetizione
     * @throws DatiRichiestaNonValidiException se al primo annullamento il motivo è obbligatorio
     *         e assente, oppure contiene caratteri non ammessi
     */
    public RichiestaDiMisura annulla(String motivo) {
        return annulla(MotivoAnnullamento.scritto(motivo));
    }

    /**
     * Applica un annullamento autorizzato con un motivo scritto o già oscurato.
     *
     * @param motivo motivo indicato da chi annulla, facoltativo da Creata
     * @return pratica Annullata; la stessa pratica, con il motivo originale, in caso di ripetizione
     * @throws DatiRichiestaNonValidiException se al primo annullamento il motivo è obbligatorio e assente, oppure non
     *         è valido
     * @see #annulla(String)
     */
    public RichiestaDiMisura annulla(MotivoAnnullamento motivo) {
        return statoPratica().annulla(this, motivo);
    }

    /**
     * Annulla la pratica dopo la revoca dell'account dell'erogatore assegnato (#67), se lo stato lo prevede.
     *
     * @return pratica Annullata con il motivo fisso della revoca; la stessa pratica se lo stato non si annulla per revoca
     */
    public RichiestaDiMisura annullaPerRevocaErogatore() {
        return statoPratica().annullaPerRevocaErogatore(this);
    }

    /** Crea la pratica nel nuovo stato: solo gli stati concreti decidono quando chiamarlo. */
    RichiestaDiMisura transita(StatoRichiesta nuovoStato, UUID accountId,
            AmbitoContatto ambito, DettagliAccordo dettagli) {
        return new RichiestaDiMisura(id, titolareId, misuraId, tipoDestinatario, comuneCodice, description,
                inviataIl, nuovoStato, accountId, dettagli, riferimentoInvio, ambito, null, null, personeNucleo, null);
    }

    /** Crea la pratica Annullata con il motivo già validato e lo stato di partenza. */
    RichiestaDiMisura annullata(String motivoRegistrato) {
        return new RichiestaDiMisura(id, titolareId, misuraId, tipoDestinatario, comuneCodice, description,
                inviataIl, StatoRichiesta.ANNULLATA, erogatoreId, accordo, riferimentoInvio, erogatoreAmbito,
                motivoRegistrato, stato, personeNucleo, null);
    }

    /**
     * Verifica che la pratica sia ancora in uno degli stati visti da chi ha avviato il comando.
     *
     * @param statiVisti stati in cui il comando è ammesso; vuoto se nessuno lo è, {@code null} se il client non pone
     *                   precondizioni
     * @throws ConflittoRichiestaException se la pratica è cambiata dopo la lettura
     */
    public void verificaStatoVisto(Set<StatoRichiesta> statiVisti) {
        if (statiVisti != null && !statiVisti.contains(stato)) {
            throw new PraticaCambiataException();
        }
    }

    /** {@return se la pratica è già annullata: ripetere l'annullamento non cambia nulla} */
    public boolean giaAnnullata() {
        return statoPratica().giaAnnullata();
    }

    /** {@return se la pratica ha un appuntamento confermato che vale ancora} */
    public boolean appuntamentoInVigore() {
        return statoPratica().appuntamentoInVigore() && accordo != null;
    }

    /** {@return tappa della barra di avanzamento a cui la pratica è arrivata, anche se chiusa} */
    public OptionalInt tappaRaggiunta() {
        return statoPratica().tappaRaggiunta(this);
    }

    /** {@return se Banco ed erogatore assegnato possono ancora scambiarsi proposte di appuntamento (#398)} */
    public boolean trattativaAperta() {
        return statoPratica().consenteTrattativa() && erogatoreId != null;
    }

    /**
     * Impone lo stato in cui Banco ed erogatore assegnato si scambiano le proposte di appuntamento.
     *
     * @throws ConflittoRichiestaException se la richiesta non è In programmazione con erogatore assegnato
     */
    public void verificaTrattativaAperta() {
        statoPratica().verificaTrattativa(this);
    }

    /** {@return se l'accordo si tiene a distanza: solo con il Centro PICUS assegnato a distanza (#49)} */
    public boolean accordoADistanza() {
        return erogatoreAmbito == AmbitoContatto.CENTRO_PICUS_A_DISTANZA;
    }

    /** Confronta tutti i dati dell'invio, senza confondere richieste distinte con contenuto uguale. */
    public boolean stessoInvio(DatiInvio dati) {
        return stessiDatiOltreLaDescrizione(dati) && Objects.equals(description, dati.description());
    }

    /**
     * Confronta i dati dell'invio tranne la descrizione. Per un invio oscurato la descrizione si confronta con
     * l'{@link ImprontaDescrizione} dell'originale: due testi diversi possono dare lo stesso testo oscurato.
     *
     * @param dati dati di un nuovo tentativo con lo stesso riferimento
     * @return se misura, destinatario, comune e numero di persone coincidono
     */
    public boolean stessiDatiOltreLaDescrizione(DatiInvio dati) {
        return misuraId == dati.misuraId() && tipoDestinatario == dati.tipoDestinatario()
                && Objects.equals(comuneCodice, dati.comuneCodice())
                && Objects.equals(personeNucleo, dati.personeNucleo());
    }
}
