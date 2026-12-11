package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.FotoProfiloOpt;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.FotoOptJpa;
import it.unina.picus.utenze.interno.persistenza.FotoOptRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

/** Sede e foto delle OPT. La sede si sceglie dal profilo ({@link ProfiliOpt}); qui si legge e si mostra sulla mappa. */
@Service
class SediOptService implements SediOptApi {

    private static final String SOLO_OPT = "Sede e foto sono gestite dall'OPT stessa";

    private final AccountRepository accounts;
    private final ProfiloOptRepository profili;
    private final FotoOptRepository foto;
    private final TransactionTemplate scrittura;
    private final TransactionTemplate lettura;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    SediOptService(AccountRepository accounts, ProfiloOptRepository profili, FotoOptRepository foto,
            PlatformTransactionManager transazioni, ApplicationEventPublisher eventi, Clock clock) {
        this.accounts = accounts;
        this.profili = profili;
        this.foto = foto;
        this.scrittura = new TransactionTemplate(transazioni);
        this.lettura = new TransactionTemplate(transazioni);
        this.lettura.setReadOnly(true);
        this.eventi = eventi;
        this.clock = clock;
    }

    @Override
    public SedeOpt consultaSede(IdentitaAutenticata opt) {
        return lettura.execute(stato -> sede(profiloAttivo(opt)));
    }

    @Override
    public SedeOpt aggiornaFoto(IdentitaAutenticata opt, byte[] contenuto) {
        // La ricodifica dell'immagine richiede tempo di calcolo: si fa prima di aprire la transazione.
        var nuova = FotoProfiloOpt.normalizza(contenuto);
        return scrittura.execute(stato -> {
            ProfiloOptJpa profilo = profiloAttivoBloccato(opt);
            foto.findById(profilo.getAccountId()).ifPresentOrElse(
                    esistente -> esistente.sostituisci(nuova.tipoMime(), nuova.contenuto()),
                    () -> foto.save(new FotoOptJpa(profilo.getAccountId(), nuova.tipoMime(), nuova.contenuto())));
            profilo.nuovaVersioneFoto(clock.millis());
            eventi.publishEvent(new AccountAggiornato(opt.accountId()));
            return sede(profilo);
        });
    }

    @Override
    public SedeOpt rimuoviFoto(IdentitaAutenticata opt) {
        return scrittura.execute(stato -> {
            ProfiloOptJpa profilo = profiloAttivoBloccato(opt);
            foto.deleteById(profilo.getAccountId());
            profilo.rimuoviFoto();
            eventi.publishEvent(new AccountAggiornato(opt.accountId()));
            return sede(profilo);
        });
    }

    @Override
    public List<PosizioneOpt> posizioniOpt(IdentitaAutenticata banco, Set<UUID> ids) {
        ControlloAccesso.richiedi(banco != null && banco.ruolo() == RuoloUtente.BANCO,
                "Le posizioni delle OPT sono riservate al Banco");
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return lettura.execute(stato -> profili.sediAttive(ids).stream()
                .map(s -> new PosizioneOpt(s.getAccountId(), s.getIndirizzo(), s.getLatitudine(), s.getLongitudine(),
                        s.getFotoVersione()))
                .toList());
    }

    @Override
    public Optional<FotoOpt> foto(IdentitaAutenticata attore, UUID optId) {
        boolean banco = attore != null && attore.ruolo() == RuoloUtente.BANCO;
        boolean stessa = attore != null && attore.ruolo() == RuoloUtente.OPT && attore.accountId().equals(optId);
        ControlloAccesso.richiedi(banco || stessa, "La foto di un'OPT è visibile al Banco e all'OPT stessa");
        return lettura.execute(stato -> profili.findById(optId)
                .filter(profilo -> profilo.getFotoVersione() != null)
                .flatMap(profilo -> foto.findById(optId).map(f ->
                        new FotoOpt(f.getTipoMime(), f.getContenuto(), profilo.getFotoVersione()))));
    }

    /** Il lock dell'account serializza le modifiche della sede e della foto con revoca e cambio dell'email. */
    private ProfiloOptJpa profiloAttivoBloccato(IdentitaAutenticata opt) {
        return profiloAttivo(opt, accounts::findByIdForUpdate);
    }

    private ProfiloOptJpa profiloAttivo(IdentitaAutenticata opt) {
        return profiloAttivo(opt, accounts::findById);
    }

    private ProfiloOptJpa profiloAttivo(IdentitaAutenticata opt, Function<UUID, Optional<AccountJpa>> lettura) {
        ControlloAccesso.richiedi(opt != null && opt.ruolo() == RuoloUtente.OPT, SOLO_OPT);
        boolean attiva = lettura.apply(opt.accountId())
                .filter(a -> a.haRuolo(RuoloUtente.OPT))
                .filter(AccountJpa::isAttivo)
                .isPresent();
        ControlloAccesso.richiedi(attiva, SOLO_OPT);
        // Ogni OPT attiva ha il suo profilo dalla registrazione: se manca, i dati sono incoerenti, non la richiesta.
        return profili.findById(opt.accountId())
                .orElseThrow(() -> new IllegalStateException("Profilo mancante per l'OPT " + opt.accountId()));
    }

    private static SedeOpt sede(ProfiloOptJpa profilo) {
        return new SedeOpt(profilo.getSedeIndirizzo(), profilo.getSedeLatitudine(), profilo.getSedeLongitudine(),
                profilo.getFotoVersione());
    }
}
