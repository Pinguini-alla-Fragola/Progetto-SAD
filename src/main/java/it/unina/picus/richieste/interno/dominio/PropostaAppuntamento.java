package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.StatoProposta;

/**
 * Proposta di appuntamento scambiata tra Banco ed erogatore assegnato prima della conferma (#398).
 *
 * @param richiestaId richiesta
 * @param numero progressivo nella richiesta, da 1
 * @param autore parte che ha inviato la proposta
 * @param autoreId account che l'ha inviata
 * @param dati modalità, data e ora, luogo e preferenze già validati
 * @param propostaIl istante dell'invio
 * @param accettataIl istante dell'assenso dell'altra parte, {@code null} senza assenso
 * @param accettataDa account che ha dato l'assenso, {@code null} senza assenso
 * @param superataIl istante della sostituzione con una proposta successiva, {@code null} per la proposta corrente
 */
public record PropostaAppuntamento(UUID richiestaId, int numero, Parte autore, UUID autoreId, Dati dati,
        Instant propostaIl, Instant accettataIl, UUID accettataDa, Instant superataIl) {

    public PropostaAppuntamento {
        Objects.requireNonNull(richiestaId, "richiestaId");
        Objects.requireNonNull(autore, "autore");
        Objects.requireNonNull(autoreId, "autoreId");
        Objects.requireNonNull(dati, "dati");
        Objects.requireNonNull(propostaIl, "propostaIl");
        if (numero < 1) {
            throw new IllegalArgumentException("Il numero della proposta parte da 1");
        }
        if ((accettataIl == null) != (accettataDa == null)) {
            throw new IllegalArgumentException("Istante e autore dell'assenso vanno indicati insieme");
        }
    }

    /**
     * Nuova proposta corrente, in attesa di risposta.
     *
     * @param richiestaId richiesta
     * @param numero progressivo successivo all'ultima proposta
     * @param autore parte che la invia
     * @param autoreId account che la invia
     * @param dati dati validati
     * @param ora istante dell'invio
     * @return proposta in attesa
     */
    static PropostaAppuntamento nuova(UUID richiestaId, int numero, Parte autore, UUID autoreId, Dati dati,
            Instant ora) {
        return new PropostaAppuntamento(richiestaId, numero, autore, autoreId, dati, ora, null, null, null);
    }

    /** {@return se è la proposta corrente, cioè non ancora sostituita} */
    public boolean corrente() {
        return superataIl == null;
    }

    /** {@return se l'altra parte ha dato l'assenso} */
    public boolean accettata() {
        return accettataIl != null;
    }

    /** {@return stato mostrato alle parti} */
    public StatoProposta stato() {
        if (!corrente()) {
            return StatoProposta.SUPERATA;
        }
        return accettata() ? StatoProposta.ACCETTATA : StatoProposta.IN_ATTESA;
    }

    /**
     * Assenso dell'altra parte.
     *
     * @param accountId account che dà l'assenso
     * @param ora istante dell'assenso
     * @return proposta accettata
     */
    PropostaAppuntamento accettataDa(UUID accountId, Instant ora) {
        return new PropostaAppuntamento(richiestaId, numero, autore, autoreId, dati, propostaIl, ora,
                Objects.requireNonNull(accountId, "accountId"), superataIl);
    }

    /**
     * Dati proposti.
     *
     * @param modalita modalità dell'appuntamento
     * @param dataOra data e ora, alla precisione del database
     * @param luogo luogo, solo in presenza
     * @param preferenze preferenze organizzative, {@code null} se non indicate
     */
    public record Dati(Modalita modalita, Instant dataOra, String luogo, String preferenze) {

        public Dati {
            Objects.requireNonNull(modalita, "modalita");
            Objects.requireNonNull(dataOra, "dataOra");
            if ((modalita == Modalita.IN_PRESENZA) != (luogo != null)) {
                throw new IllegalArgumentException("Il luogo serve solo in presenza");
            }
        }
    }
}
