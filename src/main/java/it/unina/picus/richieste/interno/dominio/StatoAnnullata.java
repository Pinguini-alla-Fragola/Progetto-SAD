package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.util.OptionalInt;
import java.util.Set;

/** Stato terminale: ogni comando è in conflitto, tranne la ripetizione dell'annullamento. */
record StatoAnnullata() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.ANNULLATA;
    }

    /** Stato terminale: nessun arco in uscita. */
    @Override
    public Set<StatoRichiesta> successori() {
        return Set.of();
    }

    /** Nessun comando: la ripetizione dell'annullamento è accettata ma non proposta. */
    @Override
    public Set<AzioneRichiesta> azioniAmmesse() {
        return Set.of();
    }

    /** La ripetizione è idempotente: restituisce la pratica invariata e ignora il nuovo motivo. */
    @Override
    public RichiestaDiMisura annulla(RichiestaDiMisura pratica, MotivoAnnullamento motivo) {
        return pratica;
    }

    @Override
    public boolean giaAnnullata() {
        return true;
    }

    @Override
    public boolean motivoAnnullamentoObbligatorio() {
        return false;
    }

    /** La tappa dello stato da cui la pratica è stata annullata, se registrato. */
    @Override
    public OptionalInt tappaRaggiunta(RichiestaDiMisura pratica) {
        var prima = pratica.statoPrimaAnnullamento();
        return prima == null ? OptionalInt.empty() : StatiPratica.di(prima).tappa();
    }
}
