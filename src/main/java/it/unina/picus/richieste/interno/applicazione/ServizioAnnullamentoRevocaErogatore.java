package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.richieste.api.AnnullamentoRevocaErogatoreApi;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta.Soggetti;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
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
    private final UtenzeApi utenze;
    private final AvvisiAnnullamentoApi avvisi;
    private final SegnaliRichieste segnali;
    private final ConsultazioneCatalogoApi catalogo;
    private final Clock clock;

    /**
     * Collega il comando alle porte di persistenza, notifica e risoluzione degli account del Banco.
     *
     * @param richieste accesso alle richieste assegnate sotto lock
     * @param utenze lettura degli account attivi del Banco
     * @param avvisi scrittura degli avvisi operativi
     * @param segnali segnali di aggiornamento per i browser collegati
     * @param catalogo lettura dei nomi delle misure riportati negli avvisi
     * @param clock orologio dello storico dei cambi di stato
     */
    public ServizioAnnullamentoRevocaErogatore(
        RichiestaRepository richieste,
        UtenzeApi utenze,
        AvvisiAnnullamentoApi avvisi,
        SegnaliRichieste segnali,
        ConsultazioneCatalogoApi catalogo,
        Clock clock) {
        this.richieste = richieste;
        this.utenze = utenze;
        this.avvisi = avvisi;
        this.segnali = segnali;
        this.catalogo = catalogo;
        this.clock = clock;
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
        // L'annullamento segue la revoca senza un comando: lo storico non ne indica l'autore.
        var origine = OrigineTransizione.automatica(clock.instant());
        int annullate = 0;
        for (var richiesta : daAnnullare) {
            var annullata = richiesta.annulla(MOTIVO_REVOCA_EROGATORE);
            if (annullata.stato() != richiesta.stato()) {
                if (!richieste.aggiorna(richiesta.stato(), annullata, origine)) {
                    throw new ConflittoRichiestaException("La pratica è cambiata nel frattempo");
                }
                var soggetti = richiesta.soggetti();
                var misura = misure.get(richiesta.misuraId());
                var riferimento = new RichiestaAnnullata(richiesta.id(),
                        misura == null ? null : misura.dati().nome(), richiesta.comuneCodice());
                avvisi.avvisaAnnullamento(riferimento, destinatariPerPratica(destinatariBanco, soggetti));
                segnali.pratica(annullata);
                annullate++;
            }
        }
        return annullate;
    }

    /** {@return identificativi degli account attivi del Banco caricati una sola volta per revoca} */
    private Set<UUID> caricaDestinatariBanco() {
        Set<UUID> bancoIds = new HashSet<>();
        utenze.elencoAccountAttivi(RuoloUtente.BANCO).forEach(banco -> bancoIds.add(banco.id()));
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
