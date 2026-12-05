package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.catalogo.api.CalendarioOffertaApi;
import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.catalogo.api.FasceOpt.Periodo;
import it.unina.picus.catalogo.api.GestioneFasceOptApi;
import it.unina.picus.catalogo.interno.dominio.CalendarioFasce;
import it.unina.picus.catalogo.interno.dominio.FasceOfferta;
import it.unina.picus.catalogo.interno.dominio.FasciaNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.catalogo.interno.dominio.OffertaNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale;
import it.unina.picus.catalogo.interno.dominio.RegoleAccessoCatalogo;
import it.unina.picus.catalogo.interno.dominio.RegoleFasce;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Casi d'uso delle fasce di disponibilità delle OPT (#264): pubblicazione da parte della OPT titolare e
 * consultazione del calendario per la OPT e il Banco.
 *
 * <p>I comandi bloccano misura, profilo e offerta nell'ordine della ricerca erogatori: la misura con lock condiviso,
 * così che la sua disattivazione attenda; il profilo della OPT, che serializza i comandi della stessa OPT con il
 * ritiro dell'offerta e rende affidabili il limite di fasce e il controllo dei duplicati; infine l'offerta, che
 * deve restare corrente fino al commit.</p>
 */
@Service
@Transactional(readOnly = true)
public class ServizioFasceOpt implements GestioneFasceOptApi, CalendarioOffertaApi {
    private final FasceOfferta fasce;
    private final OffertaTerritoriale offerta;
    private final MisuraRepository misure;
    private final UtenzeApi utenze;
    private final Clock clock;

    /**
     * Collega i casi d'uso alle porte del catalogo e alle utenze.
     *
     * @param fasce porta di persistenza delle fasce
     * @param offerta porta di persistenza delle offerte, per verificarne la dichiarazione corrente
     * @param misure porta di persistenza delle misure, per il lock condiviso
     * @param utenze contratto delle utenze, per il lock del profilo della OPT
     * @param clock orologio della data predefinita del calendario
     */
    public ServizioFasceOpt(FasceOfferta fasce, OffertaTerritoriale offerta, MisuraRepository misure,
            UtenzeApi utenze, Clock clock) {
        this.fasce = fasce;
        this.offerta = offerta;
        this.misure = misure;
        this.utenze = utenze;
        this.clock = clock;
    }

    @Override
    public List<Fascia> elencoFasce(IdentitaAutenticata attore, UUID optId, Long misuraId) {
        RegoleAccessoCatalogo.verificaLetturaOfferta(attore, optId);
        return misuraId == null ? fasce.elencoPerOpt(optId) : fasce.elencoPerMisura(optId, misuraId);
    }

    @Override
    public List<Occorrenza> occorrenze(IdentitaAutenticata attore, UUID optId, long misuraId,
            LocalDate dal, LocalDate al) {
        RegoleAccessoCatalogo.verificaLetturaOfferta(attore, optId);
        Periodo periodo = Periodo.conPredefiniti(dal, al, LocalDate.now(clock.withZone(OraDiRoma.FUSO)));
        return CalendarioFasce.occorrenze(fasce.elencoPerMisura(optId, misuraId), periodo);
    }

    @Override
    @Transactional
    public Fascia aggiungiFascia(IdentitaAutenticata attore, long misuraId, DatiFascia dati) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        DatiFascia validati = RegoleFasce.valida(dati);
        bloccaOffertaCorrente(optId, misuraId);
        RegoleFasce.verificaAggiunta(fasce.elencoPerMisura(optId, misuraId), validati);
        return fasce.aggiungi(optId, misuraId, validati);
    }

    @Override
    @Transactional
    public Fascia modificaFascia(IdentitaAutenticata attore, long misuraId, long fasciaId, DatiFascia dati) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        DatiFascia validati = RegoleFasce.valida(dati);
        bloccaOffertaCorrente(optId, misuraId);
        RegoleFasce.verificaModifica(fasce.elencoPerMisura(optId, misuraId), fasciaId, validati);
        if (!fasce.aggiorna(optId, misuraId, fasciaId, validati)) {
            throw new FasciaNonTrovataException();
        }
        return new Fascia(fasciaId, misuraId, validati);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Non richiede una misura attiva né un'offerta corrente: la OPT può sempre togliere una propria fascia.</p>
     */
    @Override
    @Transactional
    public void rimuoviFascia(IdentitaAutenticata attore, long misuraId, long fasciaId) {
        UUID optId = RegoleAccessoCatalogo.verificaOpt(attore);
        BloccoProfiloOpt.blocca(utenze, optId, misuraId);
        if (!fasce.rimuovi(optId, misuraId, fasciaId)) {
            throw new FasciaNonTrovataException();
        }
    }

    private void bloccaOffertaCorrente(UUID optId, long misuraId) {
        misure.bloccaInLettura(misuraId).filter(MisuraDiCatalogo::attiva)
                .orElseThrow(MisuraNonOffribileException::new);
        BloccoProfiloOpt.blocca(utenze, optId, misuraId);
        if (!offerta.bloccaOfferta(optId, misuraId)) {
            throw new OffertaNonTrovataException("Offerta corrente non trovata");
        }
    }
}
