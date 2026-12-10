package it.unina.picus.utenze.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.SbloccoImpostazioni;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.ConfermaPasskey;
import it.unina.picus.utenze.interno.applicazione.PasskeyException;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.applicazione.SfidaPasskey;

import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Parte passkey dello sblocco delle impostazioni senza contesto Spring: disponibilità nello stato, protezione spenta e
 * traduzione dei rifiuti in risposte. Cerimonia, limite di tentativi e regole di accesso su PostgreSQL stanno in
 * {@code SbloccoImpostazioniPasskeyIntegrazioneTest}.
 */
@Tag("unit")
@DisplayName("Sblocco delle impostazioni con passkey: stato e risposte")
class SbloccoImpostazioniPasskeyTest {

    private static final String PASSWORD = "impostazioni-di-prova-42";
    private static final UUID BANCO = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-07T02:00:00Z"), ZoneOffset.UTC);

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final ConfermaPasskey passkey = mock(ConfermaPasskey.class);

    @AfterEach
    void pulisci() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Lo stato offre la passkey solo con protezione attiva e una passkey dell'account")
    void passkeyNelloStato() {
        when(passkey.disponibile(BANCO)).thenReturn(true);
        accediCome(BANCO.toString());

        assertTrue(sblocco(PASSWORD).stato(richiesta()).passkey());
        assertFalse(sblocco("").stato(richiesta()).passkey(), "senza protezione non serve sbloccare");
        when(passkey.disponibile(BANCO)).thenReturn(false);
        assertFalse(sblocco(PASSWORD).stato(richiesta()).passkey());
    }

    @Test
    @DisplayName("Un'autenticazione senza identificativo di account non ha passkey")
    void nomeNonValido() {
        accediCome("non-un-identificativo");

        assertFalse(sblocco(PASSWORD).stato(richiesta()).passkey());
        verifyNoInteractions(passkey);
    }

    @Test
    @DisplayName("Con la protezione spenta lo sblocco con passkey non parte: 409 come per la password")
    void protezioneSpenta() {
        var controller = controller("");
        var banco = new IdentitaAutenticata(BANCO, RuoloUtente.BANCO);

        assertThrows(SbloccoImpostazioniController.ProtezioneSpentaException.class,
                () -> controller.opzioniPasskey(banco, richiesta()));
        assertThrows(SbloccoImpostazioniController.ProtezioneSpentaException.class,
                () -> controller.conPasskey(banco, risposta(), richiesta()));
        verifyNoInteractions(passkey);
    }

    @Test
    @DisplayName("Account senza passkey: 409; ogni altro rifiuto: 400 sul campo passkey, con lo stesso testo")
    void rifiutiTradotti() {
        var controller = controller(PASSWORD);

        var senza = controller.passkeyNonRiuscita(new PasskeyException(Motivo.NON_TROVATA));
        assertEquals(HttpStatus.CONFLICT, senza.getStatusCode());
        assertEquals(SbloccoImpostazioniController.MESSAGGIO_SENZA_PASSKEY, corpo(senza).messaggio());

        for (Motivo motivo : List.of(Motivo.ACCESSO_NON_RIUSCITO, Motivo.SFIDA_NON_VALIDA)) {
            var rifiuto = controller.passkeyNonRiuscita(new PasskeyException(motivo));
            assertEquals(HttpStatus.BAD_REQUEST, rifiuto.getStatusCode());
            assertEquals(Map.of("passkey", SbloccoImpostazioniController.MESSAGGIO_PASSKEY_NON_RICONOSCIUTA),
                    corpo(rifiuto).campi());
        }
    }

    @Test
    @DisplayName("La passkey giusta dà la chiave dell'apertura; il rifiuto del servizio lascia bloccato")
    void sbloccoConPasskey() {
        var sblocco = sblocco(PASSWORD);
        var controller = new SbloccoImpostazioniController(sblocco, impostazioni(PASSWORD),
                passkey, new LimitatoreAccessi(OROLOGIO));
        var banco = new IdentitaAutenticata(BANCO, RuoloUtente.BANCO);
        accediCome(BANCO.toString());
        var sessione = new MockHttpSession();
        when(passkey.avviaConferma(banco)).thenReturn(new SfidaPasskey(
                "{\"publicKey\":{}}", "{}", BANCO, null, OROLOGIO.instant().plusSeconds(60)));

        assertEquals("{\"publicKey\":{}}", controller.opzioniPasskey(banco, richiesta(sessione)).getBody());
        String chiave = controller.conPasskey(banco, risposta(), richiesta(sessione)).chiave();
        assertTrue(sblocco.consente(conChiave(sessione, chiave)));
        assertFalse(sblocco.consente(richiesta(sessione)), "senza la chiave la sessione resta bloccata");

        doThrow(new PasskeyException(Motivo.ACCESSO_NON_RIUSCITO)).when(passkey)
                .concludiConferma(any(), any(), any());
        var altra = new MockHttpSession();
        controller.opzioniPasskey(banco, richiesta(altra));
        assertThrows(PasskeyException.class,
                () -> controller.conPasskey(banco, risposta(), richiesta(altra)));
        assertFalse(sblocco.consente(richiesta(altra)));
    }

    private SbloccoImpostazioniBanco sblocco(String password) {
        return new SbloccoImpostazioniBanco(impostazioni(password), passkey);
    }

    private SbloccoImpostazioniController controller(String password) {
        PasswordImpostazioni impostazioni = impostazioni(password);
        return new SbloccoImpostazioniController(sblocco(password), impostazioni, passkey,
                new LimitatoreAccessi(OROLOGIO));
    }

    private static ErroreApi corpo(ResponseEntity<ErroreApi> risposta) {
        return risposta.getBody();
    }

    private static RispostaPasskeyJson risposta() {
        return new RispostaPasskeyJson(JsonNodeFactory.instance.objectNode().put("id", "x"));
    }

    private static MockHttpServletRequest richiesta() {
        return richiesta(new MockHttpSession());
    }

    private static MockHttpServletRequest richiesta(MockHttpSession sessione) {
        var richiesta = new MockHttpServletRequest();
        richiesta.setSession(sessione);
        return richiesta;
    }

    private static MockHttpServletRequest conChiave(MockHttpSession sessione, String chiave) {
        var richiesta = richiesta(sessione);
        richiesta.addHeader(SbloccoImpostazioni.INTESTAZIONE, chiave);
        return richiesta;
    }

    private static void accediCome(String account) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                account, null, List.of(new SimpleGrantedAuthority("ROLE_BANCO"))));
    }

    /** Senza password la protezione è spenta per scelta esplicita, come nei profili demo e mailpit. */
    private PasswordImpostazioni impostazioni(String password) {
        return new PasswordImpostazioni(encoder, password, password.isEmpty() ? "spenta" : "attiva");
    }
}
