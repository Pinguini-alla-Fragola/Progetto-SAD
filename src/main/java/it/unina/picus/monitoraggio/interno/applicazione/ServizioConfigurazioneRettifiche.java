package it.unina.picus.monitoraggio.interno.applicazione;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.RettificheApi;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Service
@Profile("!skeleton")
@Transactional(readOnly = true)
public class ServizioConfigurazioneRettifiche implements RettificheApi {
    private final ConfigurazioneMonitoraggioRepository repository;
    private final Clock clock;

    public ServizioConfigurazioneRettifiche(ConfigurazioneMonitoraggioRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    public List<FinestraRettifica> elenco(IdentitaAutenticata attore) {
        verificaRuolo(attore, RuoloUtente.BANCO);
        return Arrays.stream(TipoInvio.values()).map(this::leggi).toList();
    }

    @Override
    @Transactional
    public FinestraRettifica aggiorna(IdentitaAutenticata attore, TipoInvio tipo, Boolean abilitate, Instant scadenza) {
        verificaRuolo(attore, RuoloUtente.BANCO);
        if (abilitate == null) {
            throw new DatiConteggiNonValidiException("Indica se abilitare le rettifiche.",
                    Map.of("abilitate", "Indica vero o falso."));
        }
        var riga = repository.cercaPerAggiornamento(tipo.id()).orElseThrow();
        riga.imposta(abilitate, scadenza);
        return proietta(tipo, riga);
    }

    @Override
    public StatoRettifica stato(IdentitaAutenticata attore, TipoInvio tipo) {
        verificaRuolo(attore, tipo.ruolo());
        var finestra = leggi(tipo);
        return new StatoRettifica(finestra.consente(clock.instant()), finestra.scadenza());
    }

    boolean consenteRettifica(TipoInvio tipo, Instant istante) {
        return repository.cercaPerRettifica(tipo.id()).map(config -> proietta(tipo, config).consente(istante))
                .orElse(false);
    }

    private FinestraRettifica leggi(TipoInvio tipo) {
        return repository.findById(tipo.id()).map(config -> proietta(tipo, config))
                .orElseGet(() -> new FinestraRettifica(tipo, false, null));
    }

    private static FinestraRettifica proietta(TipoInvio tipo, ConfigurazioneMonitoraggioJpa riga) {
        return new FinestraRettifica(tipo, riga.isCorrezioniAbilitate(), riga.getScadenzaCorrezioni());
    }

    private static void verificaRuolo(IdentitaAutenticata attore, RuoloUtente ruolo) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null && attore.ruolo() == ruolo,
                "Operazione non consentita per questo ruolo");
    }
}
