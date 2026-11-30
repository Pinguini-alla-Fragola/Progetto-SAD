package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.catalogo.api.RicercaErogatoriApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.PropostaRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RegoleProposte;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
class ServizioProposteAppuntamento implements ProposteAppuntamentoApi {
    private final RichiestaRepository richieste;
    private final PropostaRepository proposte;
    private final CoordinamentoRichiesteApi coordinamento;
    private final RicercaErogatoriApi catalogo;
    private final AvvisiOperativiApi avvisi;
    private final UtenzeApi utenze;
    private final Clock clock;

    ServizioProposteAppuntamento(RichiestaRepository richieste, PropostaRepository proposte,
            CoordinamentoRichiesteApi coordinamento, RicercaErogatoriApi catalogo, AvvisiOperativiApi avvisi,
            UtenzeApi utenze, Clock clock) {
        this.richieste = richieste;
        this.proposte = proposte;
        this.coordinamento = coordinamento;
        this.catalogo = catalogo;
        this.avvisi = avvisi;
        this.utenze = utenze;
        this.clock = clock;
    }

    @Override
    public void verificaAccesso(IdentitaAutenticata attore, UUID richiestaId) {
        var richiesta = richieste.cercaPerId(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        autore(attore, richiesta);
    }

    @Override
    public List<PropostaAppuntamento> elenco(IdentitaAutenticata attore, UUID richiestaId) {
        verificaAccesso(attore, richiestaId);
        return proposte.elenco(richiestaId);
    }

    @Override
    @Transactional
    public PropostaAppuntamento proponi(IdentitaAutenticata attore, UUID richiestaId, DatiProposta dati) {
        var richiesta = blocca(richiestaId);
        var autore = autore(attore, richiesta);
        verificaProgrammazione(richiesta);
        var corrente = proposte.corrente(richiestaId);
        if ((corrente.isEmpty() && autore != Autore.BANCO)
                || corrente.filter(p -> p.stato() == Stato.ATTIVA && p.autore() == autore).isPresent()) {
            throw new ConflittoRichiestaException("La prima proposta spetta al Banco, poi le parti si alternano");
        }
        var validati = RegoleProposte.valida(dati, richiesta.erogatoreAmbito());
        if (validati.modalita() == Modalita.A_DISTANZA && !catalogo.bloccaAbilitazioneADistanza(richiesta.misuraId())) {
            throw new ConflittoRichiestaException("La misura non consente più l'erogazione a distanza");
        }
        corrente.ifPresent(p -> proposte.aggiornaStato(p.id(), Stato.SOSTITUITA));
        var proposta = new PropostaAppuntamento(UUID.randomUUID(), autore, validati.modalita(), validati.dataOra(),
                validati.luogo(), validati.link(), validati.note(), Stato.ATTIVA,
                clock.instant().truncatedTo(ChronoUnit.MICROS));
        proposte.registra(richiestaId, proposta);
        if (autore == Autore.BANCO) {
            avvisi.avvisaProposta(richiestaId, richiesta.erogatoreId());
        } else {
            utenze.elencoAccountAttivi(RuoloUtente.BANCO)
                    .forEach(banco -> avvisi.avvisaProposta(richiestaId, banco.id()));
        }
        return proposta;
    }

    @Override
    @Transactional
    public PropostaAppuntamento daiAssenso(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId) {
        var richiesta = blocca(richiestaId);
        var autore = autore(attore, richiesta);
        verificaProgrammazione(richiesta);
        var proposta = corrente(richiestaId, propostaId);
        ControlloAccesso.richiedi(autore != proposta.autore(), "L'assenso è riservato al destinatario");
        if (proposta.stato() == Stato.ACCETTATA) {
            return proposta;
        }
        proposte.aggiornaStato(proposta.id(), Stato.ACCETTATA);
        return new PropostaAppuntamento(proposta.id(), proposta.autore(), proposta.modalita(), proposta.dataOra(),
                proposta.luogo(), proposta.link(), proposta.note(), Stato.ACCETTATA, proposta.creataIl());
    }

    @Override
    @Transactional
    public RichiestaDettaglio conferma(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId,
            RecapitoReferente recapito) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        verificaProgrammazione(blocca(richiestaId));
        var proposta = corrente(richiestaId, propostaId);
        if (proposta.stato() != Stato.ACCETTATA) {
            throw new ConflittoRichiestaException("La proposta deve aver ricevuto l'assenso");
        }
        var accordo = switch (proposta.modalita()) {
            case A_DISTANZA -> new AccordoADistanza(proposta.dataOra(), URI.create(proposta.link()));
            case IN_PRESENZA -> new AccordoInPresenza(proposta.dataOra(), proposta.luogo(), recapito.nomeReferente(),
                    recapito.cognomeReferente(), recapito.telefonoReferente());
        };
        return coordinamento.confermaAccordo(attore, richiestaId, accordo);
    }

    private RichiestaDiMisura blocca(UUID richiestaId) {
        return richieste.cercaPerAggiornamento(richiestaId).orElseThrow(RisorsaRichiesteNonTrovataException::new);
    }

    private PropostaAppuntamento corrente(UUID richiestaId, UUID propostaId) {
        return proposte.corrente(richiestaId).filter(p -> p.id().equals(propostaId))
                .orElseThrow(() -> new ConflittoRichiestaException("La proposta non è più corrente"));
    }

    private static void verificaProgrammazione(RichiestaDiMisura richiesta) {
        if (richiesta.stato() != StatoRichiesta.IN_PROGRAMMAZIONE || richiesta.erogatoreId() == null) {
            throw new ConflittoRichiestaException("La richiesta non è in programmazione con un erogatore assegnato");
        }
    }

    private static Autore autore(IdentitaAutenticata attore, RichiestaDiMisura richiesta) {
        if (attore != null && attore.ruolo() == RuoloUtente.BANCO) {
            RegoleAccessoRichiesta.verificaBanco(attore);
            return Autore.BANCO;
        }
        RegoleAccessoRichiesta.verificaErogatore(attore);
        ControlloAccesso.richiedi(attore.accountId().equals(richiesta.erogatoreId()),
                "Le proposte sono riservate all'erogatore assegnato e al Banco");
        return Autore.EROGATORE;
    }
}
