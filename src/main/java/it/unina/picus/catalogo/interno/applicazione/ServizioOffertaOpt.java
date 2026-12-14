package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraNonOffribileException;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.catalogo.interno.dominio.OffertaNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale.EsitoOrari;
import it.unina.picus.catalogo.interno.dominio.OrariCambiatiException;
import it.unina.picus.catalogo.interno.dominio.RegoleAccessoCatalogo;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Coordina le operazioni sull'offerta delle OPT e delimita le relative transazioni. */
@Service
@Transactional(readOnly = true)
class ServizioOffertaOpt implements GestioneOffertaOptApi {
    private static final String OFFERTA_ASSENTE = "Offerta corrente non trovata";

    private final OffertaTerritoriale offerta;
    private final MisuraRepository misure;
    private final UtenzeApi utenze;
    private final SegnaliCatalogo segnali;

    /**
     * Collega l'offerta ai dati di catalogo e alle identità organizzative.
     *
     * @param offerta porta di persistenza delle dichiarazioni
     * @param misure porta di persistenza delle misure, usata per il lock condiviso
     * @param utenze contratto di consultazione e verifica delle utenze
     * @param segnali segnali per chi legge l'offerta
     */
    ServizioOffertaOpt(OffertaTerritoriale offerta, MisuraRepository misure, UtenzeApi utenze,
            SegnaliCatalogo segnali) {
        this.offerta = offerta;
        this.misure = misure;
        this.utenze = utenze;
        this.segnali = segnali;
    }

    /** {@inheritDoc} */
    @Override
    public List<OffertaOpt> elencoOffertaOpt(IdentitaAutenticata attore, UUID optId) {
        RegoleAccessoCatalogo.verificaLetturaOfferta(attore, optId);
        utenze.cercaAccount(optId).filter(account -> account.ruolo() == RuoloUtente.OPT)
                .orElseThrow(() -> new OffertaNonTrovataException("OPT non trovata"));
        return offerta.elencoOffertaOpt(optId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Blocca le misure in ordine crescente, poi i profili, prima di sostituire gli orari.
     * Un errore annulla l'intera dichiarazione.</p>
     */
    @Override
    @Transactional
    public void registraOfferteOpt(IdentitaAutenticata attore, List<OffertaOpt> offerte) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        if (offerte.isEmpty() || offerte.stream().anyMatch(voce -> voce.fasce().isEmpty())) {
            throw new IllegalArgumentException("Indica almeno una fascia per ogni misura");
        }
        var ordinate = offerte.stream().sorted(Comparator.comparingLong(OffertaOpt::misuraId)).toList();
        for (OffertaOpt voce : ordinate) {
            bloccaMisuraAttiva(voce.misuraId());
        }
        for (OffertaOpt voce : ordinate) {
            bloccaProfiloOpt(optId, voce.misuraId());
            offerta.registraOffertaOpt(optId, voce);
        }
        segnali.offerta(optId);
    }

    /** {@inheritDoc} */
    @Override
    public Optional<List<FasciaSettimanale>> orariOffertaOpt(IdentitaAutenticata attore, UUID optId, long misuraId) {
        RegoleAccessoCatalogo.verificaLetturaOfferta(attore, optId);
        return offerta.orariOffertaOpt(optId, misuraId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Segue l'ordine di blocco della dichiarazione: misura, poi profilo.</p>
     */
    @Override
    @Transactional
    public void cambiaModalitaOpt(IdentitaAutenticata attore, long misuraId, boolean tramiteProfessionista) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        bloccaMisuraAttiva(misuraId);
        bloccaProfiloOpt(optId, misuraId);
        if (!offerta.cambiaModalitaOpt(optId, misuraId, tramiteProfessionista)) {
            throw new OffertaNonTrovataException(OFFERTA_ASSENTE);
        }
        segnali.offerta(optId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Segue l'ordine di blocco della dichiarazione: misura, poi profilo, poi la riga dell'offerta.</p>
     */
    @Override
    @Transactional
    public void aggiornaOrariOpt(IdentitaAutenticata attore, long misuraId, List<FasciaSettimanale> fasce,
            int versioneLetta) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        if (fasce.isEmpty()) {
            throw new IllegalArgumentException("Indica almeno una fascia");
        }
        bloccaMisuraAttiva(misuraId);
        bloccaProfiloOpt(optId, misuraId);
        EsitoOrari esito = offerta.sostituisciOrari(optId, misuraId, fasce, versioneLetta);
        switch (esito) {
            case OFFERTA_ASSENTE -> throw new OffertaNonTrovataException(OFFERTA_ASSENTE);
            case VERSIONE_SUPERATA -> throw new OrariCambiatiException();
            case SALVATI -> segnali.offerta(optId);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>La dichiarazione può essere ritirata anche se la misura è stata disattivata.
     */
    @Override
    @Transactional
    public void ritiraOffertaOpt(IdentitaAutenticata attore, long misuraId) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        bloccaProfiloOpt(optId, misuraId);
        if (!offerta.ritiraOffertaOpt(optId, misuraId)) {
            throw new OffertaNonTrovataException(OFFERTA_ASSENTE);
        }
        segnali.offerta(optId);
    }

    private void bloccaMisuraAttiva(long misuraId) {
        misure.bloccaInLettura(misuraId).filter(MisuraDiCatalogo::attiva).orElseThrow(MisuraNonOffribileException::new);
    }

    private void bloccaProfiloOpt(UUID optId, long misuraId) {
        RegoleAccessoCatalogo.verificaProfiloOpt(utenze.bloccaProfiloPerMisura(optId, misuraId)
                .filter(profilo -> profilo.tipo() == TipoErogatore.OPT).isPresent());
    }
}
