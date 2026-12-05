package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.catalogo.interno.dominio.FasceOfferta;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.catalogo.interno.dominio.OffertaNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale;
import it.unina.picus.catalogo.interno.dominio.RegoleAccessoCatalogo;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Coordina le operazioni sull'offerta delle OPT e delimita le relative transazioni. */
@Service
@Transactional(readOnly = true)
public class ServizioOffertaOpt implements GestioneOffertaOptApi {
    private final OffertaTerritoriale offerta;
    private final FasceOfferta fasce;
    private final MisuraRepository misure;
    private final UtenzeApi utenze;

    /**
     * Collega l'offerta ai dati di catalogo e alle identità organizzative.
     *
     * @param offerta porta di persistenza delle dichiarazioni
     * @param fasce porta di persistenza delle fasce, rimosse con il ritiro dell'offerta
     * @param misure porta di persistenza delle misure, usata per il lock condiviso
     * @param utenze contratto di consultazione e verifica delle utenze
     */
    public ServizioOffertaOpt(OffertaTerritoriale offerta, FasceOfferta fasce, MisuraRepository misure,
            UtenzeApi utenze) {
        this.offerta = offerta;
        this.fasce = fasce;
        this.misure = misure;
        this.utenze = utenze;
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
        BloccoProfiloOpt.blocca(utenze, optId, misuraId);
        offerta.registraOffertaOpt(optId, misuraId, tramiteProfessionista);
    }

    /**
     * {@inheritDoc}
     *
     * <p>La dichiarazione può essere ritirata anche se la misura è stata disattivata. Il ritiro rimuove le fasce
     * dell'offerta: una nuova dichiarazione parte senza calendario.
     */
    @Override
    @Transactional
    public void ritiraOffertaOpt(IdentitaAutenticata attore, long misuraId) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        BloccoProfiloOpt.blocca(utenze, optId, misuraId);
        if (!offerta.ritiraOffertaOpt(optId, misuraId)) {
            throw new OffertaNonTrovataException("Offerta corrente non trovata");
        }
        fasce.rimuoviPerOfferta(optId, misuraId);
    }
}
