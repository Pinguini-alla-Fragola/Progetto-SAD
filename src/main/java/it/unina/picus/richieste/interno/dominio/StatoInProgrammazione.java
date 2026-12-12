package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.time.Instant;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/** Erogatore assegnato e accordo in via di definizione. */
record StatoInProgrammazione() implements StatoPratica {

    @Override
    public StatoRichiesta codice() {
        return StatoRichiesta.IN_PROGRAMMAZIONE;
    }

    @Override
    public Set<StatoRichiesta> successori() {
        return Set.of(StatoRichiesta.CONFERMATA, StatoRichiesta.RIFIUTATA, StatoRichiesta.ANNULLATA);
    }

    @Override
    public Set<AzioneRichiesta> azioniAmmesse() {
        return Set.of(AzioneRichiesta.CONFERMA, AzioneRichiesta.RIFIUTA, AzioneRichiesta.ANNULLA);
    }

    /**
     * Valida l'accordo e verifica che la modalità corrisponda all'ambito dell'assegnazione.
     *
     * @throws ConflittoRichiestaException se manca l'erogatore assegnato
     * @throws DatiRichiestaNonValidiException se i dati sono incompleti o incompatibili
     */
    @Override
    public RichiestaDiMisura conferma(RichiestaDiMisura pratica, DettagliAccordo dettagli, Instant ora) {
        if (pratica.erogatoreId() == null) {
            throw new ConflittoRichiestaException("Serve una richiesta In programmazione con erogatore assegnato");
        }
        var accordoValidato = ValidazioneAccordo.valida(dettagli, ora);
        if (pratica.accordoADistanza() != (accordoValidato instanceof AccordoADistanza)) {
            throw new DatiRichiestaNonValidiException(Map.of("modalita",
                    "La modalità dell'accordo deve corrispondere all'ambito dell'assegnazione"));
        }
        return pratica.transita(StatoRichiesta.CONFERMATA, pratica.erogatoreId(), pratica.erogatoreAmbito(),
                accordoValidato);
    }

    /**
     * Il rifiuto chiude una trattativa fallita: non dipende dai contatti, conserva l'erogatore registrato e scarta
     * l'accordo non ancora confermato.
     */
    @Override
    public RichiestaDiMisura rifiuta(RichiestaDiMisura pratica, RicercaPratica ricerca) {
        return pratica.transita(StatoRichiesta.RIFIUTATA, pratica.erogatoreId(), pratica.erogatoreAmbito(), null);
    }

    @Override
    public boolean inCodaBanco() {
        return true;
    }

    /** Lo scambio di proposte precede la conferma e si chiude con essa. */
    @Override
    public boolean consenteTrattativa() {
        return true;
    }

    @Override
    public boolean annullabilePerRevocaErogatore() {
        return true;
    }

    @Override
    public OptionalInt tappa() {
        return OptionalInt.of(2);
    }
}
