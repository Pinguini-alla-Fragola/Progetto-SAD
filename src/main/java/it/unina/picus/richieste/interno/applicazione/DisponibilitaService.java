package it.unina.picus.richieste.interno.applicazione;

import java.util.Collection;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.ConsultazioneContattiApi;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RispostaContattiApi;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Coordina la consultazione e la risposta per un contatto di disponibilità già aperto.
 *
 * <p>Applica il pattern <em>Service Layer</em>. Concentra i controlli di accesso e i
 * confini delle transazioni dei casi d'uso e usa i repository per accedere ai dati.
 */
@Service
@Transactional(readOnly = true)
public class DisponibilitaService implements ConsultazioneContattiApi, RispostaContattiApi {

    private final RichiestaRepository richieste;
    private final ContattiRepository contatti;
    private final AvvisiOperativiApi avvisi;
    private final SegnaliRichieste segnali;

    /**
     * Costruisce il servizio con i repository usati dai casi d'uso di disponibilità.
     *
     * @param richieste repository delle richieste di misura
     * @param contatti repository dei contatti di disponibilità
     * @param avvisi notifica della risposta al Banco e avviso della risposta arrivata dopo il ritiro
     * @param segnali segnali di aggiornamento per i browser collegati
     */
    public DisponibilitaService(RichiestaRepository richieste, ContattiRepository contatti,
            AvvisiOperativiApi avvisi, SegnaliRichieste segnali) {
        this.richieste = richieste;
        this.contatti = contatti;
        this.avvisi = avvisi;
        this.segnali = segnali;
    }

    /**
     * Fornisce all'erogatore destinatario solo le informazioni necessarie per valutare il contatto.
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoId identificativo del contatto da consultare
     * @return contatto e dati essenziali della richiesta
     * @throws SecurityException se l'attore non è un erogatore o non è il destinatario
     * @throws NoSuchElementException se il contatto non esiste
     */
    public DettaglioContatto consultaContatto(IdentitaAutenticata attore, UUID contattoId) {
        RegoleAccessoRichiesta.verificaErogatore(attore);
        var dettaglio = contatti.cercaDettaglio(contattoId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        RegoleAccessoRichiesta.verificaDestinatarioContatto(attore, dettaglio.contatto().erogatoreId());
        return dettaglio;
    }

    /**
     * Consulta più contatti in una sola lettura, con le stesse regole di
     * {@link #consultaContatto(IdentitaAutenticata, UUID)}: i contatti indirizzati ad altri account o
     * inesistenti sono omessi.
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoIds identificativi dei contatti
     * @return dettagli consultabili, nell'ordine degli identificativi richiesti
     */
    @Override
    public List<DettaglioContatto> consultaContatti(IdentitaAutenticata attore, Collection<UUID> contattoIds) {
        RegoleAccessoRichiesta.verificaErogatore(attore);
        List<UUID> ordinati = ConsultazioneInBlocco.identificativi(contattoIds,
                "Troppi contatti in una sola consultazione");
        return ConsultazioneInBlocco.nellOrdine(ordinati, contatti.cercaDettagli(ordinati),
                d -> d.contatto().id(), d -> attore.accountId().equals(d.contatto().erogatoreId()));
    }

    /**
     * Registra la risposta del destinatario mantenendo la richiesta in presa in carico.
     *
     * <p>Dopo aver verificato il destinatario, acquisisce un lock pessimistico sulla richiesta.
     * Legge l'esito del contatto sotto lock, così soltanto un invio concorrente può registrare
     * la risposta.
     *
     * <p>Una risposta a un contatto ritirato è respinta in ogni stato della pratica, ma lascia al
     * destinatario un avviso di risposta tardiva (#66): il conflitto non annulla la transazione,
     * che non ha registrato altro. Una risposta registrata è notificata al Banco nella stessa
     * transazione (#383).</p>
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoId identificativo del contatto a cui si risponde
     * @param disponibile {@code true} per confermare, {@code false} per rifiutare
     * @return contatto con l'esito registrato
     * @throws SecurityException se l'attore non è un erogatore o non è il destinatario
     * @throws NoSuchElementException se il contatto o la richiesta non esistono
     * @throws ConflittoRichiestaException se il contatto non è in attesa, anche perché il Banco
     *         l'ha ritirato, o la richiesta non è in presa in carico
     */
    @Override
    @Transactional(noRollbackFor = RispostaDopoIlRitiroException.class)
    public ContattoDisponibilita rispondiDisponibilita(IdentitaAutenticata attore, UUID contattoId,
            boolean disponibile) {
        return registraRisposta(attore, contattoId, disponibile).orElseThrow(RispostaDopoIlRitiroException::new);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public Optional<ContattoDisponibilita> rispondiSeNonRitirato(IdentitaAutenticata attore, UUID contattoId,
            boolean disponibile) {
        return registraRisposta(attore, contattoId, disponibile);
    }

    private Optional<ContattoDisponibilita> registraRisposta(IdentitaAutenticata attore, UUID contattoId,
            boolean disponibile) {
        RegoleAccessoRichiesta.verificaErogatore(attore);
        var riferimento = contatti.cercaRiferimento(contattoId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        RegoleAccessoRichiesta.verificaDestinatarioContatto(attore, riferimento.erogatoreId());

        var richiesta = richieste.cercaPerAggiornamento(riferimento.richiestaId())
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var dettaglio = contatti.cercaDettaglio(contattoId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var contatto = dettaglio.contatto();
        if (contatto.esito() == EsitoContatto.RITIRATO) {
            avvisi.avvisaRispostaTardiva(contatto.richiestaId(), contatto.id(), contatto.erogatoreId());
            return Optional.empty();
        }
        if (!richiesta.statoPratica().consenteRispostaAiContatti()) {
            throw new ConflittoRichiestaException("La richiesta non è Presa in carico");
        }
        if (contatto.esito() != EsitoContatto.IN_ATTESA) {
            throw new ConflittoRichiestaException("Il contatto non è in attesa di risposta");
        }
        var esito = disponibile ? EsitoContatto.DISPONIBILE : EsitoContatto.NON_DISPONIBILE;
        var registrato = contatti.registraEsito(contattoId, esito);
        avvisi.avvisaRisposta(new RiferimentoPratica(richiesta.id(), dettaglio.nomeMisura(), richiesta.comuneCodice()),
                disponibile);
        segnali.contatto(registrato);
        return Optional.of(registrato);
    }

    /**
     * Elenca per il Banco i contatti della richiesta e i rispettivi esiti.
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @return contatti in ordine di invio, eventualmente nessuno
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la richiesta non esiste
     */
    @Override
    public List<ContattoDisponibilita> elencoContatti(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        if (!richieste.esiste(richiestaId)) {
            throw new RisorsaRichiesteNonTrovataException();
        }
        return contatti.storico(richiestaId);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Pagina<DettaglioContatto> ricevuti(IdentitaAutenticata attore, boolean tutte, Paginazione pagina) {
        RegoleAccessoRichiesta.verificaErogatore(attore);
        return contatti.ricevuti(attore.accountId(), tutte, pagina);
    }
}
