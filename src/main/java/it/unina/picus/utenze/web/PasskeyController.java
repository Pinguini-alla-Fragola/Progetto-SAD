package it.unina.picus.utenze.web;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.GestionePasskey;
import it.unina.picus.utenze.interno.applicazione.GestionePasskey.PasskeyRegistrata;
import it.unina.picus.utenze.interno.applicazione.PasskeyException;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.applicazione.SfidaPasskey;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Passkey dell'account autenticato, per tutti e tre i ruoli. Registrare e rimuovere richiedono la password
 * dell'account nel corpo della richiesta, verificata dal server; le password errate sono limitate per account.
 * Cambiare il nome non la richiede.
 */
@RestController
@RequestMapping(value = "/api/utenze/passkey", produces = MediaType.APPLICATION_JSON_VALUE)
class PasskeyController {

    static final String ATTRIBUTO_SFIDA = PasskeyController.class.getName() + ".sfida";

    /**
     * Avvio della registrazione.
     *
     * @param password password dell'account
     * @param etichetta nome della passkey
     */
    @JsonRigoroso(campo = "password", messaggio = "Indica la password e un nome per la passkey")
    record NuovaPasskeyJson(@FormatoJson("La password deve essere un testo") String password,
            @FormatoJson("Il nome della passkey deve essere un testo") String etichetta) {
        @Override
        public String toString() {
            return "NuovaPasskeyJson[...]";
        }
    }

    /**
     * Nuovo nome di una passkey.
     *
     * @param etichetta nome della passkey
     */
    @JsonRigoroso(campo = "etichetta", messaggio = "Indica il nome della passkey, come testo")
    record NomePasskeyJson(@FormatoJson("Il nome della passkey deve essere un testo") String etichetta) {}

    /**
     * Conferma dell'identità per la rimozione.
     *
     * @param password password dell'account
     */
    @JsonRigoroso(campo = "password", messaggio = "Indica la password dell'account")
    record ConfermaPasswordJson(@FormatoJson("La password deve essere un testo") String password) {
        @Override
        public String toString() {
            return "ConfermaPasswordJson[...]";
        }
    }

    private final GestionePasskey passkey;
    private final LimitatoreRichieste limitatore;
    private final SessioniPicus sessioni;
    private final RestaConnessoFilter restaConnesso;

    PasskeyController(GestionePasskey passkey,
            @Qualifier(ConfigurazioneLimitatori.GESTIONE_PASSKEY) LimitatoreRichieste limitatore,
            SessioniPicus sessioni, RestaConnessoFilter restaConnesso) {
        this.passkey = passkey;
        this.limitatore = limitatore;
        this.sessioni = sessioni;
        this.restaConnesso = restaConnesso;
    }

    @GetMapping
    List<PasskeyRegistrata> elenca(IdentitaAutenticata identita) {
        return passkey.elenca(identita);
    }

    @PostMapping(value = "/registrazione/opzioni", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> avviaRegistrazione(IdentitaAutenticata identita, @RequestBody NuovaPasskeyJson corpo,
            HttpServletRequest richiesta) {
        SfidaPasskey sfida = limitata(identita,
                () -> passkey.avviaRegistrazione(identita, corpo.password(), corpo.etichetta()));
        SfidaInSessione.conserva(richiesta, ATTRIBUTO_SFIDA, sfida);
        return ResponseEntity.ok(sfida.opzioni());
    }

    @PostMapping(value = "/registrazione/conferma", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<PasskeyRegistrata> concludiRegistrazione(IdentitaAutenticata identita,
            @RequestBody RispostaPasskeyJson corpo, HttpServletRequest richiesta) {
        SfidaPasskey sfida = SfidaInSessione.preleva(richiesta, ATTRIBUTO_SFIDA);
        PasskeyRegistrata registrata = passkey.concludiRegistrazione(identita, sfida, corpo.testo());
        return ResponseEntity.status(HttpStatus.CREATED).body(registrata);
    }

    @PutMapping(value = "/{id}/etichetta", consumes = MediaType.APPLICATION_JSON_VALUE)
    PasskeyRegistrata rinomina(IdentitaAutenticata identita, @PathVariable UUID id, @RequestBody NomePasskeyJson corpo) {
        return passkey.rinomina(identita, id, corpo.etichetta());
    }

    @PostMapping(value = "/{id}/rimozione", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> rimuovi(IdentitaAutenticata identita, @PathVariable UUID id,
            @RequestBody ConfermaPasswordJson corpo, HttpServletRequest richiesta, HttpServletResponse risposta) {
        long versioneSessione = versioneSessione();
        long versione = limitata(identita, () -> passkey.rimuovi(identita, id, corpo.password(), versioneSessione));
        mantieniSessioneCorrente(identita, versione, richiesta, risposta);
        return ResponseEntity.noContent().build();
    }

    /**
     * Versione delle credenziali della sessione corrente, già confrontata con quella dell'account da
     * {@code VerificaSessioneFilter} all'inizio della richiesta.
     */
    private static long versioneSessione() {
        Authentication corrente = SecurityContextHolder.getContext().getAuthentication();
        if (corrente != null && corrente.getPrincipal() instanceof PrincipalePicus principale) {
            return principale.versioneCredenziali();
        }
        throw new PasskeyException(Motivo.SESSIONE_NON_VALIDA);
    }

    /**
     * La rimozione aumenta la versione delle credenziali e chiude le altre sessioni dell'account, comprese quelle
     * aperte con la passkey tolta. La sessione di chi ha tolto la passkey resta aperta: si riallinea alla nuova
     * versione, e con lei il dispositivo, se resta connesso; gli altri dispositivi dell'account non più.
     */
    private void mantieniSessioneCorrente(IdentitaAutenticata identita, long versione,
            HttpServletRequest richiesta, HttpServletResponse risposta) {
        Authentication corrente = SecurityContextHolder.getContext().getAuthentication();
        Object dettagli = corrente == null ? null : corrente.getDetails();
        if (corrente != null && corrente.getPrincipal() instanceof PrincipalePicus principale) {
            restaConnesso.riallinea(richiesta, principale, versione);
        }
        sessioni.riallinea(PrincipalePicus.autenticazione(identita, versione, dettagli), richiesta, risposta);
    }

    /**
     * Esegue un'operazione confermata con la password dentro il limite dell'account. Il limite conta solo le
     * password errate: ogni altro esito, riuscito o no (per esempio una passkey già rimossa), restituisce il suo
     * posto, così chi gestisce le proprie passkey non viene bloccato, mentre chi prova password a caso sì.
     */
    private <T> T limitata(IdentitaAutenticata identita, Supplier<T> operazione) {
        LimitatoreRichieste.Ammissione ammissione = limitatore.ammetti(identita.accountId().toString())
                .orElseThrow(() -> new PasskeyException(Motivo.TROPPI_TENTATIVI));
        boolean passwordErrata = false;
        try {
            return operazione.get();
        } catch (PasskeyException e) {
            passwordErrata = e.motivo() == Motivo.CONFERMA_IDENTITA;
            throw e;
        } finally {
            if (!passwordErrata) {
                limitatore.rilascia(ammissione);
            }
        }
    }
}
