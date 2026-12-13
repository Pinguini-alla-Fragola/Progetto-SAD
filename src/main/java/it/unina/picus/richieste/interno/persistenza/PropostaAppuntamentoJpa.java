package it.unina.picus.richieste.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.interno.dominio.PropostaAppuntamento;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Proposta di appuntamento di una richiesta. Si scrive solo da {@link ProposteRepositoryJpa}, con la richiesta
 * bloccata; dopo l'invio cambiano solo assenso e sostituzione.
 */
@Entity
@Table(name = "richieste_proposte")
class PropostaAppuntamentoJpa {
    @Id
    private UUID id;
    @Column(nullable = false)
    private UUID richiestaId;
    @Column(nullable = false)
    private int numero;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Parte autore;
    @Column(nullable = false)
    private UUID autoreId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Modalita modalita;
    @Column(nullable = false)
    private Instant dataOra;
    @Column(length = 500)
    private String luogo;
    /** Testo senza limite nel database: oscurate, le preferenze possono superare i 500 caratteri scritti. */
    @Column(columnDefinition = "text")
    private String preferenze;
    @Column(nullable = false)
    private Instant propostaIl;
    private Instant accettataIl;
    private UUID accettataDa;
    private Instant superataIl;

    /** Costruttore riservato a JPA. */
    protected PropostaAppuntamentoJpa() {
    }

    PropostaAppuntamentoJpa(PropostaAppuntamento proposta) {
        id = UUID.randomUUID();
        richiestaId = proposta.richiestaId();
        numero = proposta.numero();
        autore = proposta.autore();
        autoreId = proposta.autoreId();
        modalita = proposta.dati().modalita();
        dataOra = proposta.dati().dataOra();
        luogo = proposta.dati().luogo();
        preferenze = proposta.dati().preferenze();
        propostaIl = proposta.propostaIl();
    }

    PropostaAppuntamento aDominio() {
        return new PropostaAppuntamento(richiestaId, numero, autore, autoreId,
                new PropostaAppuntamento.Dati(modalita, dataOra, luogo, preferenze), propostaIl, accettataIl,
                accettataDa, superataIl);
    }

    /** {@return progressivo della proposta nella richiesta} */
    int getNumero() {
        return numero;
    }

    /** La proposta lascia il posto a quella che arriva dopo. */
    void supera(Instant istante) {
        superataIl = istante;
    }

    /** Assenso dell'altra parte. */
    void accetta(UUID accountId, Instant istante) {
        accettataDa = accountId;
        accettataIl = istante;
    }
}
