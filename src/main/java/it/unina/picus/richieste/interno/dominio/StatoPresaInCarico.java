package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/** Pratica in lavorazione: il Banco cerca, interpella e assegna un erogatore. */
record StatoPresaInCarico() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.PRESA_IN_CARICO;
    }

    @Override
    public Set<StatoRichiesta> successori() {
        return Set.of(StatoRichiesta.IN_PROGRAMMAZIONE, StatoRichiesta.RIFIUTATA, StatoRichiesta.ANNULLATA);
    }

    @Override
    public Set<AzioneRichiesta> azioniAmmesse() {
        return Set.of(AzioneRichiesta.INTERPELLA, AzioneRichiesta.RITIRA_CONTATTO, AzioneRichiesta.ASSEGNA,
                AzioneRichiesta.RIFIUTA, AzioneRichiesta.ANNULLA);
    }

    @Override
    public void verificaRicercaAperta(RichiestaDiMisura pratica) {
        // La ricerca è aperta proprio in questo stato.
    }

    @Override
    public RichiestaDiMisura assegna(RichiestaDiMisura pratica, UUID accountId, AmbitoContatto ambito) {
        Objects.requireNonNull(accountId, "Assegnatario obbligatorio");
        Objects.requireNonNull(ambito, "Ambito obbligatorio");
        return pratica.transita(StatoRichiesta.IN_PROGRAMMAZIONE, accountId, ambito, pratica.accordo());
    }

    @Override
    public RichiestaDiMisura rifiuta(RichiestaDiMisura pratica) {
        return pratica.transita(StatoRichiesta.RIFIUTATA, pratica.erogatoreId(), pratica.erogatoreAmbito(), null);
    }

    @Override
    public boolean inCodaBanco() {
        return true;
    }

    @Override
    public boolean consenteRispostaAiContatti() {
        return true;
    }

    @Override
    public boolean rifiutoRichiedeOpzioniEsaurite() {
        return true;
    }

    @Override
    public OptionalInt tappa() {
        return OptionalInt.of(1);
    }
}
