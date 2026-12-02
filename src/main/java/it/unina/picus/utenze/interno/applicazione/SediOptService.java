package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.SediOptApi;
import it.unina.picus.utenze.api.SedeOptNonValidaException;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.dominio.FotoProfiloOpt;
import it.unina.picus.utenze.interno.dominio.IndirizzoSede;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.FotoOptJpa;
import it.unina.picus.utenze.interno.persistenza.FotoOptRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

/**
 * Sede e foto delle OPT. La ricerca delle coordinate passa dalla rete: avviene fuori dalla transazione, così una
 * risposta lenta del servizio non tiene aperta una connessione al database.
 */
@Service
@Profile("!skeleton")
class SediOptService implements SediOptApi {

    private static final String SOLO_OPT = "Sede e foto sono gestite dall'OPT stessa";

    private final AccountRepository accounts;
    private final ProfiloOptRepository profili;
    private final FotoOptRepository foto;
    private final RiferimentiCatalogo catalogo;
    private final Geocodificatore geocodificatore;
    private final TransactionTemplate scrittura;
    private final TransactionTemplate lettura;
    private final Clock clock;

    @Autowired
    SediOptService(AccountRepository accounts, ProfiloOptRepository profili, FotoOptRepository foto,
            RiferimentiCatalogo catalogo, Geocodificatore geocodificatore, PlatformTransactionManager transazioni) {
        this(accounts, profili, foto, catalogo, geocodificatore, transazioni, Clock.systemUTC());
    }

    SediOptService(AccountRepository accounts, ProfiloOptRepository profili, FotoOptRepository foto,
            RiferimentiCatalogo catalogo, Geocodificatore geocodificatore, PlatformTransactionManager transazioni,
            Clock clock) {
        this.accounts = accounts;
        this.profili = profili;
        this.foto = foto;
        this.catalogo = catalogo;
        this.geocodificatore = geocodificatore;
        this.scrittura = new TransactionTemplate(transazioni);
        this.lettura = new TransactionTemplate(transazioni);
        this.lettura.setReadOnly(true);
        this.clock = clock;
    }

    @Override
    public SedeOpt consultaSede(IdentitaAutenticata opt) {
        return lettura.execute(stato -> sede(profiloAttivo(opt)));
    }

    @Override
    public SedeOpt aggiornaSede(IdentitaAutenticata opt, String indirizzo) {
        String normalizzato = IndirizzoSede.normalizza(indirizzo);
        String comuneCodice = lettura.execute(stato -> profiloAttivo(opt).getComuneCodice());
        var luogo = catalogo.luogoComune(comuneCodice)
                .orElseThrow(() -> new SedeOptNonValidaException(IndirizzoSede.CAMPO, "Il comune del profilo non è più nel catalogo"));
        var punto = geocodificatore.cerca(normalizzato, luogo.nome(), luogo.provincia())
                .orElseThrow(() -> new SedeOptNonValidaException(IndirizzoSede.CAMPO,
                        "Non troviamo questo indirizzo a " + luogo.nome() + ": controlla via e numero civico"));
        return scrittura.execute(stato -> {
            // Lo stesso lock dell'importazione CSV: un cambio di comune concorrente non può sovrapporsi al salvataggio.
            ProfiloOptJpa profilo = profiloAttivoBloccato(opt);
            // Il comune può essere cambiato mentre si cercavano le coordinate: la sede deve stare nel comune attuale.
            if (!profilo.getComuneCodice().equals(comuneCodice)) {
                throw new SedeOptNonValidaException(IndirizzoSede.CAMPO, "Il comune del profilo è cambiato: riprova");
            }
            profilo.aggiornaSede(normalizzato, punto.latitudine(), punto.longitudine());
            return sede(profilo);
        });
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
            return sede(profilo);
        });
    }

    @Override
    public SedeOpt rimuoviFoto(IdentitaAutenticata opt) {
        return scrittura.execute(stato -> {
            ProfiloOptJpa profilo = profiloAttivoBloccato(opt);
            foto.deleteById(profilo.getAccountId());
            profilo.rimuoviFoto();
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

    private ProfiloOptJpa profiloAttivoBloccato(IdentitaAutenticata opt) {
        ControlloAccesso.richiedi(opt != null && opt.ruolo() == RuoloUtente.OPT, SOLO_OPT);
        accounts.findByIdForUpdate(opt.accountId());
        return profiloAttivo(opt);
    }

    private ProfiloOptJpa profiloAttivo(IdentitaAutenticata opt) {
        ControlloAccesso.richiedi(opt != null && opt.ruolo() == RuoloUtente.OPT, SOLO_OPT);
        boolean attiva = accounts.findById(opt.accountId())
                .filter(a -> RuoloUtente.OPT.name().equals(a.getRuolo()))
                .filter(a -> StatoUtenza.ATTIVO.name().equals(a.getStato()))
                .isPresent();
        ControlloAccesso.richiedi(attiva, SOLO_OPT);
        return profili.findById(opt.accountId())
                .orElseThrow(() -> new SedeOptNonValidaException(IndirizzoSede.CAMPO, "Profilo dell'OPT non trovato"));
    }

    private static SedeOpt sede(ProfiloOptJpa profilo) {
        return new SedeOpt(profilo.getSedeIndirizzo(), profilo.getSedeLatitudine(), profilo.getSedeLongitudine(),
                profilo.getFotoVersione());
    }
}
