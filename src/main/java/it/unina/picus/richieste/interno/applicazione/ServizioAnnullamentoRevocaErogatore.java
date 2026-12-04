package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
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
import org.springframework.transaction.annotation.Propagation;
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
    private final ConsultazioneCatalogoApi catalogo;

    /**
     * Collega il comando alle porte di persistenza, notifica e risoluzione degli account del Banco.
     *
     * @param richieste accesso alle richieste assegnate sotto lock
     * @param utenzeProvider provider per risolvere gli account attivi del Banco senza cicli tra bean
     * @param avvisi scrittura degli avvisi operativi
     * @param catalogo lettura dei nomi delle misure riportati negli avvisi
     */
    public ServizioAnnullamentoRevocaErogatore(
        RichiestaRepository richieste,
        ObjectProvider<UtenzeApi> utenzeProvider,
        AvvisiAnnullamentoApi avvisi,
        ConsultazioneCatalogoApi catalogo) {
        this.richieste = richieste;
        this.utenzeProvider = utenzeProvider;
        this.avvisi = avvisi;
        this.catalogo = catalogo;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int annullaRichiestePerRevocaErogatore(UUID erogatoreId) {
        if (erogatoreId == null) {
            return 0;
        }
        var daAnnullare = richieste.cercaPerAggiornamentoDaErogatore(erogatoreId);
        if (daAnnullare.isEmpty()) {
            return 0;
        }
        Set<UUID> destinatariBanco = caricaDestinatariBanco();
        var misure = catalogo.cercaMisure(daAnnullare.stream().map(richiesta -> richiesta.misuraId()).toList());
        int annullate = 0;
        for (var richiesta : daAnnullare) {
            var annullata = richiesta.annulla(MOTIVO_REVOCA_EROGATORE);
            if (annullata.stato() != richiesta.stato()) {
                richieste.aggiorna(annullata);
                var soggetti = new Soggetti(richiesta.titolareId(), richiesta.erogatoreId());
                var misura = misure.get(richiesta.misuraId());
                var riferimento = new RichiestaAnnullata(richiesta.id(),
                        misura == null ? null : misura.dati().nome(), richiesta.comuneCodice());
                avvisi.avvisaAnnullamento(riferimento, destinatariPerPratica(destinatariBanco, soggetti));
                annullate++;
            }
        }
        return annullate;
    }

    /** {@return identificativi degli account attivi del Banco caricati una sola volta per revoca} */
    private Set<UUID> caricaDestinatariBanco() {
        Set<UUID> bancoIds = new HashSet<>();
        UtenzeApi utenze = utenzeProvider.getIfAvailable();
        if (utenze != null) {
            utenze.elencoAccountAttivi(RuoloUtente.BANCO).forEach(banco -> bancoIds.add(banco.id()));
        }
        return Set.copyOf(bancoIds);
    }

    /** {@return account del Banco precaricati, OPT titolare ed eventuale erogatore assegnato} */
    private static Set<UUID> destinatariPerPratica(Set<UUID> destinatariBanco, Soggetti soggetti) {
        Set<UUID> destinatari = new HashSet<>(destinatariBanco);
        destinatari.add(soggetti.titolareId());
        if (soggetti.erogatoreId() != null) {
            destinatari.add(soggetti.erogatoreId());
        }
        return destinatari;
    }
}
