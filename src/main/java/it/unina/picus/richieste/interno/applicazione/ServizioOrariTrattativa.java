package it.unina.picus.richieste.interno.applicazione;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.richieste.api.OrariTrattativaApi;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;

/** Rilegge l'assegnazione a ogni consultazione. I suggerimenti non entrano nell'accordo. */
@Service
@Transactional(readOnly = true)
class ServizioOrariTrattativa implements OrariTrattativaApi {
    private final RichiestaRepository richieste;
    private final UtenzeApi utenze;
    private final GestioneOffertaOptApi offerte;

    ServizioOrariTrattativa(RichiestaRepository richieste, UtenzeApi utenze, GestioneOffertaOptApi offerte) {
        this.richieste = richieste;
        this.utenze = utenze;
        this.offerte = offerte;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<List<FasciaSettimanale>> orari(IdentitaAutenticata attore, UUID richiestaId) {
        RegoleAccessoRichiesta.verificaRuoloTrattativa(attore);
        var pratica = richieste.cercaPerId(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        RegoleAccessoRichiesta.parteNellaTrattativa(attore, pratica.soggetti());
        if (!pratica.trattativaAperta()) {
            return Optional.empty();
        }
        var erogatore = utenze.cercaAccount(pratica.erogatoreId()).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        if (erogatore.ruolo() != RuoloUtente.OPT) {
            return Optional.empty();
        }
        var orari = offerte.elencoOffertaOpt(attore, pratica.erogatoreId()).stream()
                .filter(voce -> voce.misuraId() == pratica.misuraId())
                .map(OffertaOpt::fasce)
                .findFirst().orElseThrow(RisorsaRichiesteNonTrovataException::new);
        return Optional.of(orari);
    }
}
