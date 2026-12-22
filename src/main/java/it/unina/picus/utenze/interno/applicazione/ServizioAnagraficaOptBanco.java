package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt.AnagraficaAttuale;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/**
 * Modifica di denominazione e comune di un'OPT da parte del Banco, con le regole della registrazione. Avviene sotto il
 * lock dell'account, come gli altri cambi fatti dal Banco, così non si sovrappone a revoca, importazione o profilo.
 */
@Service
class ServizioAnagraficaOptBanco implements AnagraficaOptBanco {

    private static final String SOLO_OPT = "Denominazione e comune si cambiano solo alle organizzazioni partner.";
    private static final String REVOCATA =
            "L'organizzazione è revocata: riattivala prima di cambiarne denominazione o comune.";

    private final ArchivioAnagraficaOpt archivio;
    private final RegistrazioneOptService registrazione;
    private final ApplicationEventPublisher eventi;

    ServizioAnagraficaOptBanco(ArchivioAnagraficaOpt archivio, RegistrazioneOptService registrazione,
            ApplicationEventPublisher eventi) {
        this.archivio = archivio;
        this.registrazione = registrazione;
        this.eventi = eventi;
    }

    @Override
    @Transactional
    public AnagraficaOpt aggiorna(IdentitaAutenticata attore, UUID accountId, String nome, String comune) {
        RegoleAccessoUtenze.verificaBanco(attore);
        String denominazione = ValidazioneAnagraficaOpt.nome(nome);
        String codice = ValidazioneAnagraficaOpt.comune(comune);
        if (accountId == null) {
            throw new UtenzaNonTrovataException("Identificativo account obbligatorio.");
        }
        AnagraficaAttuale attuale = archivio.bloccaPerAggiornare(accountId)
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));
        if (attuale.ruolo() != RuoloUtente.OPT || attuale.comuneCodice() == null) {
            throw new OperazioneUtenzaNonConsentitaException(SOLO_OPT);
        }
        if (attuale.revocato()) {
            throw new OperazioneUtenzaNonConsentitaException(REVOCATA);
        }
        String canonico = registrazione.conComuneCanonico(
                new DatiOpt(attuale.codiceStruttura(), denominazione, codice, attuale.email())).comuneCodice();
        if (denominazione.equals(attuale.nome()) && canonico.equals(attuale.comuneCodice())) {
            return new AnagraficaOpt(accountId, denominazione, canonico, false);
        }
        boolean sedeCancellata = archivio.salva(accountId, denominazione, canonico);
        eventi.publishEvent(new AccountAggiornato(accountId));
        return new AnagraficaOpt(accountId, denominazione, canonico, sedeCancellata);
    }
}
