package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.richieste.api.AnnullamentoRevocaErogatoreApi;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta.Soggetti;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementazione pubblica della porta di annullamento automatico delle pratiche
 * al momento della revoca dell'account dell'erogatore assegnato (#67).
 */
@Service
public class ServizioAnnullamentoRevocaErogatore implements AnnullamentoRevocaErogatoreApi {
    /** Motivo registrato automaticamente quando il Banco revoca l'utenza dell'erogatore assegnato (#67). */
    public static final String MOTIVO_REVOCA_EROGATORE = "Revoca dell'utenza dell'erogatore assegnato";

    private final RichiestaRepository richieste;
    private final ObjectProvider<UtenzeApi> utenzeProvider;
    private final AvvisiAnnullamentoApi avvisi;

    /**
     * Collega il comando alle porte di persistenza, notifica e risoluzione degli account del Banco.
     *
     * @param richieste accesso alle richieste assegnate sotto lock
     * @param utenzeProvider provider per risolvere gli account attivi del Banco senza cicli tra bean
     * @param avvisi scrittura degli avvisi operativi
     */
    public ServizioAnnullamentoRevocaErogatore(
        RichiestaRepository richieste,
        ObjectProvider<UtenzeApi> utenzeProvider,
        AvvisiAnnullamentoApi avvisi) {
        this.richieste = richieste;
        this.utenzeProvider = utenzeProvider;
        this.avvisi = avvisi;
    }

    @Override
    @Transactional
    public int annullaRichiestePerRevocaErogatore(UUID erogatoreId) {
        if (erogatoreId == null) {
            return 0;
        }
        var daAnnullare = richieste.cercaPerAggiornamentoDaErogatore(erogatoreId);
        int annullate = 0;
        for (var richiesta : daAnnullare) {
            var annullata = richiesta.annulla(MOTIVO_REVOCA_EROGATORE);
            if (!annullata.equals(richiesta)) {
                richieste.aggiorna(annullata);
                var soggetti = new Soggetti(richiesta.titolareId(), richiesta.erogatoreId());
                avvisi.avvisaAnnullamento(richiesta.id(), destinatari(soggetti));
                annullate++;
            }
        }
        return annullate;
    }

    /** {@return account del Banco, della OPT titolare e dell'eventuale erogatore assegnato} */
    private Set<UUID> destinatari(Soggetti soggetti) {
        Set<UUID> destinatari = new HashSet<>();
        UtenzeApi utenze = utenzeProvider.getIfAvailable();
        if (utenze != null) {
            utenze.elencoAccountAttivi(RuoloUtente.BANCO).forEach(banco -> destinatari.add(banco.id()));
        }
        destinatari.add(soggetti.titolareId());
        if (soggetti.erogatoreId() != null) {
            destinatari.add(soggetti.erogatoreId());
        }
        return destinatari;
    }
}
