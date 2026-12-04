package it.unina.picus.richieste.interno.applicazione;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/**
 * Coordina la consultazione e la risposta per un contatto di disponibilità già aperto.
 *
 * <p>Applica il pattern <em>Service Layer</em>. Concentra i controlli di accesso e i
 * confini delle transazioni dei casi d'uso e usa i repository per accedere ai dati.
 */
@Service
@Transactional(readOnly = true)
public class DisponibilitaService {

    private final RichiestaRepository richieste;
    private final ContattiRepository contatti;

    /**
     * Costruisce il servizio con i repository usati dai casi d'uso di disponibilità.
     *
     * @param richieste repository delle richieste di misura
     * @param contatti repository dei contatti di disponibilità
     */
    public DisponibilitaService(RichiestaRepository richieste, ContattiRepository contatti) {
        this.richieste = richieste;
        this.contatti = contatti;
    }

    /**
     * Fornisce all'erogatore destinatario solo le informazioni necessarie per valutare il contatto.
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoId identificativo del contatto da consultare
     * @return contatto e dati essenziali della richiesta
     * @throws SecurityException se l'attore non è un erogatore o non è il destinatario
     * @throws NoSuchElementException se il contatto non esiste
     * @see RichiesteApi#consultaContatto(IdentitaAutenticata, UUID)
     */
    public DettaglioContatto consultaContatto(IdentitaAutenticata attore, UUID contattoId) {
        verificaRuoloErogatore(attore);
        var dettaglio = contatti.cercaDettaglio(contattoId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        verificaDestinatario(attore, dettaglio.contatto().erogatoreId());
        return dettaglio;
    }

    /** Limite di contatti per consultazione in blocco. */
    static final int MASSIMO_CONSULTAZIONE_IN_BLOCCO = 200;

    /**
     * Consulta più contatti in una sola lettura, con le stesse regole di
     * {@link #consultaContatto(IdentitaAutenticata, UUID)}: i contatti indirizzati ad altri account o
     * inesistenti sono omessi.
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoIds identificativi dei contatti
     * @return dettagli consultabili, nell'ordine degli identificativi richiesti
     */
    public List<DettaglioContatto> consultaContatti(IdentitaAutenticata attore, Collection<UUID> contattoIds) {
        verificaRuoloErogatore(attore);
        List<UUID> ordinati = contattoIds == null ? List.of()
                : contattoIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ordinati.size() > MASSIMO_CONSULTAZIONE_IN_BLOCCO) {
            throw new DatiRichiestaNonValidiException(Map.of("ids", "Troppi contatti in una sola consultazione"));
        }
        Map<UUID, DettaglioContatto> trovati = new HashMap<>();
        contatti.cercaDettagli(ordinati).forEach(d -> trovati.put(d.contatto().id(), d));
        return ordinati.stream().map(trovati::get)
                .filter(d -> d != null && attore.accountId().equals(d.contatto().erogatoreId()))
                .toList();
    }

    /**
     * Registra la risposta del destinatario mantenendo la richiesta in presa in carico.
     *
     * <p>Dopo aver verificato il destinatario, acquisisce un lock pessimistico sulla richiesta.
     * Legge l'esito del contatto sotto lock, così soltanto un invio concorrente può registrare
     * la risposta.
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoId identificativo del contatto a cui si risponde
     * @param disponibile {@code true} per confermare, {@code false} per rifiutare
     * @return contatto con l'esito registrato
     * @throws SecurityException se l'attore non è un erogatore o non è il destinatario
     * @throws NoSuchElementException se il contatto o la richiesta non esistono
     * @throws ConflittoRichiestaException se il contatto non è in attesa o la richiesta
     *         non è in presa in carico
     * @see RichiesteApi#rispondiDisponibilita(IdentitaAutenticata, UUID, boolean)
     */
    @Transactional
    public ContattoDisponibilita rispondiDisponibilita(IdentitaAutenticata attore, UUID contattoId,
            boolean disponibile) {
        verificaRuoloErogatore(attore);
        var riferimento = contatti.cercaRiferimento(contattoId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        verificaDestinatario(attore, riferimento.erogatoreId());

        var richiesta = richieste.cercaPerAggiornamento(riferimento.richiestaId())
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        if (!richiesta.statoPratica().consenteRispostaAiContatti()) {
            throw new ConflittoRichiestaException("La richiesta non è Presa in carico");
        }
        var contatto = contatti.cerca(contattoId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        if (contatto.esito() != EsitoContatto.IN_ATTESA) {
            throw new ConflittoRichiestaException("Il contatto non è in attesa di risposta");
        }
        var esito = disponibile ? EsitoContatto.DISPONIBILE : EsitoContatto.NON_DISPONIBILE;
        return contatti.registraEsito(contattoId, esito);
    }

    /**
     * Elenca per il Banco i contatti della richiesta e i rispettivi esiti.
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @return contatti in ordine di invio, eventualmente nessuno
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la richiesta non esiste
     * @see RichiesteApi#elencoContatti(IdentitaAutenticata, UUID)
     */
    public List<ContattoDisponibilita> elencoContatti(IdentitaAutenticata attore, UUID richiestaId) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null && attore.ruolo() == RuoloUtente.BANCO,
                "Lo storico dei contatti è riservato al Banco");
        if (!richieste.esiste(richiestaId)) {
            throw new RisorsaRichiesteNonTrovataException();
        }
        return contatti.storico(richiestaId);
    }

    private static void verificaRuoloErogatore(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null
                && (attore.ruolo() == RuoloUtente.OPT || attore.ruolo() == RuoloUtente.OPERATORE),
                "Operazione riservata agli erogatori");
    }

    private static void verificaDestinatario(IdentitaAutenticata attore, UUID erogatoreId) {
        ControlloAccesso.richiedi(attore.accountId().equals(erogatoreId), "Contatto indirizzato a un altro account");
    }

}
