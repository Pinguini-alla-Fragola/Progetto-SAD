package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RitiroContattiApi;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service Layer del ritiro dei contatti (Q-19): il Banco chiude un contatto in attesa e l'annullamento
 * chiude quelli rimasti aperti. Esito e avviso all'erogatore si registrano nella transazione del comando,
 * sotto il lock della pratica condiviso con la risposta.
 */
@Service
@Transactional(readOnly = true)
public class ServizioRitiroContatti implements RitiroContattiApi {
    private final RichiestaRepository richieste;
    private final ContattiRepository contatti;
    private final AvvisiOperativiApi avvisi;

    /**
     * @param richieste lock della pratica
     * @param contatti esiti dei contatti
     * @param avvisi avviso di ritiro all'erogatore
     */
    public ServizioRitiroContatti(RichiestaRepository richieste, ContattiRepository contatti,
            AvvisiOperativiApi avvisi) {
        this.richieste = richieste;
        this.contatti = contatti;
        this.avvisi = avvisi;
    }

    @Override
    @Transactional
    public ContattoDisponibilita ritiraContatto(IdentitaAutenticata attore, UUID richiestaId, UUID contattoId) {
        RegoleAccessoRichiesta.richiediRuolo(AzioneRichiesta.RITIRA_CONTATTO, attore);
        var richiesta = richieste.cercaPerAggiornamento(richiestaId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        var contatto = contatti.cerca(contattoId).filter(c -> c.richiestaId().equals(richiestaId))
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        if (contatto.esito() == EsitoContatto.RITIRATO) {
            return contatto;
        }
        richiesta.verificaPresaInCarico();
        if (contatto.esito() != EsitoContatto.IN_ATTESA) {
            throw new ConflittoRichiestaException("Il contatto ha già ricevuto una risposta");
        }
        return ritira(contatto);
    }

    /**
     * Ritira i contatti della pratica ancora in attesa, avvisando ciascun erogatore. Va chiamato con il
     * lock della pratica, nella transazione che la fa uscire dalla ricerca.
     *
     * @param richiestaId pratica bloccata
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void ritiraContattiInAttesa(UUID richiestaId) {
        contatti.storico(richiestaId).stream()
                .filter(contatto -> contatto.esito() == EsitoContatto.IN_ATTESA)
                .forEach(this::ritira);
    }

    private ContattoDisponibilita ritira(ContattoDisponibilita contatto) {
        var ritirato = contatti.registraEsito(contatto.id(), EsitoContatto.RITIRATO);
        avvisi.avvisaRitiro(contatto.richiestaId(), contatto.id(), contatto.erogatoreId());
        return ritirato;
    }
}
