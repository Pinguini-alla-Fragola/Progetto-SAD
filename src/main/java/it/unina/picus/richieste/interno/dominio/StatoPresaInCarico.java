package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
    public void verificaInterpello(RichiestaDiMisura pratica, UUID erogatoreId, AmbitoContatto ambito,
            RicercaPratica ricerca) {
        if (ricerca.contattoInAttesa()) {
            throw new ConflittoRichiestaException(BloccoRicerca.CONTATTO_IN_ATTESA.messaggio());
        }
        verificaNonRitirato(ricerca, erogatoreId);
        if (!ricerca.compatibile(erogatoreId, ambito)) {
            throw new DatiRichiestaNonValidiException(Map.of("contatto", "Erogatore non compatibile con la richiesta"));
        }
        if (ambito == AmbitoContatto.CENTRO_PICUS_A_DISTANZA) {
            ricerca.bloccoInterpelloADistanza().ifPresent(blocco -> {
                throw new ConflittoRichiestaException(blocco.messaggio());
            });
        }
    }

    /** Si assegna solo l'ultima risposta positiva di un'opzione, a ricerca ferma e mai alla OPT titolare. */
    @Override
    public RichiestaDiMisura assegna(RichiestaDiMisura pratica, ContattoDisponibilita contatto,
            RicercaPratica ricerca) {
        Objects.requireNonNull(contatto, "Contatto obbligatorio");
        if (contatto.esito() != EsitoContatto.DISPONIBILE) {
            throw new ConflittoRichiestaException("Il contatto non attesta disponibilità");
        }
        boolean ultimo = ricerca.ultimoPer(contatto.erogatoreId(), contatto.ambito())
                .filter(c -> c.id().equals(contatto.id())).isPresent();
        if (!ultimo) {
            throw new ConflittoRichiestaException("La risposta è stata superata da un contatto successivo");
        }
        verificaNonRitirato(ricerca, contatto.erogatoreId());
        if (ricerca.contattoInAttesa()) {
            throw new ConflittoRichiestaException(BloccoRicerca.CONTATTO_IN_ATTESA.messaggio());
        }
        if (contatto.erogatoreId().equals(pratica.titolareId())) {
            throw new ConflittoRichiestaException("La OPT titolare non può erogare la propria richiesta");
        }
        return pratica.transita(StatoRichiesta.IN_PROGRAMMAZIONE, contatto.erogatoreId(), contatto.ambito(),
                pratica.accordo());
    }

    /** Durante la ricerca il rifiuto chiude la pratica solo senza contatti in attesa e a opzioni esaurite. */
    @Override
    public RichiestaDiMisura rifiuta(RichiestaDiMisura pratica, RicercaPratica ricerca) {
        bloccoRifiuto(ricerca).ifPresent(blocco -> {
            throw new ConflittoRichiestaException(blocco.messaggio());
        });
        return pratica.transita(StatoRichiesta.RIFIUTATA, pratica.erogatoreId(), pratica.erogatoreAmbito(), null);
    }

    @Override
    public Optional<BloccoRicerca> bloccoRifiuto(RicercaPratica ricerca) {
        return ricerca.bloccoRifiuto();
    }

    @Override
    public boolean inCodaBanco() {
        return true;
    }

    @Override
    public boolean candidatiConsultabili() {
        return true;
    }

    @Override
    public boolean consenteRispostaAiContatti() {
        return true;
    }

    @Override
    public OptionalInt tappa() {
        return OptionalInt.of(1);
    }

    private static void verificaNonRitirato(RicercaPratica ricerca, UUID erogatoreId) {
        if (ricerca.ritirato(erogatoreId)) {
            throw new ConflittoRichiestaException("Il Banco ha ritirato un contatto con questo erogatore");
        }
    }
}
