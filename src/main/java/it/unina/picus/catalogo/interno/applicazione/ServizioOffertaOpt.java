package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraNonOffribileException;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.catalogo.interno.dominio.OffertaNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale;
import it.unina.picus.catalogo.interno.dominio.RegoleAccessoCatalogo;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Coordina le operazioni sull'offerta delle OPT e delimita le relative transazioni. */
@Service
@Transactional(readOnly = true)
class ServizioOffertaOpt implements GestioneOffertaOptApi {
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
     * <p>Mantiene il lock condiviso ({@code PESSIMISTIC_READ}) della misura fino al termine della
     * transazione e blocca poi il profilo OPT, seguendo l'ordine della ricerca erogatori.</p>
     */
    @Override
    @Transactional
    public void registraOffertaOpt(IdentitaAutenticata attore, long misuraId, boolean tramiteProfessionista) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        misure.bloccaInLettura(misuraId).filter(MisuraDiCatalogo::attiva)
                .orElseThrow(MisuraNonOffribileException::new);
        bloccaProfiloOpt(optId, misuraId);
        offerta.registraOffertaOpt(optId, misuraId, tramiteProfessionista);
        segnali.offerta(optId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Blocca le misure in ordine crescente di identificativo, come una dichiarazione alla volta, così due
     * comandi sulle stesse misure non restano bloccati l'uno sull'altro; registra solo dopo averle verificate tutte.</p>
     */
    @Override
    @Transactional
    public void registraOfferteOpt(IdentitaAutenticata attore, List<Long> misureIds, boolean tramiteProfessionista) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        List<Long> ordinate = misureIds.stream().distinct().sorted().toList();
        for (long misuraId : ordinate) {
            misure.bloccaInLettura(misuraId).filter(MisuraDiCatalogo::attiva)
                    .orElseThrow(MisuraNonOffribileException::new);
        }
        for (long misuraId : ordinate) {
            bloccaProfiloOpt(optId, misuraId);
            offerta.registraOffertaOpt(optId, misuraId, tramiteProfessionista);
        }
        segnali.offerta(optId);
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
            throw new OffertaNonTrovataException("Offerta corrente non trovata");
        }
        segnali.offerta(optId);
    }

    private void bloccaProfiloOpt(UUID optId, long misuraId) {
        RegoleAccessoCatalogo.verificaProfiloOpt(utenze.bloccaProfiloPerMisura(optId, misuraId)
                .filter(profilo -> profilo.tipo() == TipoErogatore.OPT).isPresent());
    }
}
