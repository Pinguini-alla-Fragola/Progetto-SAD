package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.CalendarioOffertaApi;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.richieste.api.FasceAccordoApi;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Espone al Banco le fasce pertinenti per l'accordo: quelle dell'erogatore assegnato per la misura della richiesta,
 * future e con la modalità che l'assegnazione ammette. Non salva nulla: la conferma resta
 * {@link ServizioCoordinamentoRichieste#confermaAccordo} e l'accordo non riferisce la fascia usata.
 */
@Service
@Transactional(readOnly = true)
public class ServizioFasceAccordo implements FasceAccordoApi {
    private final RichiestaRepository richieste;
    private final CalendarioOffertaApi calendario;
    private final Clock clock;

    /**
     * Collega la consultazione alle pratiche e al calendario delle offerte.
     *
     * @param richieste accesso alle pratiche
     * @param calendario fasce pubblicate dalle OPT
     * @param clock orologio che separa le occorrenze future da quelle passate
     */
    public ServizioFasceAccordo(RichiestaRepository richieste, CalendarioOffertaApi calendario, Clock clock) {
        this.richieste = richieste;
        this.calendario = calendario;
        this.clock = clock;
    }

    @Override
    public List<Occorrenza> fasceAccordo(IdentitaAutenticata attore, UUID richiestaId, LocalDate dal, LocalDate al) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        RichiestaDiMisura richiesta = richieste.cercaPerId(richiestaId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        richiesta.verificaAccordoDaRegistrare();
        Modalita ammessa = richiesta.accordoADistanza() ? Modalita.A_DISTANZA : Modalita.IN_PRESENZA;
        Instant adesso = clock.instant();
        return calendario.occorrenze(attore, richiesta.erogatoreId(), richiesta.misuraId(), dal, al).stream()
                .filter(occorrenza -> occorrenza.modalita() == ammessa)
                .filter(occorrenza -> occorrenza.inizio().toInstant().isAfter(adesso))
                .toList();
    }
}
