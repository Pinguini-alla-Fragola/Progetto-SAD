package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sulla lettura di account e ruolo dall'autenticazione (story #373, criterio 1).
 *
 * Classi di equivalenza: nessuna autenticazione, utente anonimo, autenticazione non completata, autenticazione
 * completa con nome e autorità come li scrive il modulo Utenze, valori diversi da quelli attesi.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Account e ruolo di chi chiede l'operazione")
class AttoreRichiestaTest {

    private static final UUID ACCOUNT = UUID.fromString("0b8d7c1e-5f2a-4e39-a6d4-2c9b1e7f3a10");

    private static UsernamePasswordAuthenticationToken autenticato(String nome, String... autorita) {
        return UsernamePasswordAuthenticationToken.authenticated(nome, null,
                AuthorityUtils.createAuthorityList(autorita));
    }

    @Test
    @DisplayName("Senza autenticazione non c'è attore")
    void senzaAutenticazione() {
        assertThat(AttoreRichiesta.da(null)).isEmpty();
    }

    @Test
    @DisplayName("Un utente anonimo non è un attore")
    void anonimo() {
        var anonimo = new AnonymousAuthenticationToken("chiave", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

        assertThat(AttoreRichiesta.da(anonimo)).isEmpty();
    }

    @Test
    @DisplayName("Credenziali non ancora verificate non sono un attore, nemmeno con l'email digitata")
    void nonAutenticato() {
        var tentativo = UsernamePasswordAuthenticationToken.unauthenticated("mario.rossi@picus.test", "segreta");

        assertThat(AttoreRichiesta.da(tentativo)).isEmpty();
    }

    @ParameterizedTest(name = "ROLE_{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("Il nome è l'identificativo dell'account e l'autorità ROLE_ dà il ruolo")
    void accountERuolo(RuoloUtente ruolo) {
        assertThat(AttoreRichiesta.da(autenticato(ACCOUNT.toString(), "ROLE_" + ruolo.name())))
                .contains(new AttoreRichiesta(ACCOUNT, ruolo));
    }

    @Test
    @DisplayName("Un nome che non è un identificativo lascia l'account non noto ma tiene il ruolo")
    void nomeNonIdentificativo() {
        assertThat(AttoreRichiesta.da(autenticato("mario.rossi@picus.test", "ROLE_OPT")))
                .contains(new AttoreRichiesta(null, RuoloUtente.OPT));
    }

    @Test
    @DisplayName("Autorità sconosciute o senza prefisso lasciano il ruolo non noto")
    void autoritaSconosciute() {
        assertThat(AttoreRichiesta.da(autenticato(ACCOUNT.toString(), "ROLE_ADMIN", "BANCO", "FACTOR_PASSWORD")))
                .contains(new AttoreRichiesta(ACCOUNT, null));
        assertThat(AttoreRichiesta.da(autenticato(ACCOUNT.toString())))
                .contains(new AttoreRichiesta(ACCOUNT, null));
    }

    @Test
    @DisplayName("Tra più autorità conta quella di un ruolo PICUS")
    void autoritaMiste() {
        var autenticazione = UsernamePasswordAuthenticationToken.authenticated(ACCOUNT.toString(), null,
                List.of(new SimpleGrantedAuthority("FACTOR_PASSWORD"), new SimpleGrantedAuthority("ROLE_OPERATORE")));

        assertThat(AttoreRichiesta.da(autenticazione)).contains(new AttoreRichiesta(ACCOUNT, RuoloUtente.OPERATORE));
    }
}