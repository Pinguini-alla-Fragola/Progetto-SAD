package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.dominio.FinestraRipristino;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.FotoOptRepository;
import it.unina.picus.utenze.interno.persistenza.OperatoreComuneRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

/**
 * Riattivazione degli account revocati. Lo stato si cambia in una transazione, sotto il lock dell'account come la
 * revoca: due riattivazioni contemporanee non riescono entrambe, e una revoca contemporanea vede l'esito della prima.
 * Il nuovo invito di chi torna in attesa parte dopo il commit, senza tenere il lock durante l'invio.
 */
@Service
class ServizioRiattivazioneUtenze implements RiattivazioneUtenze {

    private final AccountRepository accounts;
    private final ProfiloOptRepository profiliOpt;
    private final FotoOptRepository fotoOpt;
    private final OperatoreComuneRepository comuniOperatori;
    private final ReinvioInvitoBanco reinvio;
    private final FinestraRipristino finestra;
    private final TransactionTemplate transazione;
    private final Clock clock;

    @SuppressWarnings("java:S107") // dipendenze tutte necessarie: account, profili, invito, conservazione e tempo
    ServizioRiattivazioneUtenze(AccountRepository accounts, ProfiloOptRepository profiliOpt, FotoOptRepository fotoOpt,
            OperatoreComuneRepository comuniOperatori, ReinvioInvitoBanco reinvio, FinestraRipristino finestra,
            PlatformTransactionManager transazioni, Clock clock) {
        this.accounts = accounts;
        this.profiliOpt = profiliOpt;
        this.fotoOpt = fotoOpt;
        this.comuniOperatori = comuniOperatori;
        this.reinvio = reinvio;
        this.finestra = finestra;
        this.transazione = new TransactionTemplate(transazioni);
        this.clock = clock;
    }

    @Override
    public Riattivazione riattiva(IdentitaAutenticata attore, UUID accountId, RuoloUtente ruolo) {
        RegoleAccessoUtenze.verificaBanco(attore);
        if (ruolo != RuoloUtente.OPT && ruolo != RuoloUtente.OPERATORE) {
            throw new IllegalArgumentException("Si riattivano solo OPT e operatori");
        }
        Riattivazione riattivata = transazione.execute(esecuzione -> ripristina(accountId, ruolo));
        if (riattivata.stato() != StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE) {
            return riattivata;
        }
        return new Riattivazione(accountId, ruolo, riattivata.stato(), riattivata.profilo(),
                nuovoInvito(attore, accountId, ruolo));
    }

    /**
     * Oltre la conservazione i dati di prima restano scaduti per sempre: l'account ne segna il limite prima di tornare
     * attivo, così gli altri moduli continuano a escluderli e mostrano solo quelli nuovi. I dati curati dall'account
     * nel profilo si cancellano: sede, foto e referente di un'OPT, i comuni di lavoro di un operatore.
     */
    private Riattivazione ripristina(UUID accountId, RuoloUtente ruolo) {
        AccountJpa account = revocato(accountId, ruolo);
        Instant ora = Instant.now(clock);
        Profilo profilo = Profilo.CONSERVATO;
        if (!finestra.datiConservati(account.getRevocatoIl(), ora)) {
            account.segnaDatiScadutiFinoA(ora);
            if (ruolo == RuoloUtente.OPT) {
                svuotaProfiloOpt(accountId);
            } else {
                comuniOperatori.deleteAll(comuniOperatori.diOperatori(Set.of(accountId)));
            }
            profilo = Profilo.SVUOTATO;
        }
        return new Riattivazione(accountId, ruolo, account.riattiva(), profilo, null);
    }

    private AccountJpa revocato(UUID accountId, RuoloUtente ruolo) {
        if (accountId == null) {
            throw new UtenzaNonTrovataException("Identificativo account obbligatorio.");
        }
        AccountJpa account = accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));
        if (!account.haRuolo(ruolo)) {
            throw new OperazioneUtenzaNonConsentitaException(
                    "La riattivazione è consentita solo per account con ruolo " + ruolo.name() + ".");
        }
        if (!account.isRevocato()) {
            throw new OperazioneUtenzaNonConsentitaException(
                    "L'account non è revocato: forse è già stato riattivato. Aggiorna l'elenco.");
        }
        return account;
    }

    /** La foto ha una riga a parte: si elimina insieme al riferimento nel profilo. */
    private void svuotaProfiloOpt(UUID accountId) {
        profiliOpt.findById(accountId).ifPresent(ProfiloOptJpa::svuotaDatiCurati);
        fotoOpt.deleteById(accountId);
    }

    /** Un account attivato o revocato subito dopo la riattivazione non ha più bisogno del link. */
    private Esito nuovoInvito(IdentitaAutenticata attore, UUID accountId, RuoloUtente ruolo) {
        try {
            return reinvio.reinvia(attore, accountId, ruolo);
        } catch (OperazioneUtenzaNonConsentitaException e) {
            return null;
        }
    }
}
