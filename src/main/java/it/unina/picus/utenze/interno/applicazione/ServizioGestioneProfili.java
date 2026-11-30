package it.unina.picus.utenze.interno.applicazione;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.GestioneProfiliApi;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.api.UtenzeApi.AccountAmministrativo;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneId;
import java.util.UUID;

@Service
@Profile("!skeleton")
@Transactional(readOnly = true)
class ServizioGestioneProfili implements GestioneProfiliApi {
    private final AccountRepository account;
    private final ProfiloOptRepository opt;
    private final ProfiloOperatoreRepository operatori;
    private final TokenAttivazioneRepository tokenAttivazione;
    private final TokenRecuperoPasswordRepository tokenRecupero;
    private final AttivazioneUtenzaService attivazione;
    private final Clock clock;

    ServizioGestioneProfili(AccountRepository account, ProfiloOptRepository opt, ProfiloOperatoreRepository operatori,
            TokenAttivazioneRepository tokenAttivazione, TokenRecuperoPasswordRepository tokenRecupero,
            AttivazioneUtenzaService attivazione, Clock clock) {
        this.account = account;
        this.opt = opt;
        this.operatori = operatori;
        this.tokenAttivazione = tokenAttivazione;
        this.tokenRecupero = tokenRecupero;
        this.attivazione = attivazione;
        this.clock = clock;
    }

    @Override
    public ProfiloOpt profiloOpt(IdentitaAutenticata attore) {
        verificaRuolo(attore, RuoloUtente.OPT);
        var utenza = account.findById(attore.accountId()).orElseThrow(ServizioGestioneProfili::nonTrovata);
        verificaOptAttiva(utenza);
        return profilo(utenza, opt.findById(attore.accountId()).orElseThrow(ServizioGestioneProfili::nonTrovata));
    }

    @Override
    @Transactional
    public ProfiloOpt aggiornaReferente(IdentitaAutenticata attore, String referente) {
        verificaRuolo(attore, RuoloUtente.OPT);
        var utenza = blocca(attore.accountId());
        verificaOptAttiva(utenza);
        var profilo = opt.findById(attore.accountId()).orElseThrow(ServizioGestioneProfili::nonTrovata);
        String nome = referente == null ? "" : referente.strip();
        if (nome.isEmpty() || nome.length() > 200 || nome.codePoints().anyMatch(Character::isISOControl)) {
            throw new DatiOptNonValidiException("referente", "Indica il nome e cognome del referente, fino a 200 caratteri.");
        }
        profilo.aggiornaReferente(nome);
        return profilo(utenza, profilo);
    }

    @Override
    @Transactional
    public AccountAmministrativo modificaEmail(IdentitaAutenticata attore, UUID id, String email) {
        verificaRuolo(attore, RuoloUtente.BANCO);
        var utenza = blocca(id);
        if (StatoUtenza.REVOCATO.name().equals(utenza.getStato())) {
            throw new OperazioneUtenzaNonConsentitaException("Riattiva l'utenza prima di cambiarne l'email.");
        }
        String normalizzata = RegistrazioneOptService.validaEmail(email);
        if (utenza.getEmail().equals(normalizzata)) {
            return amministrativo(utenza);
        }
        if (account.findIdByEmailIgnoreCase(normalizzata).filter(altro -> !altro.equals(id)).isPresent()) {
            throw emailOccupata();
        }
        utenza.cambiaEmail(normalizzata);
        try {
            account.flush();
        } catch (DataIntegrityViolationException ex) {
            throw emailOccupata();
        }
        var istante = clock.instant();
        tokenAttivazione.findAttiviByAccountIdForUpdate(id).forEach(t -> t.segnaComeUsato(istante));
        tokenRecupero.invalidaTokenAttiviPerAccount(id, istante);
        if (StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE.name().equals(utenza.getStato())) {
            attivazione.generaEInviaAttivazione(utenza);
        }
        return amministrativo(utenza);
    }

    @Override
    @Transactional
    public AccountAmministrativo riattiva(IdentitaAutenticata attore, UUID id, RuoloUtente ruolo) {
        verificaRuolo(attore, RuoloUtente.BANCO);
        var utenza = blocca(id);
        if ((ruolo != RuoloUtente.OPT && ruolo != RuoloUtente.OPERATORE)
                || !ruolo.name().equals(utenza.getRuolo()) || !StatoUtenza.REVOCATO.name().equals(utenza.getStato())) {
            throw new OperazioneUtenzaNonConsentitaException("Serve un'utenza revocata del ruolo richiesto.");
        }
        var revocatoIl = utenza.getRevocatoIl();
        if (ruolo == RuoloUtente.OPT && revocatoIl != null && clock.instant()
                .isAfter(revocatoIl.atZone(ZoneId.of("Europe/Rome")).plusYears(5).toInstant())) {
            throw new OperazioneUtenzaNonConsentitaException("Il periodo di ripristino del profilo è terminato.");
        }
        boolean nuovoInvito = ruolo == RuoloUtente.OPT || utenza.getPasswordHash() == null;
        utenza.riattiva(nuovoInvito);
        if (nuovoInvito) {
            attivazione.generaEInviaAttivazione(utenza);
        }
        return amministrativo(utenza);
    }

    private AccountJpa blocca(UUID id) {
        return account.findByIdForUpdate(id).orElseThrow(ServizioGestioneProfili::nonTrovata);
    }

    private AccountAmministrativo amministrativo(AccountJpa utenza) {
        var ruolo = RuoloUtente.valueOf(utenza.getRuolo());
        var id = utenza.getId();
        String riferimento = null;
        String comune = null;
        if (ruolo == RuoloUtente.OPT) {
            var profilo = opt.findById(id).orElseThrow(ServizioGestioneProfili::nonTrovata);
            riferimento = profilo.getCodiceStruttura();
            comune = profilo.getComuneCodice();
        } else if (ruolo == RuoloUtente.OPERATORE) {
            var profilo = operatori.findById(id).orElseThrow(ServizioGestioneProfili::nonTrovata);
            riferimento = profilo.getTipologia();
            comune = profilo.getComuneCodice();
        }
        return new AccountAmministrativo(id, utenza.getNome(), utenza.getEmail(), riferimento, comune, ruolo,
                StatoUtenza.valueOf(utenza.getStato()));
    }

    private static ProfiloOpt profilo(AccountJpa utenza, ProfiloOptJpa profilo) {
        return new ProfiloOpt(profilo.getCodiceStruttura(), profilo.getCodiceFiscale(), profilo.getComuneCodice(),
                utenza.getEmail(), profilo.getReferente());
    }

    private static void verificaRuolo(IdentitaAutenticata attore, RuoloUtente ruolo) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null && attore.ruolo() == ruolo,
                "Ruolo non autorizzato per questa operazione");
    }

    private static void verificaOptAttiva(AccountJpa utenza) {
        ControlloAccesso.richiedi(RuoloUtente.OPT.name().equals(utenza.getRuolo())
                && StatoUtenza.ATTIVO.name().equals(utenza.getStato()), "Profilo OPT non accessibile");
    }

    private static UtenzaNonTrovataException nonTrovata() {
        return new UtenzaNonTrovataException("Utenza o profilo assente.");
    }

    private static OperazioneUtenzaNonConsentitaException emailOccupata() {
        return new OperazioneUtenzaNonConsentitaException("Esiste già un account associato a questa email.");
    }
}
